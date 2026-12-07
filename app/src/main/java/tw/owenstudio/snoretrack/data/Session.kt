package tw.owenstudio.snoretrack.data

import org.json.JSONArray
import org.json.JSONObject
import tw.owenstudio.snoretrack.audio.ClipInfo
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * One night. Per-minute data is stored compactly:
 *  levels: one digit per minute (0 quiet, 1 light, 2 loud, 3 epic)
 *  noise:  average dB above the noise floor per minute
 */
class Session(
    val id: String,
    val startMs: Long,
    var endMs: Long,
    var recordMs: Long,
    val sensitivity: Int,
    var levels: ByteArray,
    var noise: ByteArray,
    var snoreEvents: Int,
    val clips: MutableList<ClipInfo>,
    var complete: Boolean,
    /** Snore samples existed but were removed (retention period, or restored from a records-only backup). */
    var audioDeleted: Boolean = false,
) {
    val lightMin get() = levels.count { it.toInt() == 1 }
    val loudMin get() = levels.count { it.toInt() == 2 }
    val epicMin get() = levels.count { it.toInt() == 3 }
    val snoreMin get() = lightMin + loudMin + epicMin
    val totalMin get() = max(levels.size, (recordMs / 60000).toInt())

    /** Percentage of recorded minutes containing snoring. */
    val snorePercent: Int get() = if (totalMin == 0) 0 else (snoreMin * 100f / totalMin).roundToInt()

    /**
     * Snore Score 0–100: intensity-weighted snoring minutes per hour of recording
     * (light 1, loud 2, epic 3). 100 means epic snoring for the whole night.
     * Recordings shorter than 1 hour are scored as if they lasted 1 hour.
     */
    val score: Int
        get() {
            val w = lightMin + 2 * loudMin + 3 * epicMin
            val denom = max(totalMin, 60)
            return (w * 100f / (3f * denom)).roundToInt().coerceIn(0, 100)
        }

    fun toJson(): JSONObject {
        val sb = StringBuilder(levels.size)
        for (b in levels) sb.append(('0' + b.toInt().coerceIn(0, 3)))
        val nz = JSONArray()
        for (b in noise) nz.put(b.toInt())
        val cl = JSONArray()
        for (c in clips) cl.put(
            JSONObject().put("file", c.file).put("offsetMs", c.offsetMs)
                .put("durationMs", c.durationMs).put("peakDb", c.peakDb.toDouble())
        )
        return JSONObject()
            .put("format", FORMAT).put("version", VERSION)
            .put("id", id).put("startMs", startMs).put("endMs", endMs).put("recordMs", recordMs)
            .put("sensitivity", sensitivity).put("levels", sb.toString()).put("noise", nz)
            .put("snoreEvents", snoreEvents).put("clips", cl).put("complete", complete)
            .put("audioDeleted", audioDeleted)
    }

    companion object {
        const val FORMAT = "snoretrack-session"
        const val VERSION = 1

        fun fromJson(o: JSONObject): Session {
            require(o.optString("format") == FORMAT) { "format" }
            require(o.optInt("version", 0) in 1..VERSION) { "version" }
            val id = o.getString("id")
            require(SessionStore.isValidId(id)) { "id" }
            val lv = o.optString("levels", "")
            val levels = ByteArray(lv.length) { (lv[it] - '0').coerceIn(0, 3).toByte() }
            val nzA = o.optJSONArray("noise") ?: JSONArray()
            val noise = ByteArray(nzA.length()) { nzA.optInt(it).coerceIn(0, 127).toByte() }
            val clA = o.optJSONArray("clips") ?: JSONArray()
            val clips = ArrayList<ClipInfo>(clA.length())
            for (i in 0 until clA.length()) {
                val c = clA.getJSONObject(i)
                val f = c.getString("file")
                if (!SessionStore.isValidClipName(f)) continue
                clips.add(ClipInfo(f, c.optLong("offsetMs"), c.optLong("durationMs"), c.optDouble("peakDb", 0.0).toFloat()))
            }
            return Session(
                id, o.getLong("startMs"), o.optLong("endMs"), o.optLong("recordMs"),
                o.optInt("sensitivity", 1), levels, noise, o.optInt("snoreEvents"), clips,
                o.optBoolean("complete", false),
                o.optBoolean("audioDeleted", false),
            )
        }
    }
}
