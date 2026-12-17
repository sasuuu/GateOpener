package com.gateopener

import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.HostException
import androidx.car.app.Screen
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.car.app.model.GridItem
import androidx.car.app.model.GridTemplate
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.versioning.CarAppApiLevels
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.gateopener.data.GateRepository
import com.gateopener.model.Device
import kotlinx.coroutines.launch

class GateOpenerScreen private constructor(
    carContext: CarContext,
    private val repository: GateRepository,
    private val page: Int
) : Screen(carContext) {
    constructor(
        carContext: CarContext,
        repository: GateRepository = (carContext.applicationContext as GateOpenerApplication).repository
    ) : this(carContext, repository, 0)

    private val headerAction = if (page == 0) Action.APP_ICON else Action.BACK
    private val gridLimit by lazy { contentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_GRID) }
    private val listLimit by lazy { contentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST) }

    init {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                repository.state.collect { invalidate() }
            }
        }
    }

    override fun onGetTemplate(): Template {
        val state = repository.state.value
        if (!state.loaded) {
            return GridTemplate.Builder()
                .setTitle("Urządzenia")
                .setHeaderAction(headerAction)
                .setLoading(true)
                .build()
        }
        if (state.error != null) {
            return message("Nie udało się odczytać ustawień. Po zaparkowaniu sprawdź GateOpener na telefonie.")
        }
        if (state.baseUrl.isBlank()) {
            return message("Po zaparkowaniu skonfiguruj połączenie z Home Assistant w GateOpener na telefonie.")
        }
        val devices = state.devices.filter { it.showInAndroidAuto }
        if (devices.isEmpty()) {
            return message("Po zaparkowaniu wybierz urządzenia do Android Auto w GateOpener na telefonie.")
        }

        // Keep navigation within three templates and respect the host's list and grid limits.
        val pages = devices.chunked(gridLimit).let { all ->
            if (all.size <= 2 || all.lastIndex <= listLimit) all else all.take(listLimit + 1)
        }
        if (page == PAGE_SELECTOR && pages.size > 1) return pageSelector(pages)
        val current = pages.getOrNull(page)
            ?: return message("Lista urządzeń się zmieniła. Wróć do poprzedniego ekranu.")
        val visibleCount = pages.sumOf { it.size }
        val title = when {
            page > 0 -> "Urządzenia · ${page + 1}/${pages.size}"
            visibleCount < devices.size -> "Urządzenia · $visibleCount z ${devices.size}"
            else -> "Urządzenia"
        }
        val items = ItemList.Builder()
        for (device in current) {
            items.addItem(deviceItem(device, device.entityId in state.busy))
        }
        val grid = GridTemplate.Builder()
            .setTitle(title)
            .setHeaderAction(headerAction)
            .setSingleList(items.build())
        if (page == 0 && pages.size > 1) {
            val more = Action.Builder()
                .setTitle("Więcej")
                .setOnClickListener { openPage(if (pages.size == 2) 1 else PAGE_SELECTOR) }
                .build()
            grid.setActionStrip(ActionStrip.Builder().addAction(more).build())
        }
        return grid.build()
    }

    private fun pageSelector(pages: List<List<Device>>): Template {
        val items = ItemList.Builder()
        for (index in 1 until pages.size) {
            items.addItem(
                Row.Builder()
                    .setTitle("Strona ${index + 1}")
                    .addText(pages[index].joinToString { it.name })
                    .setOnClickListener { openPage(index) }
                    .build()
            )
        }
        return ListTemplate.Builder()
            .setHeaderAction(Action.BACK)
            .setTitle("Pozostałe urządzenia")
            .setSingleList(items.build())
            .build()
    }

    private fun openPage(index: Int) {
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            screenManager.push(GateOpenerScreen(carContext, repository, index))
        }
    }

    private fun deviceItem(device: Device, busy: Boolean): GridItem {
        val item = GridItem.Builder()
            .setTitle(device.name)
            .setText(device.action.label)
        if (busy) return item.setLoading(true).build()

        val icon = IconCompat.createWithResource(carContext, device.icon.drawable)
        return item.setImage(CarIcon.Builder(icon).build(), GridItem.IMAGE_TYPE_ICON)
            .setOnClickListener {
                lifecycleScope.launch {
                    if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@launch
                    val result = repository.execute(device)
                    if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                        CarToast.makeText(carContext, result, CarToast.LENGTH_LONG).show()
                    }
                }
            }
            .build()
    }

    // On back navigation the host requires the same template type as before, even
    // when the phone removed a page or disconnected the server in the meantime.
    private fun message(text: String): Template {
        val empty = ItemList.Builder().setNoItemsMessage(text).build()
        return if (page == PAGE_SELECTOR) {
            ListTemplate.Builder().setHeaderAction(Action.BACK)
                .setTitle("Pozostałe urządzenia").setSingleList(empty).build()
        } else {
            GridTemplate.Builder().setHeaderAction(headerAction)
                .setTitle("Urządzenia").setSingleList(empty).build()
        }
    }

    private fun contentLimit(type: Int): Int {
        if (carContext.carAppApiLevel < CarAppApiLevels.LEVEL_2) return DEFAULT_LIMIT
        return try {
            carContext.getCarService(ConstraintManager::class.java)
                .getContentLimit(type)
                .takeIf { it > 0 } ?: DEFAULT_LIMIT
        } catch (_: HostException) {
            DEFAULT_LIMIT
        }
    }

    private companion object {
        const val PAGE_SELECTOR = -1
        const val DEFAULT_LIMIT = 6
    }
}
