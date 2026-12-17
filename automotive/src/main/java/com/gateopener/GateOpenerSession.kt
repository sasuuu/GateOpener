package com.gateopener

import android.content.Intent
import androidx.car.app.Screen
import androidx.car.app.Session

class GateOpenerSession : Session() {
    override fun onCreateScreen(intent: Intent): Screen = GateOpenerScreen(carContext)
}
