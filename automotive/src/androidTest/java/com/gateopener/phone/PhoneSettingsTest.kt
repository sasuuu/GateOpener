package com.gateopener.phone

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.AnnotatedString
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.gateopener.data.Connection
import com.gateopener.data.GateRepository
import com.gateopener.data.HaException
import com.gateopener.data.HomeApi
import com.gateopener.data.SettingsStorage
import com.gateopener.data.StoredSettings
import com.gateopener.model.Device
import com.gateopener.model.DeviceAction
import com.gateopener.model.DeviceIcon
import com.gateopener.model.HomeEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhoneSettingsTest {
    @get:Rule val compose = createComposeRule()

    private val server = "https://home.example"
    private val configured = StoredSettings(
        Connection(server, "original"),
        listOf(Device("one", "Wjazd", "cover.driveway", DeviceAction.COVER_OPEN))
    )
    private val storage = object : SettingsStorage {
        override val data = MutableStateFlow(StoredSettings())
        override suspend fun save(settings: StoredSettings) {
            data.value = settings
        }
    }
    private val api = object : HomeApi {
        val tested = mutableListOf<Connection>()
        val commands = mutableListOf<Device>()
        var discovered: Connection? = null

        override suspend fun test(connection: Connection) {
            tested.add(connection)
            if (connection.token == "invalid") throw HaException("Odrzucono token")
        }

        override suspend fun entities(connection: Connection): List<HomeEntity> {
            discovered = connection
            return listOf(
                HomeEntity("cover.driveway", "Wjazd", "closed"),
                HomeEntity("light.path", "Światło", "on"),
                HomeEntity("sensor.temperature", "Termometr", "21")
            )
        }

        override suspend fun execute(connection: Connection, device: Device) {
            commands.add(device)
        }
    }

    private fun start(settings: StoredSettings = StoredSettings()) {
        storage.data.value = settings
        val repository = runBlocking { GateRepository(storage, api, this) }
        val model = GateViewModel(repository)
        compose.setContent { GateApp(model) }
    }

    private fun tap(text: String) {
        compose.onNodeWithText(text).performScrollTo().performClick()
    }

    private fun enter(tag: String, value: String) {
        compose.onNodeWithTag(tag).performScrollTo().performTextReplacement(value)
    }

    @Test
    fun welcomeTestsCredentialsWithoutSavingUntilConfirmed() {
        start()
        compose.onNodeWithText("Twój dom w Android Auto").assertExists()
        tap("Połącz z Home Assistant")
        enter("server", "$server/")
        compose.onNodeWithText("Sprawdź i zapisz").assertIsNotEnabled()
        enter("token", "invalid")
        tap("Testuj połączenie")
        compose.onNodeWithText("Odrzucono token").assertExists()
        assertNull(storage.data.value.connection)

        enter("token", "accepted")
        compose.onNodeWithText("Odrzucono token").assertDoesNotExist()
        tap("Testuj połączenie")
        compose.onNodeWithText("Połączenie działa").assertExists()
        assertNull(storage.data.value.connection)
        tap("Sprawdź i zapisz")
        compose.onNodeWithText("Dodaj pierwsze urządzenie").assertExists()
        assertEquals(server, storage.data.value.connection?.baseUrl)
        assertEquals("accepted", storage.data.value.connection?.token)
        assertEquals("accepted", api.discovered?.token)
    }

    @Test
    fun replacementTokenIsHiddenAndOnlyCommittedAfterSuccess() {
        start(configured)
        compose.onNodeWithContentDescription("Ustawienia").performClick()
        compose.onNodeWithTag("token")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        tap("Testuj połączenie")
        compose.onNodeWithText("Połączenie działa").assertExists()
        assertEquals("original", api.tested.single().token)
        enter("token", "invalid")
        compose.onNodeWithText("Połączenie działa").assertDoesNotExist()
        tap("Sprawdź i zapisz")
        compose.onNodeWithText("Odrzucono token").assertExists()
        assertSame(configured, storage.data.value)
        enter("token", "replacement")
        tap("Sprawdź i zapisz")
        compose.onNodeWithText("Wjazd").assertExists()
        assertEquals("replacement", api.discovered?.token)
        assertEquals("replacement", storage.data.value.connection?.token)
        assertEquals(configured.devices, storage.data.value.devices)
    }

    @Test
    fun newServerNeedsANewTokenAndConfirmation() {
        start(configured)
        compose.onNodeWithContentDescription("Ustawienia").performClick()
        enter("server", "https://other.example")
        compose.onNodeWithText("Testuj połączenie").assertIsNotEnabled()
        compose.onNodeWithText("Sprawdź i zapisz").assertIsNotEnabled()
        enter("token", "another")
        tap("Sprawdź i zapisz")
        compose.onNodeWithText("Zmienić serwer?").assertExists()
        assertTrue(api.tested.isEmpty())
        assertSame(configured, storage.data.value)
        compose.onNodeWithText("Zmień serwer").performClick()
        compose.onNodeWithText("Dodaj pierwsze urządzenie").assertExists()
        assertEquals("another", api.tested.single().token)
        assertEquals("https://other.example", storage.data.value.connection?.baseUrl)
        assertTrue(storage.data.value.devices.isEmpty())
    }

    @Test
    fun createsEditsMovesAndRemovesAShortcutWithoutSendingAnyCommands() {
        start(configured)
        compose.onNodeWithText("Dodaj urządzenie").performClick()
        compose.onNodeWithText("Termometr").assertDoesNotExist()
        compose.onNodeWithText("Światło").performClick()
        enter("deviceName", "Ogród")
        tap("Wyłącz")
        compose.onNodeWithContentDescription("Zasilanie").performScrollTo().performClick()
        tap("Pokaż w Android Auto")
        tap("Zapisz urządzenie")
        compose.onNodeWithText("Tylko telefon").assertExists()
        val item = storage.data.value.devices.last()
        assertEquals("Ogród", item.name)
        assertEquals("light.path", item.entityId)
        assertEquals(DeviceAction.LIGHT_OFF, item.action)
        assertEquals(DeviceIcon.POWER, item.icon)
        assertEquals(false, item.showInAndroidAuto)

        compose.onNodeWithContentDescription("Opcje Ogród").performClick()
        compose.onNodeWithText("Przesuń w górę").performClick()
        compose.waitForIdle()
        assertEquals(item, storage.data.value.devices.first())
        compose.onNodeWithContentDescription("Opcje Ogród").performClick()
        compose.onNodeWithText("Edytuj").performClick()
        enter("deviceName", "Podjazd")
        tap("Zapisz urządzenie")
        compose.onNodeWithContentDescription("Opcje Podjazd").performClick()
        compose.onNodeWithText("Edytuj").performClick()
        tap("Usuń urządzenie")
        compose.onNodeWithText("Usuń").performClick()
        compose.waitForIdle()
        assertEquals(configured.devices, storage.data.value.devices)
        assertTrue(api.commands.isEmpty())
    }

    @Test
    fun phoneCommandRequiresConfirmation() {
        start(configured)
        compose.onNodeWithText("Otwórz").performClick()
        compose.onNodeWithText("Anuluj").performClick()
        assertTrue(api.commands.isEmpty())
        compose.onNodeWithText("Otwórz").performClick()
        compose.onNode(hasText("Otwórz") and hasAnyAncestor(isDialog())).performClick()
        compose.waitForIdle()
        assertEquals(configured.devices, api.commands)
    }

    @Test
    fun disconnectCanBeCancelledAndClearsShortcutsOnlyOnConfirmation() {
        start(configured)
        compose.onNodeWithContentDescription("Ustawienia").performClick()
        tap("Usuń połączenie")
        compose.onNodeWithText("Anuluj").performClick()
        compose.onNodeWithText("Usunąć połączenie?").assertDoesNotExist()
        assertSame(configured, storage.data.value)
        tap("Usuń połączenie")
        compose.onNodeWithText("Usuń").performClick()
        compose.onNodeWithText("Twój dom w Android Auto").assertExists()
        assertNull(storage.data.value.connection)
        assertTrue(storage.data.value.devices.isEmpty())
    }
}
