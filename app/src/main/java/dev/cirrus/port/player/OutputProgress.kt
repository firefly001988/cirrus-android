package dev.cirrus.port.player

/**
 * The session can report PLAYING while its audio clock is frozen. Conversely,
 * a quiet recording still produces PCM and its clock moves forward. Only
 * observe active playback, and discard the window on pause, seek or EOS.
 */
internal class OutputProgress {
    @Volatile var lastPcmMs = -1L
    private var sample = -1L
    private var sampleTime = 0L
    private var clockTime = 0L
    private var furthest = 0L
    private var samplePosition = 0L
    private var attempted = false
    var resumeAtMs = 0L
        private set

    fun reset(newItem: Boolean = false) {
        sample = -1L
        if (newItem) attempted = false
    }

    fun stalled(nowMs: Long, positionMs: Long, durationMs: Long): Boolean {
        val last = lastPcmMs
        if (attempted || last < 0L || durationMs <= 0 || durationMs - positionMs < 1500L) {
            reset()
            return false
        }
        if (sample < 0 || positionMs > furthest + 100) {
            furthest = positionMs
            clockTime = nowMs
        }
        if (sample != last) {
            sample = last
            sampleTime = nowMs
            samplePosition = positionMs
        }
        // Small backwards clock corrections are not evidence of playback.
        val starved = nowMs - sampleTime >= 2250L
        if (!starved && nowMs - clockTime < 3000L) return false
        resumeAtMs = minOf(positionMs, if (starved) samplePosition else furthest).coerceAtLeast(0)
        attempted = true
        return true
    }
}
