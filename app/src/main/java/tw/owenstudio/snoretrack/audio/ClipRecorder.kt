package tw.owenstudio.snoretrack.audio

import java.io.File
import java.io.RandomAccessFile

/** Metadata of a saved snore clip. offsetMs is relative to the start of the recording. */
data class ClipInfo(val file: String, val offsetMs: Long, val durationMs: Long, val peakDb: Float)

/**
 * Keeps the last [RING_SECONDS] of audio as 8-bit μ-law (half the memory of PCM16) and writes
 * snore clips as μ-law WAV files. Only one clip file is open at a time; nothing is allocated per chunk.
 *
 * Clip policy: a clip starts 1 s before the first snore it covers (snoring is confirmed only after
 * 4 breaths, so that start may lie up to ~35 s back in the ring; such a first clip can exceed
 * [MAX_CLIP_S]), and ends [TAIL_S] after the last snore or once [MAX_CLIP_S] of live audio is reached. After a clip, the next one may start only after [COOLDOWN_S] so the night is sampled
 * evenly. When more than [maxClips] exist, the quietest clip is deleted.
 */
class ClipRecorder(
    private val dir: File,
    private val sampleRate: Int,
    private val maxClips: Int,
) {
    private val ring = ByteArray(sampleRate * RING_SECONDS)
    private val outBuf = ByteArray(sampleRate) // 1 s write buffer, reused
    var totalSamples = 0L
        private set

    private var raf: RandomAccessFile? = null
    private var clipName = ""
    private var clipStartSample = 0L
    private var clipWritten = 0L
    private var clipPeak = 0f
    private var lastSnoreEnd = -1L
    private var lastClipEnd = Long.MIN_VALUE / 2
    private var seq = 0

    val clips = ArrayList<ClipInfo>()

    /** Called on the audio thread after a clip is finished or pruned, so the session JSON can be checkpointed. */
    var onClipsChanged: (() -> Unit)? = null

    /** Feed PCM16 audio. Must be called before the detector sees the same samples. */
    fun write(pcm: ShortArray, n: Int) {
        var o = 0
        for (i in 0 until n) {
            val b = linearToMuLaw(pcm[i].toInt())
            ring[((totalSamples + i) % ring.size).toInt()] = b
            if (raf != null) {
                outBuf[o++] = b
                if (o == outBuf.size) { flushOut(o); o = 0 }
            }
        }
        if (o > 0) flushOut(o)
        totalSamples += n
        if (raf != null) {
            val tooLong = clipWritten >= MAX_CLIP_S * sampleRate
            val quiet = totalSamples - lastSnoreEnd > TAIL_S * sampleRate
            if (tooLong || quiet) closeClip()
        }
    }

    private fun flushOut(len: Int) {
        val f = raf ?: return
        try {
            f.write(outBuf, 0, len)
            clipWritten += len
        } catch (e: java.io.IOException) { // e.g. storage full: drop this clip, keep detecting
            raf = null
            runCatching { f.close() }
            File(dir, clipName).delete()
            lastClipEnd = totalSamples
        }
    }

    fun onSnore(onsetSample: Long, endSample: Long, peakDb: Float) {
        if (endSample > lastSnoreEnd) lastSnoreEnd = endSample
        if (raf != null) {
            if (peakDb > clipPeak) clipPeak = peakDb
            return
        }
        if (totalSamples - lastClipEnd < COOLDOWN_S.toLong() * sampleRate) return
        val oldest = totalSamples - ring.size + 1
        var start = onsetSample - sampleRate // 1 s pre-roll
        if (start < oldest) start = oldest
        if (start < 0) start = 0
        if (start < lastClipEnd) start = lastClipEnd
        if (start >= totalSamples) start = totalSamples
        try {
            dir.mkdirs()
            seq++
            clipName = "c" + seq + ".wav"
            val f = RandomAccessFile(File(dir, clipName), "rw")
            f.setLength(0)
            writeHeader(f, 0)
            raf = f
            clipStartSample = start
            clipWritten = 0
            clipPeak = peakDb
            // copy pre-roll from the ring
            var s = start
            while (s < totalSamples) {
                val len = minOf(outBuf.size.toLong(), totalSamples - s).toInt()
                for (k in 0 until len) outBuf[k] = ring[((s + k) % ring.size).toInt()]
                flushOut(len)
                s += len
            }
        } catch (e: Exception) {
            raf?.let { runCatching { it.close() } }
            raf = null
        }
    }

    fun closeClip() {
        val f = raf ?: return
        raf = null
        try {
            if (clipWritten % 2 == 1L) { f.seek(HEADER_SIZE + clipWritten); f.write(0) } // RIFF pad byte
            writeHeader(f, clipWritten)
        } catch (_: Exception) {
        } finally {
            runCatching { f.close() }
        }
        lastClipEnd = clipStartSample + clipWritten
        val info = ClipInfo(
            clipName,
            clipStartSample * 1000 / sampleRate,
            clipWritten * 1000 / sampleRate,
            clipPeak,
        )
        if (clipWritten < sampleRate / 2) { // too short to be useful
            File(dir, clipName).delete()
            return
        }
        clips.add(info)
        if (clips.size > maxClips) {
            val quietest = clips.minByOrNull { it.peakDb }!!
            File(dir, quietest.file).delete()
            clips.remove(quietest)
        }
        onClipsChanged?.invoke()
    }

    private fun writeHeader(f: RandomAccessFile, dataLen: Long) {
        val h = ByteArray(HEADER_SIZE)
        fun s(o: Int, t: String) { for (i in t.indices) h[o + i] = t[i].code.toByte() }
        fun i32(o: Int, v: Long) { for (i in 0..3) h[o + i] = (v shr (8 * i)).toByte() }
        fun i16(o: Int, v: Int) { h[o] = v.toByte(); h[o + 1] = (v shr 8).toByte() }
        s(0, "RIFF"); i32(4, HEADER_SIZE - 8 + dataLen + (dataLen and 1L)); s(8, "WAVE")
        s(12, "fmt "); i32(16, 18)
        i16(20, 7) // WAVE_FORMAT_MULAW
        i16(22, 1)
        i32(24, sampleRate.toLong()); i32(28, sampleRate.toLong())
        i16(32, 1); i16(34, 8); i16(36, 0)
        s(38, "fact"); i32(42, 4); i32(46, dataLen)
        s(50, "data"); i32(54, dataLen)
        f.seek(0)
        f.write(h)
        f.seek(HEADER_SIZE + dataLen)
    }

    companion object {
        const val RING_SECONDS = 40 // covers 4 confirming breaths plus pre-roll
        const val MAX_CLIP_S = 20
        const val TAIL_S = 6 // longer than one breath, so a clip does not cut the next snore
        const val COOLDOWN_S = 45
        const val HEADER_SIZE = 58

        private const val BIAS = 0x84
        private const val CLIP = 32635

        fun linearToMuLaw(sample: Int): Byte {
            var s = sample
            val sign = if (s < 0) { s = -s; 0x80 } else 0
            if (s > CLIP) s = CLIP
            s += BIAS
            var exp = 7
            var mask = 0x4000
            while (exp > 0 && (s and mask) == 0) { exp--; mask = mask shr 1 }
            val mant = (s shr (exp + 3)) and 0x0F
            return (sign or (exp shl 4) or mant).inv().toByte()
        }

        fun muLawToLinear(b: Byte): Int {
            val u = b.toInt().inv() and 0xFF
            val sign = u and 0x80
            val exp = (u shr 4) and 0x07
            val mant = u and 0x0F
            val s = (((mant shl 3) + BIAS) shl exp) - BIAS
            return if (sign != 0) -s else s
        }
    }
}
