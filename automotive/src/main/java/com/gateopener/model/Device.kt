package com.gateopener.model

import com.gateopener.R
import kotlinx.serialization.Serializable

@Serializable
data class Device(
    val id: String,
    val name: String,
    val entityId: String,
    val action: DeviceAction,
    val icon: DeviceIcon = DeviceIcon.GATE,
    val showInAndroidAuto: Boolean = true
)

@Serializable
enum class DeviceIcon(val drawable: Int, val label: String) {
    GATE(R.drawable.gate, "Brama"),
    GARAGE(R.drawable.garage, "Garaż"),
    LIGHT(R.drawable.bulb, "Światło"),
    POWER(R.drawable.power, "Zasilanie"),
    BUTTON(R.drawable.button, "Przycisk"),
    SCENE(R.drawable.scene, "Scena"),
    SCRIPT(R.drawable.play, "Skrypt")
}

@Serializable
enum class DeviceAction(val domain: String, val service: String, val label: String) {
    COVER_OPEN("cover", "open_cover", "Otwórz"),
    COVER_CLOSE("cover", "close_cover", "Zamknij"),
    COVER_STOP("cover", "stop_cover", "Zatrzymaj"),
    COVER_TOGGLE("cover", "toggle", "Przełącz"),
    SWITCH_ON("switch", "turn_on", "Włącz"),
    SWITCH_OFF("switch", "turn_off", "Wyłącz"),
    SWITCH_TOGGLE("switch", "toggle", "Przełącz"),
    LIGHT_ON("light", "turn_on", "Włącz"),
    LIGHT_OFF("light", "turn_off", "Wyłącz"),
    LIGHT_TOGGLE("light", "toggle", "Przełącz"),
    BUTTON_PRESS("button", "press", "Naciśnij"),
    SCENE_ON("scene", "turn_on", "Aktywuj"),
    SCRIPT_ON("script", "turn_on", "Uruchom");

    fun matches(entityId: String) =
        entityId.substringBefore('.') == domain && ENTITY_ID.matches(entityId)

    companion object {
        private val ENTITY_ID = Regex("[a-z_]+\\.[a-z0-9_]+")
    }
}

data class HomeEntity(
    val entityId: String,
    val name: String,
    val state: String,
    val deviceClass: String? = null,
    val supportedFeatures: Int? = null
) {
    val actions: List<DeviceAction>
        get() = DeviceAction.values().filter { action ->
            if (!action.matches(entityId)) return@filter false
            // HA CoverEntityFeature flags. Older integrations can omit the attribute.
            val flags = supportedFeatures ?: return@filter true
            when (action) {
                DeviceAction.COVER_OPEN -> flags and 1 != 0
                DeviceAction.COVER_CLOSE -> flags and 2 != 0
                DeviceAction.COVER_STOP -> flags and 8 != 0
                DeviceAction.COVER_TOGGLE -> flags and 3 == 3
                else -> true
            }
        }

    val suggestedIcon: DeviceIcon
        get() = when (entityId.substringBefore('.')) {
            "light" -> DeviceIcon.LIGHT
            "switch" -> DeviceIcon.POWER
            "button" -> DeviceIcon.BUTTON
            "scene" -> DeviceIcon.SCENE
            "script" -> DeviceIcon.SCRIPT
            else -> if (deviceClass == "garage") DeviceIcon.GARAGE else DeviceIcon.GATE
        }
}
