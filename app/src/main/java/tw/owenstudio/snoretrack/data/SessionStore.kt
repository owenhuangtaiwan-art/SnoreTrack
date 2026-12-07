package tw.owenstudio.snoretrack.data

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.File

/**
 * Night recordings:
 *   files/sessions/<id>.json   metadata + per-minute data
 *   files/clips/<id>/c<n>.wav  snore clips (μ-law WAV)
 * JSON is written atomically (.tmp then rename).
 */
class SessionStore(context: Context) {
    private val base = context.applicationContext.filesDir
    val sessionsDir = File(base, "sessions")
    val clipsRoot = File(base, "clips")

    fun clipDir(id: String) = File(clipsRoot, id)
    fun clipFile(id: String, name: String) = File(clipDir(id), name)
    fun jsonFile(id: String) = File(sessionsDir, "$id.json")

    fun save(s: Session) {
        sessionsDir.mkdirs()
        writeAtomic(jsonFile(s.id), s.toJson().toString().toByteArray())
    }

    fun load(id: String): Session? {
        if (!isValidId(id)) return null
        val f = jsonFile(id)
        if (!f.isFile) return null
        return try {
            Session.fromJson(JSONObject(f.readText()))
        } catch (e: Exception) {
            Log.w(TAG, "bad session $id", e); null
        }
    }

    /** All sessions, newest first. */
    fun list(): List<Session> {
        val files = sessionsDir.listFiles { f -> f.name.endsWith(".json") } ?: return emptyList()
        return files.mapNotNull { load(it.name.removeSuffix(".json")) }.sortedByDescending { it.startMs }
    }

    /**
     * Cleans up after a crash or kill mid-night: removes clip folders without a session, clip files the
     * session does not list (e.g. a clip still open when the process died), and entries whose file is gone.
     * [activeId] (the night being recorded) is left alone.
     */
    fun repair(activeId: String?) {
        clipsRoot.listFiles()?.forEach { d ->
            val id = d.name
            if (id != activeId && (!isValidId(id) || !jsonFile(id).exists())) d.deleteRecursively()
        }
        sessionsDir.listFiles { f -> f.name.endsWith(".tmp") && !(activeId != null && f.name.startsWith("$activeId.")) }
            ?.forEach { it.delete() }
        for (s in list()) {
            if (s.complete || s.id == activeId) continue
            val listed = s.clips.map { it.file }.toHashSet()
            clipDir(s.id).listFiles()?.forEach { if (it.name !in listed) it.delete() }
            val before = s.clips.size
            s.clips.removeAll { !clipFile(s.id, it.file).isFile }
            if (s.clips.size != before) runCatching { save(s) }
        }
    }

    fun exists(id: String) = jsonFile(id).exists() || clipDir(id).exists()

    fun delete(id: String) {
        if (!isValidId(id)) return
        jsonFile(id).delete()
        clipDir(id).deleteRecursively()
    }

    companion object {
        private const val TAG = "SessionStore"
        private val ID_RE = Regex("^[0-9]{1,19}$")
        private val CLIP_RE = Regex("^c[0-9]{1,6}\\.wav$")
        fun isValidId(id: String) = ID_RE.matches(id)
        fun isValidClipName(n: String) = CLIP_RE.matches(n)

        fun writeAtomic(target: File, data: ByteArray) {
            val tmp = File(target.parentFile, target.name + ".tmp")
            tmp.outputStream().use { it.write(data); it.fd.sync() }
            // atomic replace; the old file is never deleted first
            java.nio.file.Files.move(
                tmp.toPath(), target.toPath(),
                java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
            )
        }
    }
}
