package com.gateopener.phone

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gateopener.R
import com.gateopener.UiText
import com.gateopener.data.GateRepository
import com.gateopener.data.HaException
import com.gateopener.model.Device
import com.gateopener.model.HomeEntity
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

sealed interface Page {
    data object Home : Page
    data object Settings : Page
    data class Editor(val original: Device?) : Page
}

class GateViewModel(private val repository: GateRepository) : ViewModel() {
    val state = repository.state
    var page by mutableStateOf<Page>(Page.Home)
        private set
    var catalog by mutableStateOf<Map<String, HomeEntity>>(emptyMap())
        private set
    var loading by mutableStateOf(false)
        private set
    var catalogError by mutableStateOf<UiText?>(null)
        private set
    var working by mutableStateOf(false)
        private set
    var formError by mutableStateOf<UiText?>(null)
        private set
    var verified by mutableStateOf(false)
        private set
    private var refreshJob: Job? = null
    private val notifications = Channel<UiText>(Channel.BUFFERED)
    val messages = notifications.receiveAsFlow()

    fun navigate(target: Page) {
        if (working) return
        resetFeedback()
        page = target
        if (target is Page.Editor && catalog.isEmpty() && !loading) refresh()
    }

    fun resetFeedback() {
        formError = null
        verified = false
    }

    fun retryLoad() {
        viewModelScope.launch { repository.load() }
    }

    fun refresh() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            loading = true
            catalogError = null
            try {
                val entities = repository.entities()
                catalog = withContext(Dispatchers.Default) {
                    entities.filter { it.actions.isNotEmpty() }
                        .sortedBy { it.name.lowercase() }.associateBy { it.entityId }
                }
            } catch (e: HaException) {
                catalogError = e.uiText
                catalog = emptyMap()
            } finally {
                if (isActive) loading = false
            }
        }
    }

    private fun submit(block: suspend () -> Unit) {
        if (working) return
        viewModelScope.launch {
            working = true
            resetFeedback()
            try {
                block()
            } catch (e: HaException) {
                if (page == Page.Home) notifications.send(e.uiText)
                else formError = e.uiText
            } finally {
                working = false
            }
        }
    }

    fun configure(url: String, token: String, save: Boolean, replace: Boolean = false) = submit {
        repository.configure(url, token, save, replace)
        if (save) {
            clearCatalog()
            page = Page.Home
            refresh()
            notifications.send(UiText(R.string.connection_saved))
        } else {
            verified = true
        }
    }

    private fun clearCatalog() {
        refreshJob?.cancel()
        loading = false
        catalog = emptyMap()
        catalogError = null
    }

    fun disconnect() = submit {
        repository.disconnect()
        clearCatalog()
        page = Page.Home
    }

    fun save(device: Device) = submit {
        repository.saveDevice(device)
        page = Page.Home
    }

    fun remove(device: Device) = submit {
        repository.remove(device.id)
        page = Page.Home
    }

    fun move(device: Device, delta: Int) = submit { repository.move(device.id, delta) }

    fun execute(device: Device) {
        viewModelScope.launch {
            val result = repository.execute(device)
            if (state.value.baseUrl.isNotEmpty()) refresh()
            notifications.send(result)
        }
    }
}
