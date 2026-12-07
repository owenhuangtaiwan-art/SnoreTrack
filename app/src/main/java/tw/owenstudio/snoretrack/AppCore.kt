package tw.owenstudio.snoretrack

import android.app.LocaleManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Handler
import android.os.LocaleList
import android.os.Looper
import android.os.Process
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import tw.owenstudio.snoretrack.audio.RecorderService
import tw.owenstudio.snoretrack.backup.BackupService
import tw.owenstudio.snoretrack.data.Settings
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/** Live recorder status. Written by the audio thread at most twice a second; read only by visible UI. */
object RecorderState {
    sealed interface State
    data object Idle : State
    data class Running(
        val startedWallMs: Long,
        val detectFromWallMs: Long,
        val levelDb: Float = -100f,
        val excessDb: Float = 0f,
        val snores: Int = 0,
    ) : State

    val state = MutableStateFlow<State>(Idle)

    /** Id of a session that just finished, consumed by the UI to open its results. */
    val finished = MutableStateFlow<String?>(null)

    /** String resource id of the last error, consumed by the UI. */
    val error = MutableStateFlow<Int?>(null)
}

/** Full shutdown: stop recording (saving it), cancel backup, close every Activity, end the process. */
object AppExit {
    val closeAll = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val exiting = AtomicBoolean(false)
    private val main = Handler(Looper.getMainLooper())

    fun requestExit(ctx: Context) {
        val app = ctx.applicationContext
        if (!exiting.compareAndSet(false, true)) return
        BackupService.cancel()
        if (RecorderState.state.value is RecorderState.Running) {
            RecorderService.stop(app, exitAfter = true)
            main.postDelayed({ performExit(app) }, 8000) // fallback if saving hangs
        } else {
            performExit(app)
        }
    }

    private val performed = AtomicBoolean(false)

    /** Called by RecorderService after it has saved, or directly when nothing is recording. */
    fun performExit(app: Context) {
        if (!performed.compareAndSet(false, true)) return
        Thread {
            BackupService.cancelAndJoin(3000) // lets the worker delete half-written files
            main.post {
                app.stopService(Intent(app, RecorderService::class.java))
                app.stopService(Intent(app, BackupService::class.java))
                app.getSystemService(NotificationManager::class.java)?.cancelAll()
                closeAll.tryEmit(Unit)
                main.postDelayed({ Process.killProcess(Process.myPid()) }, 400)
            }
        }.start()
    }
}

object LocaleHelper {
    /** API ≤ 32: wrap a context with the chosen language. API 33+ uses LocaleManager instead. */
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= 33) return base
        val tag = base.getSharedPreferences(Settings.FILE, Context.MODE_PRIVATE).getString("language", "") ?: ""
        if (tag.isEmpty()) return base
        val loc = Locale.forLanguageTag(tag)
        val cfg = Configuration(base.resources.configuration)
        cfg.setLocales(LocaleList(loc))
        return base.createConfigurationContext(cfg)
    }

    /** Applies a language tag ("" = system). Returns true if the caller must recreate its Activity. */
    fun apply(ctx: Context, tag: String): Boolean {
        Settings(ctx).language = tag
        return if (Build.VERSION.SDK_INT >= 33) {
            ctx.getSystemService(LocaleManager::class.java)?.applicationLocales =
                if (tag.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
            false
        } else true
    }

    /** Current choice as one of [Settings.LANGS]. */
    fun current(ctx: Context): String {
        if (Build.VERSION.SDK_INT >= 33) {
            val list = ctx.getSystemService(LocaleManager::class.java)?.applicationLocales
            if (list == null || list.isEmpty) return ""
            val l = list[0]
            return when {
                l.language == "zh" && (l.country == "TW" || l.country == "HK" || l.script == "Hant") -> "zh-TW"
                l.language == "zh" -> "zh-CN"
                l.language in listOf("en", "ja", "ko") -> l.language
                else -> ""
            }
        }
        return Settings(ctx).language
    }
}
