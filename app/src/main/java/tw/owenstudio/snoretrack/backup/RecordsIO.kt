package tw.owenstudio.snoretrack.backup

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import tw.owenstudio.snoretrack.BuildConfig
import tw.owenstudio.snoretrack.data.Session
import tw.owenstudio.snoretrack.data.SessionStore

/**
 * Backup / restore of night records only (score, timeline, statistics), without snore audio.
 * Records are a few KB per night, so this runs directly from the screen without a service.
 */
object RecordsIO {
    const val FORMAT = "snoretrack-records"
    const val VERSION = 1
    private const val MAX_BYTES = 8 * 1024 * 1024 // a night is a few KB

    /** Writes every saved night (except [activeId]) to [uri]. Returns the number of nights. */
    fun export(ctx: Context, uri: Uri, activeId: String?): Int {
        val store = SessionStore(ctx)
        val arr = JSONArray()
        var n = 0
        for (s in store.list()) {
            if (s.id == activeId) continue
            val o = s.toJson()
            o.put("clips", JSONArray()) // audio is not part of the backup
            o.put("audioDeleted", s.audioDeleted || s.clips.isNotEmpty())
            arr.put(o); n++
        }
        val root = JSONObject()
            .put("format", FORMAT).put("version", VERSION)
            .put("appId", BuildConfig.APPLICATION_ID).put("appVersion", BuildConfig.VERSION_NAME)
            .put("created", System.currentTimeMillis())
            .put("sessions", arr)
        ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(root.toString().toByteArray()) }
            ?: throw IllegalStateException("open")
        return n
    }

    class Result(val added: Int, val skipped: Int)

    /**
     * Validates the whole file first, then adds the nights. A night already present (same id and start
     * time, e.g. restoring the same backup twice) is skipped; a different night with the same id is added
     * under a new id, so existing records are never overwritten. Rolled back if writing fails.
     */
    fun import(ctx: Context, uri: Uri): Result {
        val bytes = ctx.contentResolver.openInputStream(uri)?.use { inp ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            while (true) {
                val r = inp.read(buf); if (r < 0) break
                out.write(buf, 0, r)
                require(out.size() <= MAX_BYTES) { "too large" }
            }
            out.toByteArray()
        } ?: throw IllegalStateException("open")
        val root = JSONObject(String(bytes))
        require(root.optString("format") == FORMAT) { "format" }
        require(root.optInt("version", 0) in 1..VERSION) { "version" }
        require(root.optString("appId") == BuildConfig.APPLICATION_ID) { "appId" }
        val arr = root.getJSONArray("sessions")
        // parse everything before writing anything
        val parsed = ArrayList<JSONObject>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            o.put("clips", JSONArray())
            Session.fromJson(o) // validates
            require(o.getString("id").toLongOrNull()?.let { it in 0..(Long.MAX_VALUE - 1_000_000) } == true) { "id" }
            parsed.add(o)
        }
        val store = SessionStore(ctx)
        val created = ArrayList<String>()
        var skipped = 0
        synchronized(SessionStore.LOCK) {
            try {
                for (o in parsed) {
                    val orig = o.getString("id")
                    val existing = store.load(orig)
                    if (existing != null && existing.startMs == o.getLong("startMs")) { skipped++; continue }
                    var id = orig.toLong()
                    while (store.exists(id.toString()) || id.toString() in created) id++
                    o.put("id", id.toString())
                    store.save(Session.fromJson(o))
                    created.add(id.toString())
                }
            } catch (e: Exception) {
                created.forEach { store.delete(it) }
                throw e
            }
        }
        return Result(created.size, skipped)
    }
}
