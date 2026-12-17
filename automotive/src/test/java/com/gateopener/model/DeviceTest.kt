package com.gateopener.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceTest {
    private val cover = HomeEntity("cover.driveway", "Driveway", "closed", "gate")

    @Test
    fun coverActionsRespectSupportedFeaturesAndRequireBothDirectionsForToggle() {
        fun actions(flags: Int?) = cover.copy(supportedFeatures = flags).actions.toSet()

        assertTrue(actions(0).isEmpty())
        assertTrue(actions(4).isEmpty()) // Position control alone does not imply open or close.
        assertEquals(setOf(DeviceAction.COVER_OPEN), actions(1))
        assertEquals(setOf(DeviceAction.COVER_CLOSE), actions(2))
        assertEquals(setOf(DeviceAction.COVER_STOP), actions(8))
        assertEquals(setOf(DeviceAction.COVER_STOP, DeviceAction.COVER_OPEN), actions(9))
        val both = setOf(DeviceAction.COVER_OPEN, DeviceAction.COVER_CLOSE, DeviceAction.COVER_TOGGLE)
        assertEquals(both, actions(3))
        assertEquals(both + DeviceAction.COVER_STOP, actions(11))
        assertEquals(actions(11), actions(null))
    }

    @Test
    fun domainsExposeOnlyTheirOwnServicesAndSuggestAnAppropriateIcon() {
        fun checkDomain(domain: String, icon: DeviceIcon, vararg services: String) {
            val entity = HomeEntity("$domain.example", "Test", "unknown", supportedFeatures = 0)
            assertEquals(services.toSet(), entity.actions.map { it.service }.toSet())
            assertTrue(entity.actions.all { it.domain == domain })
            assertEquals(icon, entity.suggestedIcon)
        }

        checkDomain("switch", DeviceIcon.POWER, "turn_on", "turn_off", "toggle")
        checkDomain("light", DeviceIcon.LIGHT, "turn_on", "turn_off", "toggle")
        checkDomain("button", DeviceIcon.BUTTON, "press")
        checkDomain("scene", DeviceIcon.SCENE, "turn_on")
        checkDomain("script", DeviceIcon.SCRIPT, "turn_on")
        assertEquals(DeviceIcon.GATE, cover.suggestedIcon)
        assertEquals(DeviceIcon.GARAGE, cover.copy(deviceClass = "garage").suggestedIcon)
        assertTrue(HomeEntity("sensor.outside", "Temperature", "16").actions.isEmpty())
    }

    @Test
    fun actionsOnlyAcceptASingleWellFormedEntityOfTheCorrectDomain() {
        val open = DeviceAction.COVER_OPEN
        assertTrue(open.matches("cover.gate_2"))
        listOf(
            "all", "light.gate", "cover", "cover.", "cover.gate.2", "cover.Gate",
            "cover.gate,cover.other", "cover.gate/other", "cover.gate\n"
        ).forEach { id ->
            assertFalse(id, open.matches(id))
        }
    }
}
