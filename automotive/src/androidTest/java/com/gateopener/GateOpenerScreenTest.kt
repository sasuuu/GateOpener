package com.gateopener

import android.annotation.SuppressLint
import androidx.car.app.HandshakeInfo
import androidx.car.app.OnDoneCallback
import androidx.car.app.model.Action
import androidx.car.app.model.GridItem
import androidx.car.app.model.GridTemplate
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.testing.ScreenController
import androidx.car.app.testing.TestCarContext
import androidx.car.app.versioning.CarAppApiLevels
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gateopener.data.Connection
import com.gateopener.data.GateRepository
import com.gateopener.data.HomeApi
import com.gateopener.data.SettingsStorage
import com.gateopener.data.StoredSettings
import com.gateopener.model.Device
import com.gateopener.model.DeviceAction
import com.gateopener.model.DeviceIcon
import com.gateopener.model.HomeEntity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GateOpenerScreenTest {
    private val connection = Connection("https://example.test", "test-token")
    private val gate = Device("1", "Gate", "cover.test", DeviceAction.COVER_OPEN)
    private val light = Device("2", "Driveway", "light.test", DeviceAction.LIGHT_ON, DeviceIcon.LIGHT)
    private val api = FakeApi()

    @Test
    fun missingConnectionAndNoVisibleDevicesShowDifferentSetupInstructions() =
        withScreen(StoredSettings()) { screen, repository ->
            val setup = (screen.onGetTemplate() as GridTemplate).singleList?.noItemsMessage.toString()
            assertTrue(setup.contains("When parked, connect to Home Assistant"))

            repository.configure(connection.baseUrl, connection.token, save = true)
            repository.saveDevice(gate.copy(showInAndroidAuto = false))
            val empty = (screen.onGetTemplate() as GridTemplate).singleList?.noItemsMessage.toString()
            assertTrue(empty.contains("When parked, choose devices for Android Auto"))
            assertTrue(api.commands.isEmpty())
        }

    @Test
    fun gridReflectsVisibilityOrderActionAndIconChangesFromThePhone() =
        withScreen(StoredSettings(connection, listOf(gate, light))) { screen, repository ->
            assertEquals("Devices", (screen.onGetTemplate() as GridTemplate).header?.title.toString())
            assertEquals(listOf("Gate", "Driveway"), screen.tiles().map { it.title.toString() })
            assertEquals("Open", screen.tiles().first().text.toString())
            repository.move(light.id, -1)
            val moved = screen.tiles()
            assertEquals(listOf("Driveway", "Gate"), moved.map { it.title.toString() })
            assertEquals("Turn on", moved.first().text.toString())
            assertEquals(DeviceIcon.LIGHT.drawable, moved.first().image?.icon?.resId)

            repository.saveDevice(light.copy(showInAndroidAuto = false))
            repository.saveDevice(gate.copy(action = DeviceAction.COVER_CLOSE, icon = DeviceIcon.GARAGE))
            val remaining = screen.tiles().single()
            assertEquals("Close", remaining.text.toString())
            assertEquals(DeviceIcon.GARAGE.drawable, remaining.image?.icon?.resId)
            assertTrue(api.commands.isEmpty())
        }

    @Test
    fun moreOpensTheSecondGridDirectlyWhenOnlyOnePageRemains() =
        withScreen(settingsWithGates(7)) { screen, _ ->
            val manager = screen.screenManager
            assertEquals((1..6).map { "Gate $it" }, screen.tiles().map { it.title.toString() })
            screen.clickMore()
            val next = manager.top as GateOpenerScreen
            ScreenController(next).moveToState(Lifecycle.State.RESUMED)
            val grid = next.onGetTemplate() as GridTemplate
            assertEquals(Action.BACK, grid.header?.startHeaderAction)
            assertTrue(requireNotNull(grid.header).endHeaderActions.isEmpty())
            assertEquals("Gate 7", next.tiles().single().title.toString())
            manager.pop()
            assertSame(screen, manager.top)
            assertTrue(api.commands.isEmpty())
        }

    @Test
    fun pageSelectorRespectsApiOneLimitsAndBackReturnsThroughTheSelector() =
        withScreen(settingsWithGates(43)) { screen, repository ->
            val manager = screen.screenManager
            assertTrue((screen.onGetTemplate() as GridTemplate).header?.title.toString().contains("42 of 43"))
            screen.clickMore()
            val selector = manager.top
            ScreenController(selector).moveToState(Lifecycle.State.RESUMED)
            val list = selector.onGetTemplate() as ListTemplate
            assertEquals(Action.BACK, list.header?.startHeaderAction)
            val rows = requireNotNull(list.singleList).items.map { it as Row }
            assertEquals((2..7).map { "Page $it" }, rows.map { it.title.toString() })
            requireNotNull(rows.last().onClickDelegate).sendClick(object : OnDoneCallback {})

            val last = manager.top as GateOpenerScreen
            ScreenController(last).moveToState(Lifecycle.State.RESUMED)
            assertEquals((37..42).map { "Gate $it" }, last.tiles().map { it.title.toString() })
            repository.disconnect()
            assertNotNull((last.onGetTemplate() as GridTemplate).singleList?.noItemsMessage)
            manager.pop()
            assertSame(selector, manager.top)
            assertNotNull((selector.onGetTemplate() as ListTemplate).singleList?.noItemsMessage)
            manager.pop()
            assertSame(screen, manager.top)
            assertNotNull((screen.onGetTemplate() as GridTemplate).singleList?.noItemsMessage)
            assertTrue(api.commands.isEmpty())
        }

    @Test
    fun apiSevenHeadersKeepMoreAndBackActions() =
        withScreen(settingsWithGates(43), CarAppApiLevels.LEVEL_7) { screen, _ ->
            val grid = screen.onGetTemplate() as GridTemplate
            assertEquals(Action.APP_ICON, grid.header?.startHeaderAction)
            screen.clickMore()
            val selector = screen.screenManager.top
            ScreenController(selector).moveToState(Lifecycle.State.RESUMED)
            val list = selector.onGetTemplate() as ListTemplate
            assertEquals(Action.BACK, list.header?.startHeaderAction)
            assertTrue(requireNotNull(list.header).endHeaderActions.isEmpty())
            assertTrue(api.commands.isEmpty())
        }

    @Test
    fun clickSendsSelectedCommandOnceAndDisablesOnlyTilesForTheBusyEntity() {
        val close = gate.copy(id = "3", action = DeviceAction.COVER_CLOSE)
        withScreen(StoredSettings(connection, listOf(gate, close, light))) { screen, repository ->
            val click = requireNotNull(screen.tiles()[1].onClickDelegate)
            click.sendClick(object : OnDoneCallback {})
            withTimeout(5_000) { api.started.await() }

            val busy = screen.tiles()
            assertTrue(busy[0].isLoading)
            assertTrue(busy[1].isLoading)
            assertNull(busy[1].onClickDelegate)
            assertFalse(busy[2].isLoading)
            assertNotNull(busy[2].onClickDelegate)
            assertEquals(listOf(connection to close), api.commands)

            api.finish.complete(Unit)
            withTimeout(5_000) { repository.state.first { it.busy.isEmpty() } }
            assertNotNull(screen.tiles()[1].onClickDelegate)
        }
    }

    private fun GateOpenerScreen.tiles(): List<GridItem> =
        requireNotNull((onGetTemplate() as GridTemplate).singleList).items.map { it as GridItem }

    private fun settingsWithGates(count: Int) = StoredSettings(
        connection,
        (1..count).map { gate.copy(id = it.toString(), name = "Gate $it", entityId = "cover.test_$it") }
    )

    private fun GateOpenerScreen.clickMore() {
        val more = requireNotNull((onGetTemplate() as GridTemplate).header).endHeaderActions.single()
        assertEquals("More", more.title.toString())
        requireNotNull(more.onClickDelegate).sendClick(object : OnDoneCallback {})
    }

    @SuppressLint("RestrictedApi")
    private fun withScreen(
        settings: StoredSettings,
        carApiLevel: Int = CarAppApiLevels.LEVEL_1,
        test: suspend (GateOpenerScreen, GateRepository) -> Unit
    ) = runBlocking {
        withContext(Dispatchers.Main.immediate) {
            val storage = object : SettingsStorage {
                override val data = MutableStateFlow(settings)
                override suspend fun save(settings: StoredSettings) {
                    data.value = settings
                }
            }
            val repository = GateRepository(storage, api, this)
            repository.state.first { it.loaded }
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val car = TestCarContext.createCarContext(context)
            // TestCarContext has no real host to negotiate the Car API level.
            car.updateHandshakeInfo(HandshakeInfo("test.host", carApiLevel))
            val screen = GateOpenerScreen(car, repository)
            val controller = ScreenController(screen).moveToState(Lifecycle.State.RESUMED)
            try {
                test(screen, repository)
            } finally {
                controller.moveToState(Lifecycle.State.DESTROYED)
            }
        }
    }

    private class FakeApi : HomeApi {
        val commands = mutableListOf<Pair<Connection, Device>>()
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()

        override suspend fun test(connection: Connection) = Unit
        override suspend fun entities(connection: Connection): List<HomeEntity> = emptyList()

        override suspend fun execute(connection: Connection, device: Device) {
            commands.add(connection to device)
            started.complete(Unit)
            finish.await()
        }
    }
}
