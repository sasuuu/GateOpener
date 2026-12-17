package com.gateopener.data

import com.gateopener.model.Device
import com.gateopener.model.DeviceAction
import com.gateopener.model.DeviceIcon
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class StoredSettingsTest {
    @Test
    fun readsVersion10SettingsWithDefaultAndExplicitShortcutOptions() {
        // The decrypted payload from version 10 omits properties with default values.
        val payload = """
            {
              "connection": {"baseUrl":"https://home.example","token":"test-token"},
              "devices": [
                {"id":"a","name":"Gate","entityId":"cover.gate","action":"COVER_OPEN"},
                {"id":"b","name":"Light","entityId":"light.path","action":"LIGHT_ON",
                 "icon":"LIGHT","showInAndroidAuto":false}
              ]
            }
        """.trimIndent()

        val restored = Json.decodeFromString<StoredSettings>(payload)

        assertEquals("https://home.example", restored.connection?.baseUrl)
        assertEquals("test-token", restored.connection?.token)
        assertEquals(
            listOf(
                Device("a", "Gate", "cover.gate", DeviceAction.COVER_OPEN, DeviceIcon.GATE, true),
                Device("b", "Light", "light.path", DeviceAction.LIGHT_ON, DeviceIcon.LIGHT, false)
            ),
            restored.devices
        )
    }
}
