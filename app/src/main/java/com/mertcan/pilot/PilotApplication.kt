package com.mertcan.pilot

import android.app.Application
import com.mertcan.pilot.setup.ModelBootstrapper
import com.mertcan.pilot.core.voice.PilotVoiceService
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class PilotApplication : Application() {
    override fun onCreate() {
        super.onCreate()

        // Clear a stale flag if Android recreated the process after killing the microphone service.
        getSharedPreferences(PilotVoiceService.VOICE_STATE_PREFS, MODE_PRIVATE)
            .edit()
            .putBoolean(PilotVoiceService.KEY_VOICE_ACTIVE, false)
            .apply()

        // Queue the local AI bundle on the first app launch.
        // The worker is constrained to unmetered networks (normally Wi-Fi).
        ModelBootstrapper.enqueueIfNeeded(this)
    }
}
