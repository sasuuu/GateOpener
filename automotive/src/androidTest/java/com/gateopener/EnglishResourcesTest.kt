package com.gateopener

import android.content.res.Configuration
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gateopener.model.DeviceAction
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class EnglishResourcesTest {
    @Test
    fun phoneCarAndMessagesUseEnglishWithAPolishSystemLocale() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val context = app.createConfigurationContext(Configuration().apply {
            setLocale(Locale.forLanguageTag("pl-PL"))
        })

        assertEquals("Add device", context.getString(R.string.add_device))
        assertEquals("Closed", context.getString(R.string.state_closed))
        assertEquals("Page 2", context.getString(R.string.car_page, 2))
        assertEquals(
            "Home Assistant returned an error (HTTP 503).",
            UiText(R.string.error_http, 503).resolve(context)
        )
        val command = UiText(R.string.command_accepted, UiText(DeviceAction.LIGHT_ON.labelRes), "Light 50%")
        assertEquals("Home Assistant accepted “Turn on” for Light 50%.", command.resolve(context))
    }
}
