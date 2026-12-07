package tw.owenstudio.snoretrack.backup

import android.content.Context
import android.net.Uri
import org.json.JSONObject
import tw.owenstudio.snoretrack.BuildConfig
import tw.owenstudio.snoretrack.LocaleHelper
import tw.owenstudio.snoretrack.data.Settings

/** Manual export / import of settings through the Storage Access Framework (no storage permission). */
object SettingsIO {
    const val FORMAT = "snoretrack-settings"
    const val VERSION = 1
    private const val MAX_BYTES = 64 * 1024

    fun export(ctx: Context, uri: Uri) {
        val s = Settings(ctx)
        val json = s.toJson().put("language", LocaleHelper.current(ctx))
        val o = JSONObject()
            .put("format", FORMAT).put("version", VERSION)
            .put("appId", BuildConfig.APPLICATION_ID).put("appVersion", BuildConfig.VERSION_NAME)
            .put("settings", json)
        ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(o.toString(2).toByteArray()) }
            ?: throw IllegalStateException("open")
    }

    /** Validates and merges. Returns the language tag to apply, or null if the file has no valid language. */
    fun import(ctx: Context, uri: Uri): String? {
        val bytes = ctx.contentResolver.openInputStream(uri)?.use { inp ->
            val buf = ByteArray(MAX_BYTES + 1)
            var n = 0
            while (n < buf.size) {
                val r = inp.read(buf, n, buf.size - n); if (r < 0) break
                n += r
            }
            require(n <= MAX_BYTES) { "too large" }
            buf.copyOf(n)
        } ?: throw IllegalStateException("open")
        val o = JSONObject(String(bytes))
        require(o.optString("format") == FORMAT) { "format" }
        require(o.optInt("version", 0) in 1..VERSION) { "version" }
        require(o.optString("appId") == BuildConfig.APPLICATION_ID) { "appId" }
        val json = o.getJSONObject("settings")
        val lang = if (json.has("language")) {
            val raw = json.optString("language", "")
            Settings.LANGS.firstOrNull { it.equals(raw, ignoreCase = true) }
        } else null
        if (lang != null) json.put("language", lang) else json.remove("language")
        Settings(ctx).fromJson(json)
        return lang
    }
}
