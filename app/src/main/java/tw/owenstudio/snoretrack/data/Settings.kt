package tw.owenstudio.snoretrack.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject
import tw.owenstudio.snoretrack.audio.SnoreDetector

/** All user settings live in shared_prefs/settings.xml (included in Auto Backup). */
class Settings(context: Context) {
    private val filesDir = (context.applicationContext ?: context).filesDir
    private val p: SharedPreferences =
        (context.applicationContext ?: context).getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** "" = follow system, otherwise a BCP-47 tag (en, zh-TW, zh-CN, ja, ko). */
    var language: String
        get() = p.getString(K_LANG, "") ?: ""
        set(v) = p.edit().putString(K_LANG, v).apply()

    var sensitivity: Int
        get() = p.getInt(K_SENS, SnoreDetector.SENS_MEDIUM).coerceIn(0, 2)
        set(v) = p.edit().putInt(K_SENS, v.coerceIn(0, 2)).apply()

    /** Minutes to wait before detection starts (time to fall asleep). */
    var startDelayMin: Int
        get() = p.getInt(K_DELAY, 0).coerceIn(0, 120)
        set(v) = p.edit().putInt(K_DELAY, v.coerceIn(0, 120)).apply()

    var maxClips: Int
        get() = p.getInt(K_CLIPS, 40).coerceIn(5, 200)
        set(v) = p.edit().putInt(K_CLIPS, v.coerceIn(5, 200)).apply()

    /** Safety stop in hours (0 = never). */
    var autoStopHours: Int
        get() = p.getInt(K_AUTOSTOP, 12).coerceIn(0, 24)
        set(v) = p.edit().putInt(K_AUTOSTOP, v.coerceIn(0, 24)).apply()

    /** Days to keep snore samples (0 = forever). */
    var audioRetentionDays: Int
        get() = p.getInt(K_AUDIO_KEEP, 30).coerceIn(0, 3650)
        set(v) = p.edit().putInt(K_AUDIO_KEEP, v.coerceIn(0, 3650)).apply()

    /** Days to keep nights (results and samples; 0 = forever). */
    var recordRetentionDays: Int
        get() = p.getInt(K_RECORD_KEEP, 0).coerceIn(0, 3650)
        set(v) = p.edit().putInt(K_RECORD_KEEP, v.coerceIn(0, 3650)).apply()

    /**
     * Called once at app start. 1.0.0 had no sample retention: an upgrading user with saved nights keeps
     * samples forever (nothing is deleted without asking); a fresh install starts with 30 days.
     */
    fun ensureRetentionDefaults() {
        if (p.contains(K_AUDIO_KEEP)) return
        val hasNights = java.io.File(filesDir, "sessions").list()?.any { it.endsWith(".json") } == true
        audioRetentionDays = if (hasNights) 0 else 30
    }

    fun toJson(): JSONObject = JSONObject()
        .put(K_LANG, language)
        .put(K_SENS, sensitivity)
        .put(K_DELAY, startDelayMin)
        .put(K_CLIPS, maxClips)
        .put(K_AUTOSTOP, autoStopHours)
        .put(K_AUDIO_KEEP, audioRetentionDays)
        .put(K_RECORD_KEEP, recordRetentionDays)

    /** Merge: only keys present in [o] overwrite current values. */
    fun fromJson(o: JSONObject) {
        if (o.has(K_LANG)) {
            val l = o.optString(K_LANG, "")
            language = if (l in LANGS) l else ""
        }
        if (o.has(K_SENS)) sensitivity = o.optInt(K_SENS, sensitivity)
        if (o.has(K_DELAY)) startDelayMin = o.optInt(K_DELAY, startDelayMin)
        if (o.has(K_CLIPS)) maxClips = o.optInt(K_CLIPS, maxClips)
        if (o.has(K_AUTOSTOP)) autoStopHours = o.optInt(K_AUTOSTOP, autoStopHours)
        if (o.has(K_AUDIO_KEEP)) o.optInt(K_AUDIO_KEEP, -1).takeIf { it in AUDIO_KEEP_CHOICES }?.let { audioRetentionDays = it }
        if (o.has(K_RECORD_KEEP)) o.optInt(K_RECORD_KEEP, -1).takeIf { it in RECORD_KEEP_CHOICES }?.let { recordRetentionDays = it }
    }

    companion object {
        const val FILE = "settings"
        private const val K_LANG = "language"
        private const val K_SENS = "sensitivity"
        private const val K_DELAY = "startDelayMin"
        private const val K_CLIPS = "maxClips"
        private const val K_AUTOSTOP = "autoStopHours"
        private const val K_AUDIO_KEEP = "audioRetentionDays"
        private const val K_RECORD_KEEP = "recordRetentionDays"
        val LANGS = listOf("", "en", "zh-TW", "zh-CN", "ja", "ko")
        val AUDIO_KEEP_CHOICES = listOf(7, 30, 90, 0)
        val RECORD_KEEP_CHOICES = listOf(30, 90, 365, 0)
    }
}
