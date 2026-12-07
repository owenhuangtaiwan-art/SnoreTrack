package tw.owenstudio.snoretrack.ui

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import tw.owenstudio.snoretrack.audio.ClipInfo
import java.io.File

/**
 * Plays snore clips one at a time; at most one MediaPlayer exists, released as soon as playback
 * stops or the screen leaves the foreground.
 */
class ClipPlayer(private val fileFor: (ClipInfo) -> File, private val onError: () -> Unit) {
    var playing by mutableStateOf<ClipInfo?>(null)
        private set
    private var mp: MediaPlayer? = null
    private var queue: List<ClipInfo> = emptyList()

    fun toggle(c: ClipInfo) {
        if (playing == c) stop() else { queue = emptyList(); start(c) }
    }

    fun playAll(list: List<ClipInfo>) {
        if (list.isEmpty()) return
        queue = list.drop(1)
        start(list.first())
    }

    private fun start(c: ClipInfo) {
        release()
        val f = fileFor(c)
        if (!f.isFile) { onError(); next(); return }
        var p: MediaPlayer? = null
        try {
            p = MediaPlayer()
            p.setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
            )
            p.setDataSource(f.path)
            p.setOnCompletionListener { next() }
            p.setOnErrorListener { _, _, _ -> onError(); stop(); true }
            p.prepare() // small local file
            p.start()
            mp = p
            playing = c
        } catch (e: Exception) {
            Log.w("ClipPlayer", "play failed", e)
            p?.release()
            mp = null
            onError()
            next() // continue play-all with the next clip
        }
    }

    private fun next() {
        val q = queue
        if (q.isEmpty()) { stop(); return }
        queue = q.drop(1)
        start(q.first())
    }

    /** 0..1 progress of the current clip. */
    fun progress(): Float {
        val p = mp ?: return 0f
        return try {
            val d = p.duration
            if (d > 0) p.currentPosition.toFloat() / d else 0f
        } catch (_: IllegalStateException) { 0f }
    }

    fun stop() {
        queue = emptyList()
        release()
        playing = null
    }

    private fun release() {
        mp?.let { runCatching { it.stop() }; it.release() }
        mp = null
    }
}
