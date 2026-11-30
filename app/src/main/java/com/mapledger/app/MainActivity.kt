package com.mapledger.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mapledger.app.data.SettingsRepository
import com.mapledger.app.map.amap.AmapPrivacy
import com.mapledger.app.ui.AppRoot
import com.mapledger.app.ui.screens.PrivacyScreen
import com.mapledger.app.ui.theme.MapLedgerTheme

class MainActivity : ComponentActivity() {
    companion object {
        const val ACTION_QUICK_PIN = "com.mapledger.app.action.QUICK_PIN"
        const val ACTION_QUICK_ONLINE = "com.mapledger.app.action.QUICK_ONLINE"
    }

    private val pendingQuickAction = mutableStateOf<String?>(null)

    private fun captureQuickAction(intent: Intent?) {
        val action = intent?.action ?: return
        if (action == ACTION_QUICK_PIN || action == ACTION_QUICK_ONLINE) {
            pendingQuickAction.value = action
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureQuickAction(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        captureQuickAction(intent)
        val settingsRepo = SettingsRepository.get(this)
        setContent {
            val settings by settingsRepo.settings.collectAsStateWithLifecycle()
            MapLedgerTheme(
                themeMode = settings.themeMode,
                accent = settings.accent,
                blurEnabled = settings.glassBlurEnabled,
                hapticsEnabled = settings.hapticsEnabled,
            ) {
                var agreed by remember { mutableStateOf(AmapPrivacy.isAgreed(this)) }
                Crossfade(agreed, animationSpec = tween(320), label = "gate") { ok ->
                    if (ok) AppRoot(
                        initialQuickAction = pendingQuickAction.value,
                        onConsumeQuickAction = { pendingQuickAction.value = null },
                    )
                    else PrivacyScreen(
                        onAgree = { AmapPrivacy.agree(this@MainActivity); agreed = true },
                        onDecline = { finish() },
                    )
                }
            }
        }
    }
}
