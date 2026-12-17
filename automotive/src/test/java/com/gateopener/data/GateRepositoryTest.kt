package com.gateopener.data

import com.gateopener.R
import com.gateopener.UiText
import com.gateopener.model.Device
import com.gateopener.model.DeviceAction
import com.gateopener.model.DeviceIcon
import com.gateopener.model.HomeEntity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class GateRepositoryTest {
    private val gate = Device("1", "Driveway", "cover.driveway", DeviceAction.COVER_OPEN)
    private val light = Device("2", "Porch light", "light.porch", DeviceAction.LIGHT_ON, DeviceIcon.LIGHT)
    private val original = Connection("https://home.example", "old-credential")
    private val api = FakeApi()
    private val storage = FakeStorage(StoredSettings(original, listOf(gate)))

    private suspend fun TestScope.repository(): GateRepository =
        GateRepository(storage, api, this).also { it.state.first { state -> state.loaded } }

    @Test
    fun loadsSavedDevicesWithoutPublishingCredentialsOrSendingAnything() = runTest {
        val repo = repository()
        assertEquals(GateState(loaded = true, baseUrl = original.baseUrl, devices = listOf(gate)), repo.state.value)
        assertFalse(repo.state.value.toString().contains(original.token))
        assertTrue(api.tested.isEmpty())
        assertTrue(api.commands.isEmpty())
    }

    @Test
    fun initialSetupRequiresATokenAndDisconnectClearsEverything() = runTest {
        storage.current = StoredSettings()
        val repo = repository()
        expectFailure { repo.configure(original.baseUrl, "", save = true) }
        expectFailure { repo.saveDevice(gate) }
        expectFailure { repo.entities() }
        assertTrue(api.tested.isEmpty())
        repo.configure(original.baseUrl, original.token, save = true)
        repo.saveDevice(gate)
        repo.disconnect()
        assertEquals(GateState(loaded = true), repo.state.value)
        assertNull(storage.current.connection)
        assertTrue(storage.current.devices.isEmpty())
        repo.execute(gate)
        assertTrue(api.commands.isEmpty())
    }

    @Test
    fun tokenRotationKeepsDevicesAndUpdatesDiscoveryAndCommandsImmediately() = runTest {
        val repo = repository()
        repo.configure("https://HOME.example/", "", save = false)
        assertEquals(original.token, api.tested.single().token)
        repo.configure(original.baseUrl, "  replacement  ", save = true)
        assertEquals("replacement", storage.current.connection?.token)
        assertFalse(repo.state.value.toString().contains("replacement"))
        assertEquals(listOf(gate), repo.state.value.devices)
        assertEquals(listOf(api.entity), repo.entities())
        assertEquals("replacement", api.queried.single().token)
        val result = repo.execute(gate)
        assertEquals("replacement", api.commands.single().first.token)
        assertEquals(gate, api.commands.single().second)
        assertEquals(R.string.command_accepted, result.id)
        assertEquals(2, result.args.size)
        val action = result.args.first() as UiText
        assertEquals(gate.action.labelRes, action.id)
        assertTrue(action.args.isEmpty())
        assertEquals(gate.name, result.args.last())
        assertFalse(result.args.contentToString().contains("replacement"))
    }

    @Test
    fun testingOrRejectingATokenDoesNotReplaceWorkingCredentials() = runTest {
        val repo = repository()
        repo.configure(original.baseUrl, "test-only", save = false)
        assertEquals("test-only", api.tested.single().token)
        api.onTest = { throw HaException(R.string.error_invalid_token) }
        expectFailure { repo.configure(original.baseUrl, "invalid", save = true) }
        assertSame(original, storage.current.connection)
        repo.execute(gate)
        assertSame(original, api.commands.single().first)
    }

    @Test
    fun newServerNeedsFreshCredentialsAndConfirmationBeforeClearingDevices() = runTest {
        val repo = repository()
        val other = "https://other.example"
        expectFailure { repo.configure(other, "", save = false) }
        expectFailure { repo.configure(other, "  ", save = true, replaceServer = true) }
        expectFailure { repo.configure(other, "new-server", save = true) }
        assertTrue(api.tested.isEmpty())
        repo.configure(other, "new-server", save = false)
        assertSame(original, storage.current.connection)
        assertEquals(listOf(gate), repo.state.value.devices)
        repo.configure(other, "new-server", save = true, replaceServer = true)
        assertEquals(listOf("new-server", "new-server"), api.tested.map { it.token })
        assertEquals(other, repo.state.value.baseUrl)
        assertEquals(other, storage.current.connection?.baseUrl)
        assertTrue(storage.current.devices.isEmpty())
        repo.execute(gate)
        assertTrue(api.commands.isEmpty())
    }

    @Test
    fun editsReorderAndDeletionSurviveReload() = runTest {
        val repo = repository()
        val hidden = gate.copy(name = "Garage", icon = DeviceIcon.GARAGE, showInAndroidAuto = false)
        repo.saveDevice(light)
        repo.saveDevice(hidden)
        assertEquals(listOf(hidden, light), repo.state.value.devices)
        repo.move(light.id, -1)
        repo.move(light.id, -1)
        assertEquals(listOf(light, hidden), repository().state.value.devices)
        repo.move(light.id, 1)
        assertEquals(listOf(hidden, light), storage.current.devices)
        repo.remove(gate.id)
        assertEquals(listOf(light), repository().state.value.devices)
        assertSame(original, storage.current.connection)
        repo.execute(gate)
        assertTrue(api.commands.isEmpty())
    }

    @Test
    fun invalidDeviceChangesDoNotAlterTheSavedList() = runTest {
        val repo = repository()
        expectFailure { repo.saveDevice(gate.copy(name = "  ")) }
        expectFailure { repo.saveDevice(gate.copy(name = "x".repeat(41))) }
        expectFailure { repo.saveDevice(gate.copy(action = DeviceAction.SWITCH_ON)) }
        assertEquals(listOf(gate), storage.current.devices)
        assertEquals(storage.current.devices, repo.state.value.devices)
    }

    @Test
    fun failedSaveDoesNotPublishChangesOrExposeStorageErrors() = runTest {
        val repo = repository()
        val before = repo.state.value
        storage.failWrite = true
        val failure = expectFailure { repo.configure(original.baseUrl, "sensitive-value", save = true) }
        assertFalse(failure.toString().contains("sensitive-value"))
        assertTrue(failure.uiText.args.isEmpty())
        assertNull(failure.cause)
        expectFailure { repo.remove(gate.id) }
        assertEquals(before, repo.state.value)
        assertSame(original, storage.current.connection)
        assertEquals(listOf(gate), storage.current.devices)
        repo.execute(gate)
        assertSame(original, api.commands.single().first)
    }

    @Test
    fun failedReadIsSanitizedAndCanBeRetried() = runTest {
        storage.failRead = true
        val repo = repository()
        assertNotNull(repo.state.value.error)
        assertTrue(requireNotNull(repo.state.value.error).args.isEmpty())
        assertFalse(repo.state.value.toString().contains(original.token))
        storage.failRead = false
        repo.load()
        assertNull(repo.state.value.error)
        assertEquals(listOf(gate), repo.state.value.devices)
    }

    @Test
    fun pendingCommandBlocksAllShortcutsForThatEntityOnly() = runTest {
        val repo = repository()
        val close = gate.copy(id = "3", action = DeviceAction.COVER_CLOSE)
        repo.saveDevice(close)
        repo.saveDevice(light)
        val release = CompletableDeferred<Unit>()
        api.onCommand = { if (api.commands.size == 1) release.await() }
        val pending = async(start = CoroutineStart.UNDISPATCHED) { repo.execute(gate) }
        assertEquals(setOf(gate.entityId), repo.state.value.busy)
        repo.execute(gate)
        repo.execute(close)
        repo.execute(light)
        assertEquals(listOf(gate, light), api.commands.map { it.second })
        assertEquals(setOf(gate.entityId), repo.state.value.busy)
        release.complete(Unit)
        pending.await()
        assertTrue(repo.state.value.busy.isEmpty())
        repo.execute(close)
        assertEquals(close, api.commands.last().second)
    }

    @Test
    fun failuresAndCancellationReleaseTheEntityWithoutRetrying() = runTest {
        val repo = repository()
        val failure = HaException(R.string.error_command_unconfirmed)
        api.onCommand = { throw failure }
        assertSame(failure.uiText, repo.execute(gate))
        assertTrue(repo.state.value.busy.isEmpty())
        assertEquals(1, api.commands.size)
        api.onCommand = { kotlinx.coroutines.awaitCancellation() }
        val pending = async(start = CoroutineStart.UNDISPATCHED) { repo.execute(gate) }
        pending.cancelAndJoin()
        assertTrue(repo.state.value.busy.isEmpty())
        assertEquals(2, api.commands.size)
    }

    @Test
    fun lateDiscoveryAndConnectionCheckCannotRestoreDisconnectedSettings() = runTest {
        val repo = repository()
        val release = CompletableDeferred<Unit>()
        api.onQuery = { release.await() }
        api.onTest = { release.await() }
        val discovery = async(start = CoroutineStart.UNDISPATCHED) { expectFailure { repo.entities() } }
        val configure = async(start = CoroutineStart.UNDISPATCHED) {
            expectFailure { repo.configure(original.baseUrl, "candidate", save = true) }
        }
        repo.disconnect()
        release.complete(Unit)
        discovery.await()
        configure.await()
        assertNull(storage.current.connection)
        assertEquals(GateState(loaded = true), repo.state.value)
    }

    private suspend fun expectFailure(block: suspend () -> Unit): HaException {
        try {
            block()
        } catch (e: HaException) {
            return e
        }
        throw AssertionError("Expected HaException")
    }

    private class FakeStorage(var current: StoredSettings) : SettingsStorage {
        var failRead = false
        var failWrite = false
        override val data = flow {
            if (failRead) throw IOException("Read error: ${current.connection?.token}")
            emit(current)
        }

        override suspend fun save(settings: StoredSettings) {
            if (failWrite) throw IOException("Write error: ${settings.connection?.token}")
            current = settings
        }
    }

    private class FakeApi : HomeApi {
        val entity = HomeEntity("cover.driveway", "Driveway", "closed")
        val tested = mutableListOf<Connection>()
        val queried = mutableListOf<Connection>()
        val commands = mutableListOf<Pair<Connection, Device>>()
        var onTest: suspend () -> Unit = {}
        var onQuery: suspend () -> Unit = {}
        var onCommand: suspend () -> Unit = {}

        override suspend fun test(connection: Connection) {
            tested.add(connection)
            onTest()
        }

        override suspend fun entities(connection: Connection): List<HomeEntity> {
            queried.add(connection)
            onQuery()
            return listOf(entity)
        }

        override suspend fun execute(connection: Connection, device: Device) {
            commands.add(connection to device)
            onCommand()
        }
    }
}
