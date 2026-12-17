package com.gateopener.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gateopener.model.Device
import com.gateopener.model.DeviceAction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.KeyStore
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class SettingsStorageTest {
    private val keyAlias = "gateopener.test.${UUID.randomUUID()}"
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val file = File(context.noBackupFilesDir, "$keyAlias.datastore")
    private val connection = Connection("https://example.test", "only-for-local-testing")
    private val settings = StoredSettings(
        connection,
        listOf(
            Device("b", "Światło", "light.driveway", DeviceAction.LIGHT_ON, showInAndroidAuto = false),
            Device("a", "Brama", "cover.gate", DeviceAction.COVER_OPEN)
        )
    )

    @After
    fun cleanUp() {
        file.delete()
        deleteTestKey()
    }

    @Test
    fun settingsSurviveReopenAndAreEncryptedWithFreshIv() = runBlocking {
        withStorage { save(settings) }
        val original = file.readBytes()
        val raw = original.toString(Charsets.ISO_8859_1)
        assertFalse(raw.contains(connection.token))
        assertFalse(raw.contains(connection.baseUrl))
        assertFalse(raw.contains("cover.gate"))
        withStorage {
            val restored = data.first()
            assertEquals(connection.token, restored.connection?.token)
            assertEquals(connection.baseUrl, restored.connection?.baseUrl)
            assertEquals(settings.devices, restored.devices)
            save(settings)
        }
        assertFalse(original.contentEquals(file.readBytes()))
    }

    @Test
    fun tamperedFileClearsBothCredentialsAndShortcuts() = runBlocking {
        withStorage { save(settings) }
        val bytes = file.readBytes()
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        file.writeBytes(bytes)
        assertResetAndCanSaveAgain()
    }

    @Test
    fun missingKeyDoesNotPreventReconfiguration() = runBlocking {
        withStorage { save(settings) }
        deleteTestKey()
        assertResetAndCanSaveAgain()
    }

    private suspend fun assertResetAndCanSaveAgain() {
        withStorage {
            val reset = data.first()
            assertNull(reset.connection)
            assertTrue(reset.devices.isEmpty())
            save(settings)
        }
        withStorage { assertEquals(connection.token, data.first().connection?.token) }
    }

    private suspend fun withStorage(block: suspend AndroidSettingsStorage.() -> Unit) {
        val job = SupervisorJob()
        val storage = AndroidSettingsStorage(keyAlias, CoroutineScope(Dispatchers.IO + job)) { file }
        try {
            storage.block()
        } finally {
            job.cancelAndJoin()
        }
    }

    private fun deleteTestKey() {
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(keyAlias)
    }
}
