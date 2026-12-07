package tw.owenstudio.snoretrack.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

class SnoreDetectorTest {
    private val sr = 16000
    private val rnd = Random(42)

    private class Collector : SnoreDetector.Listener {
        val events = ArrayList<Triple<Long, Long, Float>>()
        override fun onSnore(onsetSample: Long, endSample: Long, peakExcessDb: Float) {
            events.add(Triple(onsetSample, endSample, peakExcessDb))
        }
    }

    /** Quiet room noise (~ -62 dBFS) with optional sound added by [add] (seconds -> sample). */
    private fun signal(seconds: Int, add: (Double) -> Double): ShortArray {
        val n = seconds * sr
        val out = ShortArray(n)
        for (i in 0 until n) {
            val t = i.toDouble() / sr
            val noise = (rnd.nextDouble() * 2 - 1) * 40.0
            val v = noise + add(t)
            out[i] = v.coerceIn(-32768.0, 32767.0).toInt().toShort()
        }
        return out
    }

    /** Snore: 1 s of 90 Hz buzz with harmonics, amplitude envelope, every [period] s. */
    private fun snore(t: Double, period: Double, amp: Double, start: Double = 5.0): Double {
        if (t < start) return 0.0
        val ph = (t - start) % period
        if (ph > 1.0) return 0.0
        val env = sin(PI * ph)
        val f = 90.0
        return amp * env * (sin(2 * PI * f * t) + 0.5 * sin(4 * PI * f * t) + 0.25 * sin(6 * PI * f * t))
    }

    private fun run(sig: ShortArray, sens: Int = SnoreDetector.SENS_MEDIUM): Pair<SnoreDetector, Collector> {
        val c = Collector()
        val d = SnoreDetector(sr, sens, c)
        val chunk = 8000
        var i = 0
        val buf = ShortArray(chunk)
        while (i < sig.size) {
            val n = minOf(chunk, sig.size - i)
            System.arraycopy(sig, i, buf, 0, n)
            d.process(buf, n)
            i += n
        }
        d.finish()
        return d to c
    }

    @Test
    fun detectsRhythmicSnoring() {
        val sig = signal(120) { t -> snore(t, 4.0, 3000.0) }
        val (d, c) = run(sig)
        // snores at 5,9,13,... up to 117 -> 29 snores; allow a few misses at the edges
        assertTrue("got ${c.events.size}", c.events.size in 25..30)
        assertEquals(c.events.size, d.snoreCount)
        val lv = d.levels()
        assertEquals(2, lv.size)
        assertTrue(lv[0] >= 1 && lv[1] >= 1)
        // onsets must be chronological
        for (k in 1 until c.events.size) assertTrue(c.events[k].first > c.events[k - 1].first)
    }

    @Test
    fun loudSnoringIsEpic() {
        val sig = signal(60) { t -> snore(t, 3.5, 20000.0) }
        val (d, _) = run(sig)
        assertEquals(3, d.levels().maxOrNull()!!.toInt())
    }

    @Test
    fun ignoresLongContinuousSound() {
        // 8 s talking-like broadband sound every 12 s: too long to be a snore
        val sig = signal(90) { t ->
            if ((t % 12.0) < 8.0 && t > 3) (rnd.nextDouble() * 2 - 1) * 3000.0 + 2000 * sin(2 * PI * 150 * t) else 0.0
        }
        val (_, c) = run(sig)
        assertEquals(0, c.events.size)
    }

    @Test
    fun ignoresIsolatedHighFrequencyClicks() {
        // short 3 kHz beeps every 4 s: rhythmic but not low-frequency
        val sig = signal(60) { t -> if ((t % 4.0) < 0.5 && t > 3) 6000 * sin(2 * PI * 3000 * t) else 0.0 }
        val (_, c) = run(sig)
        assertEquals(0, c.events.size)
    }

    @Test
    fun ignoresIrregularSingleSounds() {
        val times = listOf(5.0, 27.0, 51.0, 80.0)
        val sig = signal(100) { t ->
            val s = times.firstOrNull { t >= it && t < it + 1.0 }
            if (s != null) 3000 * sin(PI * (t - s)) * sin(2 * PI * 100 * t) else 0.0
        }
        val (_, c) = run(sig)
        assertEquals(0, c.events.size)
    }

    /** Voiced speech bursts 0.4–2 s with irregular 0.4–3 s gaps, 150–220 Hz, optional syllable modulation. */
    private fun speech(seconds: Int, syllables: Boolean, seed: Int): ShortArray {
        val r = Random(seed)
        val bursts = ArrayList<Triple<Double, Double, Double>>() // start, len, f0
        var t = 3.0
        while (t < seconds - 2) {
            val len = 0.4 + r.nextDouble() * 1.6
            bursts.add(Triple(t, len, 150 + r.nextDouble() * 70))
            t += len + 0.4 + r.nextDouble() * 2.6
        }
        return signal(seconds) { tt ->
            val b = bursts.firstOrNull { tt >= it.first && tt < it.first + it.second } ?: return@signal 0.0
            val ph = (tt - b.first) / b.second
            val env = sin(PI * ph) * if (syllables) (0.15 + 0.85 * kotlin.math.abs(sin(PI * 4.5 * (tt - b.first)))) else 1.0
            3000 * env * (sin(2 * PI * b.third * tt) + 0.5 * sin(4 * PI * b.third * tt))
        }
    }

    /**
     * The generator is deliberately rhythmic (bursts 0.4–2 s, gaps 0.4–3 s), so a few chance streaks look
     * like breathing. Before the rhythm/duration/roughness checks it produced ~99 false snores per 100 bursts.
     */
    @Test
    fun speechIsNotSnoring() {
        var total = 0
        for (seed in 1..5) {
            val (_, c1) = run(speech(300, syllables = true, seed = seed))
            val (_, c2) = run(speech(300, syllables = false, seed = seed + 100))
            println("speech seed $seed: syllables=${c1.events.size} smooth=${c2.events.size}")
            total += c1.events.size + c2.events.size
            assertTrue("seed $seed", c1.events.size <= 20 && c2.events.size <= 35)
        }
        assertTrue("total $total of ~1000 bursts", total <= 150)
    }

    @Test
    fun twoPartSnoresAreDetected() {
        // each breath: 0.6 s snore, 0.5 s gap, 0.5 s snore, every 4 s
        val sig = signal(120) { t ->
            if (t < 5) return@signal 0.0
            val ph = (t - 5) % 4.0
            val f = 90.0
            val tone = sin(2 * PI * f * t) + 0.5 * sin(4 * PI * f * t)
            when {
                ph < 0.6 -> 3000 * sin(PI * ph / 0.6) * tone
                ph >= 1.1 && ph < 1.6 -> 3000 * sin(PI * (ph - 1.1) / 0.5) * tone
                else -> 0.0
            }
        }
        val (_, c) = run(sig)
        assertTrue("got ${c.events.size}", c.events.size >= 22)
    }

    @Test
    fun twoPartSnoresWithLongFirstPart() {
        // reviewer scenario: first part 1.0–1.8 s, gap 0.4–0.5 s, second part 0.6 s, every 5 s
        for ((first, gap) in listOf(1.0 to 0.4, 1.2 to 0.4, 1.4 to 0.5, 1.8 to 0.5)) {
            val sig = signal(300) { t ->
                if (t < 5) return@signal 0.0
                val ph = (t - 5) % 5.0
                val tone = sin(2 * PI * 90 * t) + 0.5 * sin(4 * PI * 90 * t)
                val s2 = first + gap
                when {
                    ph < first -> 3000 * sin(PI * ph / first) * tone
                    ph >= s2 && ph < s2 + 0.6 -> 3000 * sin(PI * (ph - s2) / 0.6) * tone
                    else -> 0.0
                }
            }
            val (_, c) = run(sig)
            assertTrue("first=$first: ${c.events.size}", c.events.size >= 50) // 59 breaths
        }
    }

    @Test
    fun fastBreathingIsNotMergedForever() {
        // 2.0 s snores every 2.5 s (0.5 s silence): each must stay a separate breath
        val sig = signal(160) { t -> if (t < 5) 0.0 else {
            val ph = (t - 5) % 2.5
            if (ph < 2.0) 3000 * sin(PI * ph / 2.0) * (sin(2 * PI * 90 * t) + 0.5 * sin(4 * PI * 90 * t)) else 0.0
        } }
        val (_, c) = run(sig)
        assertTrue("got ${c.events.size}", c.events.size >= 25)
    }

    @Test
    fun slowBreathingWithMissedBreaths() {
        // 7 s breathing, every 5th breath silent
        val sig = signal(300) { t ->
            if (t < 5) return@signal 0.0
            val n = ((t - 5) / 7.0).toInt()
            if (n % 5 == 4) 0.0 else snore(t, 7.0, 3000.0)
        }
        val (_, c) = run(sig)
        assertTrue("got ${c.events.size}", c.events.size >= 28) // 33 audible snores
    }

    @Test
    fun recoversFromLeadingSilenceAndFan() {
        // 0.3 s digital zeros, then fan hum (~-45 dBFS low frequency), snoring from 30 s
        val zeros = (0.3 * sr).toInt()
        val sig = signal(120) { t ->
            val hum = 250 * sin(2 * PI * 60 * t) + 150 * sin(2 * PI * 120 * t)
            hum + snore(t, 4.0, 4000.0, start = 30.0)
        }
        for (i in 0 until zeros) sig[i] = 0
        val (_, c) = run(sig)
        assertTrue("events ${c.events.size}", c.events.isNotEmpty())
        assertTrue("first at ${c.events.first().first / sr}", c.events.first().first < 50L * sr)
    }

    @Test
    fun recoversAfterFanSwitchesOn() {
        val sig = signal(180) { t ->
            val hum = if (t > 60) 2000 * sin(2 * PI * 60 * t) + 1000 * sin(2 * PI * 120 * t) else 0.0
            hum + snore(t, 4.0, 12000.0, start = 70.0)
        }
        val (_, c) = run(sig)
        assertTrue("events ${c.events.size}", c.events.isNotEmpty())
        assertTrue("first at ${c.events.first().first / sr}", c.events.first().first < 110L * sr)
    }

    @Test
    fun clipRecorderWritesValidWav() {
        val dir = Files.createTempDirectory("clips").toFile()
        val clip = ClipRecorder(dir, sr, maxClips = 3)
        val c = object : SnoreDetector.Listener {
            override fun onSnore(onsetSample: Long, endSample: Long, peakExcessDb: Float) =
                clip.onSnore(onsetSample, endSample, peakExcessDb)
        }
        val d = SnoreDetector(sr, SnoreDetector.SENS_MEDIUM, c)
        val sig = signal(600) { t -> snore(t, 4.0, 3000.0) }
        val buf = ShortArray(8000)
        var i = 0
        while (i < sig.size) {
            val n = minOf(8000, sig.size - i)
            System.arraycopy(sig, i, buf, 0, n)
            clip.write(buf, n)
            d.process(buf, n)
            i += n
        }
        d.finish(); clip.closeClip()
        assertTrue(clip.clips.size in 1..3)
        val files = dir.listFiles()!!.filter { it.name.endsWith(".wav") }
        assertEquals(clip.clips.size, files.size)
        for (ci in clip.clips) {
            val f = File(dir, ci.file)
            val b = f.readBytes()
            assertEquals("RIFF", String(b, 0, 4))
            val dataLen = (b[54].toInt() and 0xFF) or ((b[55].toInt() and 0xFF) shl 8) or
                ((b[56].toInt() and 0xFF) shl 16) or ((b[57].toInt() and 0xFF) shl 24)
            assertEquals(b.size - 58, dataLen)
            assertTrue(ci.durationMs in 3000..20000)
        }
        dir.deleteRecursively()
    }

    @Test
    fun muLawRoundTrip() {
        for (v in listOf(0, 100, -100, 1000, -5000, 32767, -32768)) {
            val back = ClipRecorder.muLawToLinear(ClipRecorder.linearToMuLaw(v))
            val tol = maxOf(8, kotlin.math.abs(v) / 16)
            assertTrue("$v -> $back", kotlin.math.abs(back - v.coerceIn(-32635, 32635)) <= tol)
        }
    }
}
