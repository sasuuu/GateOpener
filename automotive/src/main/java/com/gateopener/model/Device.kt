package com.gateopener.model

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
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
enum class DeviceIcon(@DrawableRes val drawable: Int, @StringRes val labelRes: Int) {
    GATE(R.drawable.gate, R.string.icon_gate),
    GARAGE(R.drawable.garage, R.string.icon_garage),
    LIGHT(R.drawable.bulb, R.string.icon_light),
    POWER(R.drawable.power, R.string.icon_power),
    BUTTON(R.drawable.button, R.string.icon_button),
    SCENE(R.drawable.scene, R.string.icon_scene),
    SCRIPT(R.drawable.play, R.string.icon_script)
}

@Serializable
enum class DeviceAction(val domain: String, val service: String, @StringRes val labelRes: Int) {
    COVER_OPEN("cover", "open_cover", R.string.action_open),
    COVER_CLOSE("cover", "close_cover", R.string.action_close),
    COVER_STOP("cover", "stop_cover", R.string.action_stop),
    COVER_TOGGLE("cover", "toggle", R.string.action_toggle),
    SWITCH_ON("switch", "turn_on", R.string.action_turn_on),
    SWITCH_OFF("switch", "turn_off", R.string.action_turn_off),
    SWITCH_TOGGLE("switch", "toggle", R.string.action_toggle),
    LIGHT_ON("light", "turn_on", R.string.action_turn_on),
    LIGHT_OFF("light", "turn_off", R.string.action_turn_off),
    LIGHT_TOGGLE("light", "toggle", R.string.action_toggle),
    BUTTON_PRESS("button", "press", R.string.action_press),
    SCENE_ON("scene", "turn_on", R.string.action_activate),
    SCRIPT_ON("script", "turn_on", R.string.action_run);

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
