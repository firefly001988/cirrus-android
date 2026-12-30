package dev.cirrus.port.player

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.Equalizer
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Immutable
internal data class OutputChoice(val id: Int, val name: String)

/** Native Android equalizers expose their own centre frequencies and millibel limits. */
internal data class TonePanel(
    val frequenciesHz: List<Int>,
    val gains: List<Int>,
    val minimum: Int,
    val maximum: Int,
    val presets: List<String>,
    val selection: Int,
) {
    companion object {
        const val OFF = -2
        const val CUSTOM = -1
    }
}

internal fun volumeAfterMute(current: Int, lastAudible: Int): Int =
    if (current > 0) 0 else lastAudible.takeIf { it in 1..100 } ?: 50

internal fun bandLevel(value: Float, minimum: Int, maximum: Int): Int =
    ((value / 50f).roundToInt() * 50).coerceIn(minimum, maximum)

private val systemRoute = OutputChoice(0, "系统默认")

/**
 * The activity and PlaybackService share an application process. Volume and
 * preferred output belong only to this ExoPlayer. The hardware keys continue
 * to control Android's media stream. Routing IDs expire with the device.
 */
@Stable
@OptIn(UnstableApi::class)
internal class PlaybackAudio(context: Context) {
    private val prefs = context.getSharedPreferences("cirrus_audio", Context.MODE_PRIVATE)
    private val audio = context.getSystemService(AudioManager::class.java)
    private var player: ExoPlayer? = null
    private var lastAudible = prefs.getInt("before_mute", 50)
    var volume by mutableIntStateOf(prefs.getInt("volume", 100).coerceIn(0, 100))
        private set
    var devices by mutableStateOf(listOf(systemRoute))
        private set
    var outputId by mutableIntStateOf(0)
        private set
    private var deviceMap = emptyMap<Int, AudioDeviceInfo>()
    private val devicesChanged = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = refreshOutputs()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = refreshOutputs()
    }
    private val playerEvents = object : Player.Listener {
        override fun onAudioSessionIdChanged(audioSessionId: Int) = updateSession(audioSessionId)
        override fun onVolumeChanged(value: Float) {
            volume = (value * 100f).roundToInt().coerceIn(0, 100)
        }
    }

    fun attach(exo: ExoPlayer) {
        if (player === exo) return
        detach()
        player = exo
        exo.volume = volume / 100f
        exo.addListener(playerEvents)
        updateSession(exo.audioSessionId)
        audio?.registerAudioDeviceCallback(devicesChanged, Handler(Looper.getMainLooper()))
        refreshOutputs()
    }

    fun detach() {
        player?.removeListener(playerEvents)
        if (player != null) audio?.unregisterAudioDeviceCallback(devicesChanged)
        player = null
        outputId = 0
        deviceMap = emptyMap()
        devices = listOf(systemRoute)
        updateSession(0)
    }

    fun changeVolume(percent: Int, save: Boolean = true) {
        val next = percent.coerceIn(0, 100)
        if (next > 0) lastAudible = next
        else if (volume > 0) lastAudible = volume
        if (next != volume) {
            volume = next
            player?.volume = next / 100f
        }
        if (save) prefs.edit().putInt("volume", next).putInt("before_mute", lastAudible).apply()
    }

    fun toggleMute() = changeVolume(volumeAfterMute(volume, lastAudible))

    fun chooseOutput(id: Int): Boolean {
        val target = if (id == 0) null else deviceMap[id] ?: return false
        val current = player ?: return false
        return runCatching {
            current.setPreferredAudioDevice(target)
            outputId = id
        }.isSuccess
    }

    private fun refreshOutputs() {
        if (player == null) return
        val connected = runCatching { audio?.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull()
        val choices = connected.orEmpty().mapNotNull { device ->
            val kind = when (device.type) {
                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "内置扬声器"
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET -> "有线耳机"
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET,
                AudioDeviceInfo.TYPE_BLE_SPEAKER -> "蓝牙音频"
                AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_HDMI_ARC, AudioDeviceInfo.TYPE_HDMI_EARC -> "HDMI"
                AudioDeviceInfo.TYPE_USB_ACCESSORY, AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> "USB 音频"
                AudioDeviceInfo.TYPE_AUX_LINE, AudioDeviceInfo.TYPE_LINE_ANALOG -> "音频输出"
                else -> return@mapNotNull null
            }
            val label = if (device.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) kind else
                device.productName?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: kind
            device to OutputChoice(device.id, label)
        }
        deviceMap = choices.associate { it.first.id to it.first }
        if (outputId != 0 && outputId !in deviceMap) {
            chooseOutput(0)
            outputId = 0
        }
        devices = listOf(systemRoute) + choices.map { it.second }
    }

    // All effect construction, binder calls and release are serialized off the UI thread.
    // This engine is never attached to the global session (id 0).
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    @kotlin.OptIn(ExperimentalCoroutinesApi::class)
    private val worker = Dispatchers.IO.limitedParallelism(1)
    private var audioSession = 0
    private var effect: Equalizer? = null // accessed on worker only
    private var generation = 0
    private var observing = false
    var tones by mutableStateOf<TonePanel?>(null)
        private set
    var loading by mutableStateOf(false)
        private set

    private fun updateSession(id: Int) {
        val next = id.coerceAtLeast(0)
        if (next == audioSession) return
        generation++
        audioSession = next
        tones = null
        loading = false
        scope.launch { withContext(worker) { releaseEffect() } }
        if (observing || prefs.getInt("preset", TonePanel.OFF) != TonePanel.OFF) loadTones()
    }

    fun showPanel() {
        observing = true
        refreshOutputs()
        loadTones()
    }

    fun hidePanel() { observing = false }

    private fun releaseEffect() {
        runCatching { effect?.release() }
        effect = null
    }

    private fun loadTones() {
        val session = audioSession
        if (session <= 0 || tones != null || loading) return
        loading = true
        effectCommand {
            releaseEffect()
            val eq = Equalizer(0, session)
            effect = eq
            check(eq.hasControl())
            val limits = eq.bandLevelRange
            val count = eq.numberOfBands.toInt()
            check(count > 0 && limits.size >= 2 && limits[0] < limits[1])
            val panel = TonePanel(
                frequenciesHz = List(count) { eq.getCenterFreq(it.toShort()) / 1000 },
                gains = List(count) { 0 },
                minimum = limits[0].toInt(), maximum = limits[1].toInt(),
                presets = List(eq.numberOfPresets.toInt()) { eq.getPresetName(it.toShort()).orEmpty().ifBlank { "预设 ${it + 1}" } },
                selection = TonePanel.OFF,
            )
            applyPreset(eq, panel, prefs.getInt("preset", TonePanel.OFF))
        }
    }

    fun selectPreset(index: Int) {
        val layout = tones ?: return
        effectCommand {
            val next = applyPreset(requireNotNull(effect), layout, index)
            prefs.edit().putInt("preset", next.selection).apply()
            next
        }
    }

    private fun applyPreset(eq: Equalizer, layout: TonePanel, requested: Int): TonePanel {
        val selection = when {
            requested in layout.presets.indices -> {
                eq.usePreset(requested.toShort())
                requested
            }
            requested == TonePanel.CUSTOM -> {
                layout.frequenciesHz.forEachIndexed { index, hz ->
                    val value = prefs.getInt("custom_$hz", 0).coerceIn(layout.minimum, layout.maximum)
                    eq.setBandLevel(index.toShort(), value.toShort())
                }
                TonePanel.CUSTOM
            }
            else -> TonePanel.OFF
        }
        check(eq.setEnabled(selection != TonePanel.OFF) == 0)
        val levels = layout.gains.indices.map { if (selection == TonePanel.OFF) 0 else eq.getBandLevel(it.toShort()).toInt() }
        return layout.copy(selection = selection, gains = levels)
    }

    fun changeBand(index: Int, value: Float) {
        val current = tones ?: return
        if (index !in current.gains.indices || !value.isFinite()) return
        val level = bandLevel(value, current.minimum, current.maximum)
        val updated = current.gains.toMutableList().also { it[index] = level }
        val next = current.copy(selection = TonePanel.CUSTOM, gains = updated)
        tones = next
        effectCommand {
            val eq = requireNotNull(effect)
            // Copy the current curve when editing a preset. An untouched band
            // must not jump to a previous custom value or to zero.
            if (current.selection != TonePanel.CUSTOM) {
                updated.forEachIndexed { i, gain -> eq.setBandLevel(i.toShort(), gain.toShort()) }
                check(eq.setEnabled(true) == 0)
            } else eq.setBandLevel(index.toShort(), level.toShort())
            val edit = prefs.edit().putInt("preset", TonePanel.CUSTOM)
            updated.forEachIndexed { i, gain -> edit.putInt("custom_${current.frequenciesHz[i]}", gain) }
            edit.apply()
            next
        }
    }

    private fun effectCommand(command: () -> TonePanel) {
        val ticket = ++generation
        scope.launch {
            val panel = withContext(worker) {
                try {
                    command()
                } catch (_: RuntimeException) {
                    // Some output paths have no equalizer or lose effect control
                    // during a route change. Keep volume and routing available.
                    releaseEffect()
                    null
                }
            }
            if (ticket == generation) {
                tones = panel
                loading = false
            }
        }
    }
}
