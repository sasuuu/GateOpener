package com.gateopener.data

import com.gateopener.model.Device
import com.gateopener.model.HomeEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class GateState(
    val loaded: Boolean = false,
    val baseUrl: String = "",
    val devices: List<Device> = emptyList(),
    val busy: Set<String> = emptySet(),
    val error: String? = null
)

/** Single writer for both UIs. Credentials never enter the observable UI state. */
class GateRepository(
    private val storage: SettingsStorage,
    private val api: HomeApi,
    scope: CoroutineScope
) {
    private val lock = Mutex()
    private var connection: Connection? = null
    private val _state = MutableStateFlow(GateState())
    val state = _state.asStateFlow()

    init {
        scope.launch { load() }
    }

    suspend fun load() = lock.withLock {
        if (state.value.loaded && state.value.error == null) return@withLock
        try {
            publish(storage.data.first())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            _state.value = GateState(loaded = true, error = "Nie udało się odczytać ustawień z telefonu.")
        }
    }

    private fun publish(settings: StoredSettings) {
        connection = settings.connection
        _state.update { GateState(true, connection?.baseUrl.orEmpty(), settings.devices, it.busy) }
    }

    private suspend fun persist(settings: StoredSettings) {
        try {
            storage.save(settings)
            publish(settings)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            throw HaException("Nie udało się zapisać ustawień na telefonie.")
        }
    }

    suspend fun configure(url: String, token: String, save: Boolean, replaceServer: Boolean = false) {
        val normalized = normalizeBaseUrl(url)
        val current = lock.withLock { connection }
        val changed = current != null && current.baseUrl != normalized
        val candidate = when {
            token.isNotBlank() -> Connection(normalized, token.trim())
            changed -> throw HaException("Dla innego adresu podaj nowy token.")
            else -> current ?: throw HaException("Podaj token dostępu.")
        }
        if (changed && save && !replaceServer) throw HaException("Potwierdź zmianę serwera.")
        api.test(candidate)
        if (!save) return
        lock.withLock {
            if (connection !== current) throw HaException("Ustawienia zmieniły się. Spróbuj ponownie.")
            val devices = if (changed) emptyList() else state.value.devices
            persist(StoredSettings(candidate, devices))
        }
    }

    suspend fun disconnect() = lock.withLock { persist(StoredSettings()) }

    suspend fun entities(): List<HomeEntity> {
        val target = lock.withLock { requireConnection() }
        val entities = api.entities(target)
        lock.withLock {
            if (connection !== target) throw HaException("Odśwież urządzenia po zmianie połączenia.")
        }
        return entities
    }

    suspend fun saveDevice(device: Device) = edit { items ->
        if (device.name.isBlank() || device.name.length > 40 || !device.action.matches(device.entityId)) {
            throw HaException("Sprawdź nazwę i akcję urządzenia.")
        }
        val index = items.indexOfFirst { it.id == device.id }
        if (index < 0) items.add(device) else items[index] = device
    }

    suspend fun remove(id: String) = edit { items -> items.removeAll { it.id == id } }

    suspend fun move(id: String, delta: Int) = edit { items ->
        val index = items.indexOfFirst { it.id == id }
        if (index >= 0 && index + delta in items.indices) {
            items.add(index + delta, items.removeAt(index))
        }
    }

    private suspend fun edit(change: (MutableList<Device>) -> Unit) = lock.withLock {
        val target = requireConnection()
        val items = state.value.devices.toMutableList()
        change(items)
        persist(StoredSettings(target, items))
    }

    private fun requireConnection() =
        connection ?: throw HaException("Najpierw skonfiguruj Home Assistant na telefonie.")

    suspend fun execute(device: Device): String {
        val key = device.entityId
        val target = lock.withLock {
            if (device !in state.value.devices) return "Lista urządzeń się zmieniła."
            if (key in state.value.busy) return "Polecenie jest już w toku."
            val active = connection ?: return "Skonfiguruj połączenie na telefonie."
            _state.update { it.copy(busy = it.busy + key) }
            active
        }
        return try {
            api.execute(target, device)
            "Home Assistant przyjął polecenie „${device.action.label}” dla ${device.name}."
        } catch (e: HaException) {
            e.message ?: "Nie udało się potwierdzić polecenia."
        } finally {
            _state.update { it.copy(busy = it.busy - key) }
        }
    }
}
