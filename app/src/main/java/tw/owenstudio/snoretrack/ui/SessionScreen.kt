package tw.owenstudio.snoretrack.ui

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tw.owenstudio.snoretrack.R
import tw.owenstudio.snoretrack.audio.ClipInfo
import tw.owenstudio.snoretrack.audio.SnoreDetector
import tw.owenstudio.snoretrack.data.Session
import tw.owenstudio.snoretrack.data.SessionStore
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import kotlin.math.abs

@Composable
fun SessionScreen(id: String, onBack: () -> Unit, onDeleted: () -> Unit) {
    val ctx = LocalContext.current
    val store = remember { SessionStore(ctx) }
    val loaded by produceState<Pair<Boolean, Session?>>(false to null, id) {
        value = true to withContext(Dispatchers.IO) {
            // hide entries whose audio file is gone (e.g. a night restored by Android backup)
            store.load(id)?.also { s ->
                val had = s.clips.isNotEmpty()
                s.clips.retainAll { store.clipFile(id, it.file).isFile }
                if (had && s.clips.isEmpty()) s.audioDeleted = true // in memory only
            }
        }
    }
    var playError by remember { mutableStateOf(false) }
    val player = remember(id) { ClipPlayer({ store.clipFile(id, it.file) }, { playError = true }) }
    DisposableEffect(player) { onDispose { player.stop() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.stop() }
    var confirmDelete by remember { mutableStateOf(false) }
    var byLoudness by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // Surface supplies the light content colour; this screen is shown outside the Scaffold
    Surface(Modifier.fillMaxSize(), color = Bg) {
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
            val s = loaded.second
            Text(
                if (s != null) DateFormat.getDateInstance(DateFormat.FULL).format(Date(s.startMs)) else "",
                style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f),
            )
            val recState by tw.owenstudio.snoretrack.RecorderState.state.collectAsStateWithLifecycle()
            val isActive = (recState as? tw.owenstudio.snoretrack.RecorderState.Running)?.startedWallMs?.toString() == id
            if (s != null && !isActive) IconButton(onClick = { confirmDelete = true }) {
                Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.delete))
            }
        }
        val s = loaded.second
        if (!loaded.first) return@Column
        if (s == null) {
            Text(stringResource(R.string.session_missing), Modifier.padding(16.dp)); return@Column
        }
        val clips = remember(s, byLoudness) {
            if (byLoudness) s.clips.sortedByDescending { it.peakDb } else s.clips.sortedBy { it.offsetMs }
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { ScoreCard(s) }
            item {
                TimelineCard(s, player.playing) { minute ->
                    fun centre(c: ClipInfo) = (c.offsetMs + c.durationMs / 2) / 60000.0
                    val near = s.clips.minByOrNull { abs(centre(it) - minute) }
                    if (near != null && abs(centre(near) - minute) <= 10) player.toggle(near)
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.samples_title, s.clips.size),
                        style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f),
                    )
                    if (s.clips.isNotEmpty()) {
                        TextButton(onClick = {
                            if (player.playing != null) player.stop()
                            else player.playAll(s.clips.sortedBy { it.offsetMs })
                        }) { Text(stringResource(if (player.playing != null) R.string.stop else R.string.play_all)) }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !byLoudness, onClick = { byLoudness = false }, label = { Text(stringResource(R.string.sort_time)) })
                    FilterChip(selected = byLoudness, onClick = { byLoudness = true }, label = { Text(stringResource(R.string.sort_loudest)) })
                }
                if (playError) Text(stringResource(R.string.err_play), color = EpicC)
                if (s.clips.isEmpty()) Text(
                    stringResource(if (s.audioDeleted) R.string.samples_removed else R.string.no_samples),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                )
            }
            items(clips, key = { it.file }) { c -> ClipRow(s, c, player) }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.delete_title)) },
            text = { Text(stringResource(R.string.delete_msg)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    player.stop()
                    scope.launch {
                        withContext(Dispatchers.IO) { store.delete(id) }
                        onDeleted()
                    }
                }) { Text(stringResource(R.string.delete), color = EpicC) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun ScoreCard(s: Session) {
    val ctx = LocalContext.current
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(96.dp).clip(CircleShape).background(scoreColor(s.score)), contentAlignment = Alignment.Center) {
                Text(s.score.toString(), fontSize = 40.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1A1A1A))
            }
            Column(Modifier.padding(start = 16.dp)) {
                Text(stringResource(R.string.snore_score), style = MaterialTheme.typography.labelLarge)
                Text(stringResource(scoreLabel(s.score)), style = MaterialTheme.typography.titleLarge, color = scoreColor(s.score))
                if (!s.complete) Text(stringResource(R.string.incomplete_long), style = MaterialTheme.typography.bodySmall, color = LoudC)
            }
        }
        Row {
            Stat(stringResource(R.string.time_recorded), formatHm(ctx, s.recordMs), Modifier.weight(1f))
            Stat(stringResource(R.string.time_snoring), formatHm(ctx, s.snoreMin * 60_000L) + " (" + s.snorePercent + "%)", Modifier.weight(1f))
        }
        Row {
            LevelStat(1, s.lightMin, Modifier.weight(1f))
            LevelStat(2, s.loudMin, Modifier.weight(1f))
            LevelStat(3, s.epicMin, Modifier.weight(1f))
        }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun LevelStat(level: Int, minutes: Int, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(levelColor(level)))
        Text(
            " " + stringResource(levelName(level)) + " " + stringResource(R.string.minutes_short, minutes),
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun TimelineCard(s: Session, playing: ClipInfo?, onTapMinute: (Double) -> Unit) {
    val density = LocalDensity.current
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val paint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = with(density) { 11.sp.toPx() }; color = labelColor.toArgb() }
    }
    val tapCb by rememberUpdatedState(onTapMinute)
    val tf = remember { DateFormat.getTimeInstance(DateFormat.SHORT) }
    val n = s.levels.size.coerceAtLeast(1)
    // hour ticks: (minute index, label), computed once per session
    val ticks = remember(s.id) {
        val cal = Calendar.getInstance().apply { timeInMillis = s.startMs; set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        val out = ArrayList<Pair<Float, String>>()
        while (true) {
            cal.add(Calendar.HOUR_OF_DAY, 1)
            val m = (cal.timeInMillis - s.startMs) / 60000f
            if (m >= n) break
            out.add(m to tf.format(cal.time))
        }
        out
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card).padding(12.dp),
    ) {
        Text(stringResource(R.string.timeline), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.timeline_hint), style = MaterialTheme.typography.bodySmall, color = labelColor)
        Spacer(Modifier.height(8.dp))
        Canvas(
            Modifier.fillMaxWidth().height(170.dp).pointerInput(s.id) {
                detectTapGestures { o -> tapCb(o.x / size.width.toDouble() * n) }
            }
        ) {
            val chartH = size.height - paint.textSize - 8f
            val bw = size.width / n
            for (i in 0 until n) {
                val nz = if (i < s.noise.size) s.noise[i].toInt() else 0
                val nh = (nz / 40f).coerceIn(0f, 1f) * chartH * 0.35f
                if (nh > 0f) drawRect(QuietBar, Offset(i * bw, chartH - nh), Size(bw.coerceAtLeast(1f), nh))
                val lv = if (i < s.levels.size) s.levels[i].toInt() else 0
                if (lv > 0) {
                    val h = chartH * (0.3f + 0.233f * lv)
                    drawRect(levelColor(lv), Offset(i * bw, chartH - h), Size(bw.coerceAtLeast(1f), h))
                }
            }
            playing?.let { c ->
                val x0 = c.offsetMs / 60000f * bw
                val w = (c.durationMs / 60000f * bw).coerceAtLeast(3f)
                drawRect(Color.White.copy(alpha = 0.35f), Offset(x0, 0f), Size(w, chartH))
            }
            // label every Nth hour so labels never overlap, whatever the locale's time format
            val widest = ticks.maxOfOrNull { paint.measureText(it.second) } ?: 0f
            val hourPx = 60f * bw
            val step = if (hourPx <= 0f) 1 else maxOf(1, kotlin.math.ceil((widest + 12f) / hourPx).toInt())
            drawIntoCanvas { cv ->
                ticks.forEachIndexed { idx, (m, label) ->
                    val x = m * bw
                    drawLine(labelColor.copy(alpha = 0.3f), Offset(x, 0f), Offset(x, chartH), 1f)
                    if (idx % step == 0) {
                        val tw = paint.measureText(label)
                        cv.nativeCanvas.drawText(label, (x - tw / 2).coerceIn(0f, maxOf(0f, size.width - tw)), size.height - 2f, paint)
                    }
                }
            }
        }
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (lv in 1..3) Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(levelColor(lv)))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(levelName(lv)), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun ClipRow(s: Session, c: ClipInfo, player: ClipPlayer) {
    val isPlaying = player.playing == c
    val lv = SnoreDetector.levelFor(c.peakDb)
    val tf = remember { DateFormat.getTimeInstance(DateFormat.MEDIUM) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Card).padding(horizontal = 8.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { player.toggle(c) }) {
                Icon(
                    painterResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
                    stringResource(if (isPlaying) R.string.stop else R.string.play),
                    tint = levelColor(lv),
                )
            }
            Column(Modifier.weight(1f)) {
                Text(tf.format(Date(s.startMs + c.offsetMs)), fontWeight = FontWeight.Bold)
                Text(
                    stringResource(levelName(lv)) + " · " + stringResource(R.string.seconds_short, (c.durationMs / 1000).toInt()),
                    style = MaterialTheme.typography.bodySmall, color = levelColor(lv),
                )
            }
        }
        if (isPlaying) {
            val tick by rememberTicker(250)
            val p = remember(tick) { player.progress() }
            LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp))
        }
    }
}
