package dev.cirrus.port.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState

/** One live policy per window, shared by Mica, in-app acrylic and the player. */
internal val LocalAdvancedEffects = staticCompositionLocalOf { true }
internal val LocalHighTextContrast = staticCompositionLocalOf { false }
internal data class WindowEffects(val advanced: Boolean, val highTextContrast: Boolean)

internal fun effectsAllowed(
    animatorScale: Float,
    powerSaver: Boolean,
    highContrast: Boolean,
): Boolean = animatorScale > 0f && !powerSaver && !highContrast

private const val HIGH_CONTRAST = "high_text_contrast_enabled"

private fun Context.systemWindowEffects(): WindowEffects {
    val scale = Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    val highContrast = runCatching {
        Settings.Secure.getInt(contentResolver, HIGH_CONTRAST, 0) != 0
    }.getOrDefault(false)
    val allowed = effectsAllowed(scale, getSystemService(PowerManager::class.java)?.isPowerSaveMode == true, highContrast)
    return WindowEffects(allowed, highContrast)
}

@Composable
internal fun rememberWindowEffects(batterySaver: Boolean): WindowEffects {
    val context = LocalContext.current
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    var system by remember(context) { mutableStateOf(context.systemWindowEffects()) }
    DisposableEffect(context) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { system = context.systemWindowEffects() }
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                system = context.systemWindowEffects()
            }
        }
        val resolver = context.contentResolver
        resolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer,
        )
        runCatching { resolver.registerContentObserver(Settings.Secure.getUriFor(HIGH_CONTRAST), false, observer) }
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        onDispose {
            resolver.unregisterContentObserver(observer)
            context.unregisterReceiver(receiver)
        }
    }
    return system.copy(advanced = system.advanced && !batterySaver && lifecycleState.isAtLeast(Lifecycle.State.RESUMED))
}
