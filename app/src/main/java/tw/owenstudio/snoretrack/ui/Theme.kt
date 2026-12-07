package tw.owenstudio.snoretrack.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.delay
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.remember
import androidx.compose.runtime.State
import tw.owenstudio.snoretrack.R

val Bg = Color(0xFF0E1424)
val Card = Color(0xFF18213A)
val QuietBar = Color(0xFF34436B)
val LightC = Color(0xFFFFD54F)
val LoudC = Color(0xFFFF9800)
val EpicC = Color(0xFFF4511E)
val Accent = Color(0xFFFFB74D)

fun levelColor(level: Int) = when (level) {
    1 -> LightC
    2 -> LoudC
    3 -> EpicC
    else -> QuietBar
}

fun levelName(level: Int) = when (level) {
    1 -> R.string.level_light
    2 -> R.string.level_loud
    3 -> R.string.level_epic
    else -> R.string.level_quiet
}

fun scoreColor(score: Int) = when {
    score <= 10 -> Color(0xFF66BB6A)
    score <= 25 -> LightC
    score <= 50 -> LoudC
    else -> EpicC
}

fun scoreLabel(score: Int) = when {
    score <= 10 -> R.string.score_quiet
    score <= 25 -> R.string.score_mild
    score <= 50 -> R.string.score_moderate
    else -> R.string.score_heavy
}

/** Clock that ticks only while the screen is at least STARTED. */
@Composable
fun rememberTicker(periodMs: Long = 1000): State<Long> {
    val f: Flow<Long> = remember(periodMs) {
        flow { while (true) { emit(System.currentTimeMillis()); delay(periodMs) } }
    }
    return f.collectAsStateWithLifecycle(System.currentTimeMillis())
}

@Composable
fun SnoreTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent,
            onPrimary = Color(0xFF2B1A00),
            secondary = Color(0xFF90CAF9),
            background = Bg,
            surface = Bg,
            surfaceContainer = Card,
            surfaceContainerHigh = Card,
            surfaceContainerLow = Card,
        ),
        content = content,
    )
}
