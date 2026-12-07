package com.mertcan.pilot

import android.app.Application
import com.mertcan.pilot.setup.ModelBootstrapper
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class PilotApplication : Application() {
    override fun onCreate() {
        super.onCreate()

        // Queue the local AI bundle on the first app launch.
        // The worker is constrained to unmetered networks (normally Wi-Fi).
        ModelBootstrapper.enqueueIfNeeded(this)
    }
}
