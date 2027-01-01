package dev.cirrus.port.player

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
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
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Immutable
internal data class OutputChoice(val id: Int, val name: String)

/** Frequency labels in Hz, gains and limits in millibels. */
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
    internal val restarts = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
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
        audio?.registerAudioDeviceCallback(devicesChanged, Handler(Looper.getMainLooper()))
        refreshOutputs()
    }

    // The controller estimates progress between session updates. The local
    // sink's player can be stalled while that estimate still advances.
    fun playingPosition(trackId: Long?): Long? {
        val exo = player ?: return null
        if (trackId == null || exo.applicationLooper != Looper.myLooper() ||
            exo.currentMediaItem?.mediaId?.toLongOrNull() != trackId || !exo.isPlaying) return null
        return exo.currentPosition.coerceAtLeast(0L)
    }

    fun detach() {
        player?.removeListener(playerEvents)
        if (player != null) audio?.unregisterAudioDeviceCallback(devicesChanged)
        player = null
        outputId = 0
        deviceMap = emptyMap()
        devices = listOf(systemRoute)
        hidePanel()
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

    // The audio renderer consumes immutable curves; only the UI thread mutates
    // the editor and the saved custom preset. A drag never writes preferences.
    @Volatile private var rendererGains = neutralCurve
    private var custom = neutralCurve
    private val handler = Handler(Looper.getMainLooper())
    private var dirty = false
    private val writeSettings = Runnable { saveSettings() }
    var tones by mutableStateOf<TonePanel?>(null)
        private set
    val loading: Boolean get() = tones == null

    init {
        CoroutineScope(Dispatchers.Main.immediate).launch {
            val saved = withContext(Dispatchers.IO) {
                val bands = prefs.all.mapNotNull { (name, level) ->
                    val frequency = name.removePrefix("custom_").toIntOrNull()
                    if (name.startsWith("custom_") && frequency != null && frequency > 0 && level is Int) {
                        frequency to level.coerceIn(-1500, 1500)
                    } else null
                }
                // Migrate device-specific centre frequencies by closest octave.
                val curve = EQ_FREQUENCIES.map { hz ->
                    bands.minByOrNull { (previous, _) ->
                        kotlin.math.abs(kotlin.math.ln(previous.toDouble() / hz))
                    }?.second ?: 0
                }
                prefs.getInt("preset", TonePanel.OFF) to curve
            }
            custom = saved.second
            val panel = panelFor(saved.first)
            rendererGains = panel.gains
            tones = panel
        }
    }

    fun newProcessor(progress: OutputProgress?) = ToneAudioProcessor(progress) { rendererGains }

    fun showPanel() = refreshOutputs()

    fun hidePanel() {
        tones?.let { rendererGains = it.gains }
        saveSettings()
    }

    private fun panelFor(index: Int): TonePanel {
        val selection = index.takeIf { it in tonePresets.indices || it == TonePanel.CUSTOM } ?: TonePanel.OFF
        return TonePanel(
            EQ_FREQUENCIES,
            when (selection) {
                TonePanel.OFF -> neutralCurve
                TonePanel.CUSTOM -> custom
                else -> tonePresets[selection].second
            },
            -1500, 1500, tonePresets.map { it.first }, selection,
        )
    }

    fun selectPreset(index: Int) {
        if (tones == null) return
        applyPanel(panelFor(index))
    }

    fun previewBand(index: Int, level: Int?) {
        val panel = tones ?: return
        if (index !in panel.gains.indices) return
        rendererGains = if (level == null) panel.gains else panel.gains.toMutableList().also {
            it[index] = level.coerceIn(panel.minimum, panel.maximum)
        }
    }

    fun changeBand(index: Int, value: Float) {
        val current = tones ?: return
        if (index !in current.gains.indices || !value.isFinite()) return
        val level = bandLevel(value, current.minimum, current.maximum)
        if (current.gains[index] == level) {
            rendererGains = current.gains
            return
        }
        custom = current.gains.toMutableList().also { it[index] = level }
        applyPanel(current.copy(selection = TonePanel.CUSTOM, gains = custom))
    }

    private fun applyPanel(panel: TonePanel) {
        rendererGains = panel.gains
        if (tones == panel) return
        tones = panel
        dirty = true
        handler.removeCallbacks(writeSettings)
        handler.postDelayed(writeSettings, 220)
    }

    private fun saveSettings() {
        if (!dirty) return
        val panel = tones ?: return
        dirty = false
        handler.removeCallbacks(writeSettings)
        val edit = prefs.edit().putInt("preset", panel.selection)
        custom.forEachIndexed { i, value -> edit.putInt("custom_${EQ_FREQUENCIES[i]}", value) }
        edit.apply()
    }
}

// Keep the familiar Android five-band order, millibel units and preset IDs
// across output route and audio session changes.
private val neutralCurve = List(EQ_FREQUENCIES.size) { 0 }
private val tonePresets = listOf(
    "常规" to listOf(300, 0, 0, 0, 300),
    "古典" to listOf(500, 300, -200, 400, 400),
    "舞曲" to listOf(600, 0, 200, 400, 100),
    "平直" to neutralCurve,
    "民谣" to listOf(300, 0, 0, 200, -100),
    "重金属" to listOf(400, 100, 900, 300, 0),
    "嘻哈" to listOf(500, 300, 0, 100, 300),
    "爵士" to listOf(400, 200, -200, 200, 500),
    "流行" to listOf(-100, 200, 500, 100, -200),
    "摇滚" to listOf(500, 300, -100, 300, 500),
)
