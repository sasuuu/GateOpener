package com.gateopener

import androidx.annotation.StringRes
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
import androidx.car.app.model.Header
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
            return gridBuilder(carContext.getString(R.string.car_devices))
                .setLoading(true)
                .build()
        }
        if (state.error != null) {
            return message(R.string.car_settings_error)
        }
        if (state.baseUrl.isBlank()) {
            return message(R.string.car_connect)
        }
        val devices = state.devices.filter { it.showInAndroidAuto }
        if (devices.isEmpty()) {
            return message(R.string.car_choose_devices)
        }

        // Keep navigation within three templates and respect the host's list and grid limits.
        val pages = devices.chunked(gridLimit).let { all ->
            if (all.size <= 2 || all.lastIndex <= listLimit) all else all.take(listLimit + 1)
        }
        if (page == PAGE_SELECTOR && pages.size > 1) return pageSelector(pages)
        val current = pages.getOrNull(page)
            ?: return message(R.string.car_devices_changed)
        val visibleCount = pages.sumOf { it.size }
        val title = when {
            page > 0 -> carContext.getString(R.string.car_devices_page, page + 1, pages.size)
            visibleCount < devices.size ->
                carContext.getString(R.string.car_devices_visible, visibleCount, devices.size)
            else -> carContext.getString(R.string.car_devices)
        }
        val items = ItemList.Builder()
        for (device in current) {
            items.addItem(deviceItem(device, device.entityId in state.busy))
        }
        val more = if (page == 0 && pages.size > 1) {
            Action.Builder()
                .setTitle(carContext.getString(R.string.car_more))
                .setOnClickListener { openPage(if (pages.size == 2) 1 else PAGE_SELECTOR) }
                .build()
        } else null
        return gridBuilder(title, more).setSingleList(items.build()).build()
    }

    private fun pageSelector(pages: List<List<Device>>): Template {
        val items = ItemList.Builder()
        for (index in 1 until pages.size) {
            items.addItem(
                Row.Builder()
                    .setTitle(carContext.getString(R.string.car_page, index + 1))
                    .addText(pages[index].joinToString { it.name })
                    .setOnClickListener { openPage(index) }
                    .build()
            )
        }
        return pageList(items.build())
    }

    private fun header(title: String, more: Action? = null): Header {
        val builder = Header.Builder().setTitle(title).setStartHeaderAction(headerAction)
        if (more != null) builder.addEndHeaderAction(more)
        return builder.build()
    }

    // Hosts below Car API 7 still need the separate title, navigation action and action strip.
    @Suppress("DEPRECATION")
    private fun gridBuilder(title: String, more: Action? = null): GridTemplate.Builder {
        val grid = GridTemplate.Builder()
        if (carContext.carAppApiLevel >= CarAppApiLevels.LEVEL_7) {
            grid.setHeader(header(title, more))
        } else {
            grid.setTitle(title).setHeaderAction(headerAction)
            if (more != null) grid.setActionStrip(ActionStrip.Builder().addAction(more).build())
        }
        return grid
    }

    @Suppress("DEPRECATION")
    private fun pageList(items: ItemList): ListTemplate {
        val title = carContext.getString(R.string.car_more_devices)
        val list = ListTemplate.Builder().setSingleList(items)
        if (carContext.carAppApiLevel >= CarAppApiLevels.LEVEL_7) {
            list.setHeader(header(title))
        } else {
            list.setTitle(title).setHeaderAction(headerAction)
        }
        return list.build()
    }

    private fun openPage(index: Int) {
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            screenManager.push(GateOpenerScreen(carContext, repository, index))
        }
    }

    private fun deviceItem(device: Device, busy: Boolean): GridItem {
        val item = GridItem.Builder()
            .setTitle(device.name)
            .setText(carContext.getString(device.action.labelRes))
        if (busy) return item.setLoading(true).build()

        val icon = IconCompat.createWithResource(carContext, device.icon.drawable)
        return item.setImage(CarIcon.Builder(icon).build(), GridItem.IMAGE_TYPE_ICON)
            .setOnClickListener {
                lifecycleScope.launch {
                    if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@launch
                    val result = repository.execute(device)
                    if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                        CarToast.makeText(carContext, result.resolve(carContext), CarToast.LENGTH_LONG).show()
                    }
                }
            }
            .build()
    }

    // On back navigation the host requires the same template type as before, even
    // when the phone removed a page or disconnected the server in the meantime.
    private fun message(@StringRes messageRes: Int): Template {
        val empty = ItemList.Builder().setNoItemsMessage(carContext.getString(messageRes)).build()
        return if (page == PAGE_SELECTOR) {
            pageList(empty)
        } else {
            gridBuilder(carContext.getString(R.string.car_devices)).setSingleList(empty).build()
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
