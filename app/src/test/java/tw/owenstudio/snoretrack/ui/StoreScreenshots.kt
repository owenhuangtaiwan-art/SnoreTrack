package tw.owenstudio.snoretrack.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tw.owenstudio.snoretrack.R
import tw.owenstudio.snoretrack.RecorderState
import tw.owenstudio.snoretrack.audio.ClipInfo
import tw.owenstudio.snoretrack.data.Session
import tw.owenstudio.snoretrack.data.SessionStore
import java.io.File
import java.io.FileOutputStream
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * Renders the real app screens with sample data for the Play Store listing.
 * Skipped unless run with -Pscreenshots=true. Output: store/raw/<lang>/<n>_<name>.png (1080x1920).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class StoreScreenshots {

    private val langs = listOf(
        Triple("en", "", Locale.US),
        Triple("zh-TW", "zh-rTW", Locale.TRADITIONAL_CHINESE),
        Triple("zh-CN", "zh-rCN", Locale.SIMPLIFIED_CHINESE),
        Triple("ja", "ja", Locale.JAPAN),
        Triple("ko", "ko", Locale.KOREA),
    )

    @Test
    fun render() {
        assumeTrue(System.getProperty("screenshots") == "true")
        val out = File(System.getProperty("screenshotDir")!!)
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Taipei"))
        val ctx = RuntimeEnvironment.getApplication()
        val store = SessionStore(ctx)
        store.sessionsDir.deleteRecursively()
        val nights = sampleWeek()
        nights.forEach { store.save(it) }
        val hero = nights.first()

        for ((tag, qual, locale) in langs) {
            val dir = File(out, tag).apply { mkdirs() }
            val q = (if (qual.isEmpty()) "" else "$qual-") + "w360dp-h640dp-xxhdpi"
            RuntimeEnvironment.setQualifiers(q)
            Locale.setDefault(locale)

            RecorderState.state.value = RecorderState.Idle
            shot(File(dir, "1_results.png")) { SessionScreen(hero.id, onBack = {}, onDeleted = {}) }
            shot(File(dir, "3_history.png")) { WithNav(1) { HistoryScreen(it, onOpen = {}) } }
            shot(File(dir, "4_start.png")) { WithNav(0) { RecordScreen(it) } }
            shot(File(dir, "5_settings.png")) { WithNav(2) { SettingsScreen(it, remember { SnackbarHostState() }) } }

            val now = System.currentTimeMillis()
            RecorderState.state.value = RecorderState.Running(
                startedWallMs = now - (3 * 3600 + 25 * 60) * 1000L - 15 * 60_000L,
                detectFromWallMs = now - (3 * 3600 + 25 * 60) * 1000L - 17_000L,
                levelDb = -38f, excessDb = 19f, snores = 412,
            )
            shot(File(dir, "2_recording.png")) { WithNav(0) { RecordScreen(it) } }
            RecorderState.state.value = RecorderState.Idle
        }
    }

    /** Same bottom navigation as MainActivity's AppRoot. */
    @Composable
    private fun WithNav(tab: Int, content: @Composable (Modifier) -> Unit) {
        Scaffold(
            bottomBar = {
                NavigationBar {
                    listOf(
                        Triple(R.string.tab_record, R.drawable.ic_mic, 0),
                        Triple(R.string.tab_history, R.drawable.ic_history, 1),
                        Triple(R.string.tab_settings, R.drawable.ic_tune, 2),
                    ).forEach { (label, icon, idx) ->
                        NavigationBarItem(
                            selected = tab == idx, onClick = {},
                            icon = { Icon(painterResource(icon), null) },
                            label = { Text(stringResource(label)) },
                        )
                    }
                }
            },
        ) { pad -> content(Modifier.padding(pad)) }
    }

    private fun shot(file: File, content: @Composable () -> Unit) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val act = controller.get()
        act.setContent { SnoreTheme { Box(Modifier.fillMaxSize().background(Bg)) { content() } } }
        repeat(40) { // let IO loads finish and Compose settle
            Thread.sleep(25)
            shadowOf(Looper.getMainLooper()).idleFor(32, TimeUnit.MILLISECONDS)
        }
        val v = act.window.decorView
        val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bmp))
        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        controller.pause().stop().destroy()
    }

    // ---------------- sample data ----------------

    private fun sampleWeek(): List<Session> {
        val scores = listOf(0.6, 0.35, 0.15, 0.62, 0.28, 0.08, 0.45) // snoring density per night
        return scores.mapIndexed { i, density ->
            val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Taipei")).apply {
                set(2026, Calendar.DECEMBER, 6 - i, 23, 12 + i * 3, 0); set(Calendar.MILLISECOND, 0)
            }
            night(cal.timeInMillis, 400 + (i * 17) % 60, density, i + 7)
        }
    }

    private fun night(start: Long, minutes: Int, density: Double, seed: Int): Session {
        val r = Random(seed)
        val levels = ByteArray(minutes)
        val noise = ByteArray(minutes) { (1 + r.nextInt(3)).toByte() }
        val clips = ArrayList<ClipInfo>()
        var m = 25 + r.nextInt(20)
        var snores = 0
        if (seed == 7) { // hero night: fixed episodes (start min, length, typical level)
            for ((st, len, base) in listOf(Triple(28, 22, 1), Triple(62, 38, 2), Triple(118, 26, 3), Triple(160, 44, 2),
                Triple(228, 30, 3), Triple(282, 34, 2), Triple(338, 20, 1), Triple(372, 18, 2))) {
                var lv = base
                for (k in st until minOf(minutes, st + len)) {
                    if (r.nextDouble() < 0.18) lv = (base + r.nextInt(3) - 1).coerceIn(1, 3)
                    if (r.nextDouble() < 0.94) { levels[k] = lv.toByte(); noise[k] = (8 + lv * 5 + r.nextInt(5)).toByte(); snores += 12 }
                }
                var c = st
                while (c < st + len && clips.size < 40) {
                    clips.add(ClipInfo("c${clips.size + 1}.wav", c * 60_000L + r.nextInt(50) * 1000L, (14 + r.nextInt(7)) * 1000L, 10f + base * 6f + r.nextFloat() * 6f))
                    c += 4 + r.nextInt(4)
                }
            }
            m = minutes
        }
        while (m < minutes - 10) {
            if (r.nextDouble() < density) {
                val len = 8 + r.nextInt(30)
                val base = 1 + r.nextInt(3)
                var lv = base
                for (k in m until minOf(minutes, m + len)) {
                    if (r.nextDouble() < 0.2) lv = (base + r.nextInt(3) - 1).coerceIn(1, 3) // intensity persists for minutes
                    if (r.nextDouble() < 0.95) { levels[k] = lv.toByte(); noise[k] = (8 + lv * 5 + r.nextInt(5)).toByte(); snores += 12 }
                }
                var c = m
                while (c < m + len && clips.size < 40) {
                    val peak = 10f + base * 6f + r.nextFloat() * 6f
                    clips.add(ClipInfo("c${clips.size + 1}.wav", c * 60_000L + r.nextInt(50) * 1000L, (14 + r.nextInt(7)) * 1000L, peak))
                    c += 3 + r.nextInt(4)
                }
                m += len + 10 + r.nextInt(30)
            } else m += 20 + r.nextInt(25)
        }
        val recordMs = minutes * 60_000L
        return Session(start.toString(), start, start + recordMs, recordMs, 1, levels, noise, snores, clips, true)
    }
}
