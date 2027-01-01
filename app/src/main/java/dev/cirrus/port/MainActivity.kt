package dev.cirrus.port

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.emoji2.text.EmojiCompat
import dev.cirrus.port.ui.CirrusApp

/** Start AndroidX's existing background font lookup before the first text
 * layout. A late EmojiCompat update invalidates even plain song labels. */
internal fun startEmojiMetadataLoad() {
    if (!EmojiCompat.isConfigured()) return
    val emoji = EmojiCompat.get()
    if (emoji.loadState == EmojiCompat.LOAD_STATE_DEFAULT) emoji.load()
}

class MainActivity : ComponentActivity() {
    private val vm: CirrusViewModel by viewModels()

    override fun onStart() {
        super.onStart()
        vm.playback.connect()
    }

    override fun onStop() {
        (application as CirrusApplication).playbackResume.checkpoint()
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startEmojiMetadataLoad()
        // The player already controls icon contrast. Keep the navigation
        // bar transparent on API 26–28 too, where AndroidX adds a scrim.
        enableEdgeToEdge(navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT))
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        // Restore user keyboard shortcuts (desktop KeyboardShortcuts.json equivalent).
        KeyboardShortcuts.load(vm.prefs)
        setContent {
            val view = LocalView.current
            val controller = remember(view) { WindowCompat.getInsetsController(window, view) }

            val permissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { }
            LaunchedEffect(Unit) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }

            CirrusApp(vm) { lightStatus, lightNavigation ->
                controller.isAppearanceLightStatusBars = lightStatus
                controller.isAppearanceLightNavigationBars = lightNavigation
            }
        }
    }

    /**
     * Hardware keyboard shortcuts (tablets with keyboard cases / Chromebooks).
     * Mirrors `KeyboardActionHandler`: skipped while a text box is focused or while the
     * shortcuts customization dialog is recording keys.
     */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val shortcutsAvailable = !KeyboardShortcuts.capturing && !TextInputState.focused &&
            vm.trackMenu == null && !vm.accountMenuOpen && !vm.showLogin && !vm.showLogoutConfirm
        if (shortcutsAvailable && event.repeatCount == 0 &&
            (keyCode == KeyEvent.KEYCODE_ESCAPE || (keyCode == KeyEvent.KEYCODE_DPAD_LEFT && event.isAltPressed)) &&
            (vm.showPlayer || vm.backStack.isNotEmpty())
        ) {
            onBackPressedDispatcher.onBackPressed()
            return true
        }
        if (shortcutsAvailable &&
            KeyboardShortcuts.handleKeyEvent(event) { actionKey -> performShortcut(actionKey) }
        ) {
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun performShortcut(actionKey: String): Boolean = when (actionKey) {
        KeyboardShortcuts.ACTION_PLAY_PAUSE -> {
            vm.playback.togglePlayPause()
            true
        }
        KeyboardShortcuts.ACTION_PREVIOUS -> {
            vm.playback.previous()
            true
        }
        KeyboardShortcuts.ACTION_NEXT -> {
            vm.playback.next()
            true
        }
        KeyboardShortcuts.ACTION_VOLUME_UP -> adjustVolume(10)
        KeyboardShortcuts.ACTION_VOLUME_DOWN -> adjustVolume(-10)
        else -> false
    }

    /** The app shortcuts and both audio flyouts share one gain. Physical
     * volume keys remain under Android's control. */
    private fun adjustVolume(delta: Int): Boolean {
        vm.audio.changeVolume(vm.audio.volume + delta)
        vm.showToast("应用音量 ${vm.audio.volume}%")
        return true
    }
}
