package com.gateopener

import android.annotation.SuppressLint
import androidx.car.app.CarAppService
import androidx.car.app.Session
import androidx.car.app.validation.HostValidator

class GateOpenerService : CarAppService() {
    override fun onCreateSession(): Session = GateOpenerSession()

    @SuppressLint("PrivateResource")
    override fun createHostValidator(): HostValidator {
        return HostValidator.Builder(this)
            .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample)
            .build()
    }
}
