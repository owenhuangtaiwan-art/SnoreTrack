package tw.owenstudio.snoretrack.audio

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Low-cost snore detector. Pure Kotlin, no Android dependencies, no allocation per frame.
 *
 * Pipeline per 100 ms frame:
 *  1. DC blocker + one-pole low-pass (~1 kHz) -> total energy and low-band energy.
 *  2. Adaptive noise floor (learned from the quietest of the first 2 s, falls fast on quiet frames,
 *     rises slowly; rises faster during sustained noise) -> "excess" dB above floor.
 *  3. A frame is "loud" when excess > threshold and most energy is low-frequency.
 *  4. Loud frames are grouped into events (gaps up to 200 ms bridged). Events of 0.3–3.5 s with a
 *     smooth envelope are snore candidates; longer events (talk, music, fan start) reset the rhythm.
 *     A candidate < 1.5 s after the previous one is the second half of the same breath and is merged.
 *  5. Snoring is confirmed when 4 candidates follow a regular breathing rhythm: intervals 1.5–10 s and
 *     within ±25 % of their mean, durations within 0.7–1.4x of each other. Earlier candidates of the
 *     streak are then reported retroactively. During an episode each new candidate must match the
 *     episode's average interval (or twice it, one quiet breath) and duration; one odd sound is tolerated.
 *
 * Time is measured in samples fed to [process], never wall clock.
 */
class SnoreDetector(
    val sampleRate: Int = 16000,
    sensitivity: Int = SENS_MEDIUM,
    private val listener: Listener,
) {
    interface Listener {
        /** A confirmed snore. Called in chronological order of onset. */
        fun onSnore(onsetSample: Long, endSample: Long, peakExcessDb: Float)
    }

    val frameSize = sampleRate / 10
    private val thresholdDb = when (sensitivity) {
        SENS_LOW -> 12f
        SENS_HIGH -> 5f
        else -> 8f
    }

    // filter state
    private var dc = 0.0
    private var lp = 0.0
    private val lpA = 1.0 - Math.exp(-2.0 * Math.PI * 1000.0 / sampleRate)
    private var frameFill = 0
    private var sumSq = 0.0
    private var lowSq = 0.0

    // frame counters
    var frameIndex = 0L
        private set
    var noiseFloorDb = Float.NaN
        private set
    var lastFrameDb = -100f
        private set
    var lastExcessDb = 0f
        private set

    // event state
    private var inEvent = false
    private var eventStart = 0L
    private var eventLastLoud = 0L
    private var eventPeak = 0f
    private var eventPrevExcess = 0f
    private var eventDeltaSum = 0f
    private var eventLoudFrames = 0
    private var floorInit = 0

    // rhythm state
    private val pendOnset = LongArray(CONFIRM)
    private val pendEnd = LongArray(CONFIRM)
    private val pendPeak = FloatArray(CONFIRM)
    private val pendDur = LongArray(CONFIRM) // first-part duration, not changed by merging
    private var pendCount = 0
    private var inEpisode = false
    private var lastCandOnset = -1L
    private var lastCandEnd = -1L
    private var mergedOnce = false // at most one second part per breath
    private var lastInterval = 0L
    private var avgInterval = 0f
    private var avgDur = 0f
    private var misses = 0

    // per-minute stats
    private var minuteLevels = ByteArray(16 * 60)
    private var minuteNoise = ByteArray(16 * 60)
    private var minuteSnores = IntArray(16 * 60)
    var minutesUsed = 0
        private set
    private var minuteExcessSum = 0f
    private var minuteFrames = 0
    var snoreCount = 0
        private set

    fun process(buf: ShortArray, n: Int) {
        var i = 0
        while (i < n) {
            val x = buf[i].toDouble()
            dc += 0.001 * (x - dc)
            val v = x - dc
            lp += lpA * (v - lp)
            sumSq += v * v
            lowSq += lp * lp
            frameFill++
            if (frameFill == frameSize) {
                endFrame()
                frameFill = 0
                sumSq = 0.0
                lowSq = 0.0
            }
            i++
        }
    }

    private fun endFrame() {
        val meanSq = sumSq / frameSize
        val db = (10.0 * log10(meanSq / (32768.0 * 32768.0) + 1e-12)).toFloat()
        val ratio = if (sumSq > 0) (lowSq / sumSq).toFloat() else 0f
        lastFrameDb = db

        val f = frameIndex
        val valid = db > -95f // digital silence right after startRecording() must not seed the floor
        var loud = false
        if (valid && floorInit < INIT_FRAMES) {
            // first 2 s: floor = quietest frame seen, no detection
            noiseFloorDb = if (noiseFloorDb.isNaN()) db else min(noiseFloorDb, db)
            floorInit++
        } else if (valid) {
            val excess0 = db - noiseFloorDb
            loud = excess0 > thresholdDb && ratio > 0.40f
            val longNoise = inEvent && f - eventStart > MAX_EVENT
            // quiet frames pull the floor down fast and up slowly; sustained noise (fan switched on)
            // raises it within ~10 s so detection recovers quickly
            noiseFloorDb += when {
                db < noiseFloorDb -> (db - noiseFloorDb) * 0.05f
                longNoise -> (db - noiseFloorDb) * 0.01f
                !loud -> (db - noiseFloorDb) * 0.002f
                else -> (db - noiseFloorDb) * 0.0002f
            }
        }
        val excess = if (noiseFloorDb.isNaN()) 0f else db - noiseFloorDb
        lastExcessDb = excess

        if (loud) {
            if (!inEvent) {
                inEvent = true; eventStart = f; eventPeak = excess
                eventDeltaSum = 0f; eventLoudFrames = 0; eventPrevExcess = excess
            }
            eventDeltaSum += abs(excess - eventPrevExcess)
            eventPrevExcess = excess
            eventLoudFrames++
            eventLastLoud = f
            if (excess > eventPeak) eventPeak = excess
        } else if (inEvent && f - eventLastLoud >= 3) {
            inEvent = false
            finishEvent(eventStart, eventLastLoud, eventPeak, roughness())
        }

        if (inEpisode && f - lastCandOnset > episodeTimeout() && !inEvent) {
            inEpisode = false
            pendCount = 0
            lastCandOnset = -1; lastCandEnd = -1
        }

        // minute stats
        val m = (f / FRAMES_PER_MINUTE).toInt()
        ensureMinute(m)
        minuteExcessSum += max(0f, excess)
        minuteFrames++
        if ((f + 1) % FRAMES_PER_MINUTE == 0L) {
            minuteNoise[m] = min(127, (minuteExcessSum / minuteFrames).roundToInt()).toByte()
            minuteExcessSum = 0f; minuteFrames = 0
        }
        frameIndex++
    }

    /** Mean frame-to-frame change (dB) inside an event: speech syllables jump, a snore swells smoothly. */
    private fun roughness(): Float = if (eventLoudFrames > 1) eventDeltaSum / (eventLoudFrames - 1) else 0f

    /** Silence that ends an episode: 10 s, or long enough to allow one missed breath at slow breathing. */
    private fun episodeTimeout(): Long = max(MAX_INTERVAL, (2.7f * avgInterval).toLong())

    private fun fits(interval: Long, ref: Float, lo: Float, hi: Float) = interval >= ref * lo && interval <= ref * hi

    private fun finishEvent(startF: Long, lastF: Long, peak: Float, rough: Float) {
        val dur = lastF - startF + 1
        if (dur > MAX_EVENT) { // long noise (talk, music, fan start) breaks the rhythm
            pendCount = 0; inEpisode = false; lastCandOnset = -1; lastCandEnd = -1; lastInterval = 0
            return
        }
        if (dur < MIN_EVENT) return
        if (rough > MAX_ROUGHNESS) return // speech-like: ignored, but does not break a snoring episode

        val interval = if (lastCandOnset >= 0) startF - lastCandOnset else -1L

        // second part of the same breath (in + out snore): merge into the previous candidate.
        // Same breath = starts within 0.6 s of the previous one ending, or too soon to be a new breath.
        val gap = if (lastCandEnd >= 0) startF - lastCandEnd else Long.MAX_VALUE
        val tooSoon = interval in 0 until MIN_INTERVAL || (inEpisode && interval >= 0 && interval < avgInterval * 0.5f)
        if ((gap <= SAME_BREATH_GAP && !mergedOnce) || tooSoon) {
            lastCandEnd = lastF
            mergedOnce = true
            if (pendCount > 0) {
                pendEnd[pendCount - 1] = lastF
                if (peak > pendPeak[pendCount - 1]) pendPeak[pendCount - 1] = peak
            }
            return
        }

        if (inEpisode) {
            val inRange = interval in MIN_INTERVAL..episodeTimeout()
            val durOk = fits(dur, avgDur, DUR_LO, DUR_HI)
            val oneBreath = inRange && durOk && fits(interval, avgInterval, INT_LO, INT_HI)
            val missedOne = inRange && durOk && fits(interval, avgInterval, 2 * INT_LO, 2 * INT_HI) // a quiet breath between
            if (oneBreath || missedOne) {
                emit(startF, lastF, peak)
                if (oneBreath) avgInterval = avgInterval * 0.8f + interval * 0.2f
                avgDur = avgDur * 0.8f + dur * 0.2f
                misses = 0
                lastCandOnset = startF; lastCandEnd = lastF; mergedOnce = false
                return
            }
            if (++misses <= 1) return // tolerate one odd sound; keep the episode
            inEpisode = false
            pendCount = 0
            lastCandOnset = -1; lastCandEnd = -1
        }

        val inRange = interval in MIN_INTERVAL..MAX_INTERVAL
        if (pendCount > 0 && inRange) {
            var sumDur = 0L
            for (k in 0 until pendCount) sumDur += pendDur[k]
            val meanDur = sumDur.toFloat() / pendCount
            val meanInt = if (pendCount >= 2) (pendOnset[pendCount - 1] - pendOnset[0]).toFloat() / (pendCount - 1) else 0f
            val badInterval = pendCount >= 2 && !fits(interval, meanInt, INT_LO, INT_HI)
            if (badInterval || !fits(dur, meanDur, DUR_LO, DUR_HI)) {
                // restart the streak from the previous candidate if it matches this one, else from this one
                val p = pendCount - 1
                if (fits(dur, pendDur[p].toFloat(), DUR_LO, DUR_HI)) {
                    pendOnset[0] = pendOnset[p]; pendEnd[0] = pendEnd[p]
                    pendPeak[0] = pendPeak[p]; pendDur[0] = pendDur[p]
                    pendCount = 1
                } else {
                    pendCount = 0
                }
            }
            lastInterval = if (pendCount > 0) interval else 0
        } else {
            pendCount = 0
            lastInterval = 0
        }
        pendOnset[pendCount] = startF; pendEnd[pendCount] = lastF; pendPeak[pendCount] = peak; pendDur[pendCount] = dur
        pendCount++
        lastCandOnset = startF; lastCandEnd = lastF; mergedOnce = false

        if (pendCount >= CONFIRM) {
            inEpisode = true
            misses = 0
            avgInterval = (pendOnset[pendCount - 1] - pendOnset[0]).toFloat() / (pendCount - 1)
            var sd = 0L
            for (k in 0 until pendCount) sd += pendDur[k]
            avgDur = sd.toFloat() / pendCount
            for (k in 0 until pendCount) emit(pendOnset[k], pendEnd[k], pendPeak[k])
            pendCount = 0
        }
    }

    private fun emit(startF: Long, lastF: Long, peak: Float) {
        snoreCount++
        val m = (startF / FRAMES_PER_MINUTE).toInt()
        ensureMinute(m)
        val lvl = levelFor(peak)
        if (lvl > minuteLevels[m]) minuteLevels[m] = lvl.toByte()
        minuteSnores[m]++
        listener.onSnore(startF * frameSize, (lastF + 1) * frameSize, peak)
    }

    private fun ensureMinute(m: Int) {
        if (m >= minuteLevels.size) {
            val n = max(m + 1, minuteLevels.size * 2)
            minuteLevels = minuteLevels.copyOf(n)
            minuteNoise = minuteNoise.copyOf(n)
            minuteSnores = minuteSnores.copyOf(n)
        }
        if (m + 1 > minutesUsed) minutesUsed = m + 1
    }

    /** Copies of per-minute data, sized to the minutes recorded so far. */
    fun levels(): ByteArray = minuteLevels.copyOf(minutesUsed)
    fun noise(): ByteArray = minuteNoise.copyOf(minutesUsed)
    fun snoresPerMinute(): IntArray = minuteSnores.copyOf(minutesUsed)

    /** Flush an event still open at the end of a recording. */
    fun finish() {
        if (inEvent) {
            inEvent = false
            finishEvent(eventStart, eventLastLoud, eventPeak, roughness())
        }
        if (minuteFrames > 0 && minutesUsed > 0) {
            minuteNoise[minutesUsed - 1] = min(127, (minuteExcessSum / minuteFrames).roundToInt()).toByte()
        }
    }

    companion object {
        const val SENS_LOW = 0
        const val SENS_MEDIUM = 1
        const val SENS_HIGH = 2
        const val FRAMES_PER_MINUTE = 600L
        const val MIN_EVENT = 3L      // 0.3 s
        const val MAX_EVENT = 35L     // 3.5 s
        const val MIN_INTERVAL = 15L  // 1.5 s
        const val MAX_INTERVAL = 100L // 10 s
        // breath-to-breath consistency: sleep breathing is regular, speech is not
        const val INT_LO = 0.75f
        const val INT_HI = 1.33f
        const val DUR_LO = 0.7f
        const val DUR_HI = 1.4f
        const val SAME_BREATH_GAP = 6L // 0.6 s
        const val CONFIRM = 4         // candidates in rhythm before snoring is confirmed
        const val INIT_FRAMES = 20    // 2 s to learn the room's noise floor
        const val MAX_ROUGHNESS = 7f  // dB per frame

        /** 1 = light, 2 = loud, 3 = epic; thresholds in dB above the room's noise floor. */
        fun levelFor(peakExcessDb: Float): Int = when {
            peakExcessDb < 16f -> 1
            peakExcessDb < 26f -> 2
            else -> 3
        }
    }
}
