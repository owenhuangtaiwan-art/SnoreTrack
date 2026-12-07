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
    fun repair(activeId: String?) = synchronized(LOCK) {
        // re-read before each delete: a recording may start while this runs
        fun active(id: String) = id == activeId || id == runningId()
        clipsRoot.listFiles()?.forEach { d ->
            val id = d.name
            if (active(id)) return@forEach
            if (!isValidId(id) || !jsonFile(id).exists() || d.list()?.isEmpty() == true) d.deleteRecursively()
        }
        sessionsDir.listFiles { f -> f.name.endsWith(".tmp") && listOfNotNull(activeId, runningId()).none { f.name.startsWith("$it.") } }
            ?.forEach { it.delete() }
        for (s in list()) {
            if (active(s.id)) continue
            val listed = s.clips.map { it.file }.toHashSet()
            clipDir(s.id).listFiles()?.forEach { if (it.name !in listed) it.delete() }
            val before = s.clips.size
            // entries whose file is gone: crash leftovers, or nights restored from Android backup / a records backup
            s.clips.removeAll { !clipFile(s.id, it.file).isFile }
            if (s.clips.size != before) {
                if (s.clips.isEmpty()) s.audioDeleted = true
                runCatching { save(s) }
            }
        }
    }

    /** Nights affected by the retention settings (0 days = keep forever). */
    class RetentionPlan(val purgeAudio: List<Session>, val deleteNights: List<Session>) {
        val isEmpty get() = purgeAudio.isEmpty() && deleteNights.isEmpty()
    }

    fun planRetention(audioDays: Int, recordDays: Int, now: Long, activeId: String?): RetentionPlan {
        val day = 86_400_000L
        val all = list().filter { it.id != activeId }
        val delete = if (recordDays > 0) all.filter { it.startMs < now - recordDays * day } else emptyList()
        val deleteIds = delete.map { it.id }.toHashSet()
        val purge = if (audioDays > 0) all.filter {
            it.id !in deleteIds && it.startMs < now - audioDays * day &&
                (it.clips.isNotEmpty() || clipDir(it.id).list()?.isNotEmpty() == true)
        } else emptyList()
        return RetentionPlan(purge, delete)
    }

    fun applyRetention(plan: RetentionPlan) = synchronized(LOCK) {
        for (s in plan.deleteNights) if (s.id != runningId()) delete(s.id)
        for (s in plan.purgeAudio) {
            if (s.id == runningId() || !jsonFile(s.id).exists()) continue
            clipDir(s.id).deleteRecursively()
            if (s.clips.isNotEmpty()) { s.clips.clear(); s.audioDeleted = true }
            runCatching { save(s) }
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
        /** Serialises cleanup and restore so they never interleave. */
        val LOCK = Any()
        private fun runningId(): String? =
            (tw.owenstudio.snoretrack.RecorderState.state.value as? tw.owenstudio.snoretrack.RecorderState.Running)
                ?.startedWallMs?.toString()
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
