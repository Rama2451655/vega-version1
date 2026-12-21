package com.vega.assistant

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.vega.assistant.core.AppForeground
import com.vega.assistant.ui.screens.VegaCompleteApp
import com.vega.assistant.ui.theme.VegaTheme
import com.vega.assistant.ui.viewmodel.VegaViewModel

class MainActivity : ComponentActivity() {
    private val vm: VegaViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyLockScreenFlags()
        enableEdgeToEdge()
        vm.attachActivity(this)
        com.vega.assistant.service.SuperSaver.requestBatteryExemptionOnce(this)
        handleIncomingIntent(intent)
        setContent {
            VegaTheme {
                val name = com.vega.assistant.core.AppName.current
                androidx.compose.runtime.LaunchedEffect(name) {
                    runCatching {
                        setTaskDescription(android.app.ActivityManager.TaskDescription(name, com.vega.assistant.core.AppIdentity.iconBitmap(name, 128)))
                    }
                    com.vega.assistant.core.AppIdentity.apply(applicationContext, name)
                }
                VegaCompleteApp(vm = vm)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        AppForeground.visible = true
    }

    override fun onStop() {
        AppForeground.visible = false
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }


    private fun applyLockScreenFlags() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.getBooleanExtra("open_companion", false) == true) {
            intent.removeExtra("open_companion")
            if (intent.getBooleanExtra("companion_call", false)) {
                intent.removeExtra("companion_call")
                com.vega.assistant.companion.CompanionCallFlag.incoming = true
            }
            vm.requestOpenCompanion()
        }
        val quickCmd = intent?.getStringExtra("vega_quick_cmd")?.trim().orEmpty()
        if (quickCmd.isNotEmpty()) {
            intent?.removeExtra("vega_quick_cmd")
            if (intent?.getBooleanExtra("vega_from_wake", false) == true) {
                intent?.removeExtra("vega_from_wake")
                vm.markWakeTriggered()
            }
            vm.submitCommand(quickCmd, fromVoice = false)
        }
    }
}
