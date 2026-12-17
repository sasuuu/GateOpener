package com.gateopener

import android.app.Application
import com.gateopener.data.AndroidSettingsStorage
import com.gateopener.data.GateRepository
import com.gateopener.data.HomeAssistantClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class GateOpenerApplication : Application() {
    val repository by lazy {
        GateRepository(
            AndroidSettingsStorage(this),
            HomeAssistantClient(),
            CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        )
    }
}
