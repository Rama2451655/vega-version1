package com.vega.assistant

import android.app.Application
import android.util.Log
import kotlinx.coroutines.launch

class VegaApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        com.vega.assistant.core.AudioRoute.appContext = applicationContext
        // Load saved parrot count/speed right away so the floating overlay uses them even before the app screen opens.
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default).launch {
            runCatching {
                com.vega.assistant.core.SettingsDataStore(this@VegaApplication, com.vega.assistant.core.KeystoreCryptoManager())
                    .settingsFlow.collect { }
            }
        }
        com.vega.assistant.ai.AssistantMemory.init(this)
        com.vega.assistant.ai.WakeVariantStore.init(this)
        // A second speech engine is only needed for incoming calls: start it a few seconds later so the app and the listener start fast
        // (CallVoice also starts it on demand if a call comes first).
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ com.vega.assistant.service.CallVoice.warmUp(this) }, 6_000L)
        val telephony = getSystemService(TELEPHONY_SERVICE) as? android.telephony.TelephonyManager
        @Suppress("DEPRECATION")
        val idle = runCatching { telephony?.callState == android.telephony.TelephonyManager.CALL_STATE_IDLE }.getOrDefault(false)
        if (idle) com.vega.assistant.service.CallVoice.restoreRinger(this)
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            Log.e("VegaCrashGuard", "Uncaught exception on ${thread.name}", throwable)
            previousHandler?.uncaughtException(thread, throwable)
        }
    }
}
