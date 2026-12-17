package com.gateopener.phone

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.AnnotatedString
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.gateopener.R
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

    private val tokenError = "Home Assistant rejected the token. Check it in GateOpener settings."
    private val server = "https://home.example"
    private val configured = StoredSettings(
        Connection(server, "original"),
        listOf(Device("one", "Driveway gate", "cover.driveway", DeviceAction.COVER_OPEN))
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
            if (connection.token == "invalid") throw HaException(R.string.error_invalid_token)
        }

        override suspend fun entities(connection: Connection): List<HomeEntity> {
            discovered = connection
            return listOf(
                HomeEntity("cover.driveway", "Driveway gate", "closed"),
                HomeEntity("light.path", "Path light", "on"),
                HomeEntity("sensor.temperature", "Thermometer", "21")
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
        compose.onNodeWithText("Your home in Android Auto").assertExists()
        tap("Connect to Home Assistant")
        enter("server", "$server/")
        compose.onNodeWithText("Verify and save").assertIsNotEnabled()
        enter("token", "invalid")
        tap("Test connection")
        compose.onNodeWithText(tokenError).assertExists()
        assertNull(storage.data.value.connection)

        enter("token", "accepted")
        compose.onNodeWithText(tokenError).assertDoesNotExist()
        tap("Test connection")
        compose.onNodeWithText("Connection successful").assertExists()
        assertNull(storage.data.value.connection)
        tap("Verify and save")
        compose.onNodeWithText("Add your first device").assertExists()
        assertEquals(server, storage.data.value.connection?.baseUrl)
        assertEquals("accepted", storage.data.value.connection?.token)
        assertEquals("accepted", api.discovered?.token)
    }

    @Test
    fun replacementTokenIsHiddenAndOnlyCommittedAfterSuccess() {
        start(configured)
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithTag("token")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        tap("Test connection")
        compose.onNodeWithText("Connection successful").assertExists()
        assertEquals("original", api.tested.single().token)
        enter("token", "invalid")
        compose.onNodeWithText("Connection successful").assertDoesNotExist()
        tap("Verify and save")
        compose.onNodeWithText(tokenError).assertExists()
        assertSame(configured, storage.data.value)
        enter("token", "replacement")
        tap("Verify and save")
        compose.onNodeWithText("Driveway gate").assertExists()
        assertEquals("replacement", api.discovered?.token)
        assertEquals("replacement", storage.data.value.connection?.token)
        assertEquals(configured.devices, storage.data.value.devices)
    }

    @Test
    fun newServerNeedsANewTokenAndConfirmation() {
        start(configured)
        compose.onNodeWithContentDescription("Settings").performClick()
        enter("server", "https://other.example")
        compose.onNodeWithText("Test connection").assertIsNotEnabled()
        compose.onNodeWithText("Verify and save").assertIsNotEnabled()
        enter("token", "another")
        tap("Verify and save")
        compose.onNodeWithText("Change server?").assertExists()
        assertTrue(api.tested.isEmpty())
        assertSame(configured, storage.data.value)
        compose.onNodeWithText("Change server").performClick()
        compose.onNodeWithText("Add your first device").assertExists()
        assertEquals("another", api.tested.single().token)
        assertEquals("https://other.example", storage.data.value.connection?.baseUrl)
        assertTrue(storage.data.value.devices.isEmpty())
    }

    @Test
    fun createsEditsMovesAndRemovesAShortcutWithoutSendingAnyCommands() {
        start(configured)
        compose.onNodeWithText("Add device").performClick()
        compose.onNodeWithText("Thermometer").assertDoesNotExist()
        compose.onNodeWithText("Path light").performClick()
        enter("deviceName", "Garden")
        tap("Turn off")
        compose.onNodeWithContentDescription("Power").performScrollTo().performClick()
        tap("Show in Android Auto")
        tap("Save device")
        compose.onNodeWithText("Phone only").assertExists()
        val item = storage.data.value.devices.last()
        assertEquals("Garden", item.name)
        assertEquals("light.path", item.entityId)
        assertEquals(DeviceAction.LIGHT_OFF, item.action)
        assertEquals(DeviceIcon.POWER, item.icon)
        assertEquals(false, item.showInAndroidAuto)

        compose.onNodeWithContentDescription("Options for Garden").performClick()
        compose.onNodeWithText("Move up").performClick()
        compose.waitForIdle()
        assertEquals(item, storage.data.value.devices.first())
        compose.onNodeWithContentDescription("Options for Garden").performClick()
        compose.onNodeWithText("Edit").performClick()
        enter("deviceName", "Driveway light")
        tap("Save device")
        compose.onNodeWithContentDescription("Options for Driveway light").performClick()
        compose.onNodeWithText("Edit").performClick()
        tap("Remove device")
        compose.onNodeWithText("Remove").performClick()
        compose.waitForIdle()
        assertEquals(configured.devices, storage.data.value.devices)
        assertTrue(api.commands.isEmpty())
    }

    @Test
    fun phoneCommandRequiresConfirmation() {
        start(configured)
        compose.onNodeWithText("Open").performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertTrue(api.commands.isEmpty())
        compose.onNodeWithText("Open").performClick()
        compose.onNode(hasText("Open") and hasAnyAncestor(isDialog())).performClick()
        compose.waitForIdle()
        assertEquals(configured.devices, api.commands)
        compose.onNodeWithText("Home Assistant accepted “Open” for Driveway gate.").assertExists()
    }

    @Test
    fun disconnectCanBeCancelledAndClearsShortcutsOnlyOnConfirmation() {
        start(configured)
        compose.onNodeWithContentDescription("Settings").performClick()
        tap("Remove connection")
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Remove connection?").assertDoesNotExist()
        assertSame(configured, storage.data.value)
        tap("Remove connection")
        compose.onNodeWithText("Remove").performClick()
        compose.onNodeWithText("Your home in Android Auto").assertExists()
        assertNull(storage.data.value.connection)
        assertTrue(storage.data.value.devices.isEmpty())
    }
}
