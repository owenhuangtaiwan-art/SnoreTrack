package tw.owenstudio.snoretrack.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tw.owenstudio.snoretrack.R
import tw.owenstudio.snoretrack.RecorderState
import tw.owenstudio.snoretrack.audio.RecorderService
import tw.owenstudio.snoretrack.data.Settings
import java.text.DateFormat
import java.util.Date

@Composable
fun RecordScreen(modifier: Modifier) {
    val ctx = LocalContext.current
    val state by RecorderState.state.collectAsStateWithLifecycle()
    var denied by remember { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        val mic = res[Manifest.permission.RECORD_AUDIO] == true ||
            ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        denied = !mic
        if (mic) RecorderService.start(ctx)
    }

    fun startClicked() {
        val need = buildList {
            if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
                add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33 &&
                ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (need.isEmpty()) RecorderService.start(ctx) else launcher.launch(need.toTypedArray())
    }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Spacer(Modifier.height(16.dp))
        when (val s = state) {
            is RecorderState.Running -> RunningView(s)
            RecorderState.Idle -> IdleView(denied, ::startClicked)
        }
    }
}

@Composable
private fun IdleView(denied: Boolean, onStart: () -> Unit) {
    val ctx = LocalContext.current
    val delay = remember { Settings(ctx).startDelayMin }
    val backup by tw.owenstudio.snoretrack.backup.BackupService.state.collectAsStateWithLifecycle()
    val busy = backup is tw.owenstudio.snoretrack.backup.BackupService.Running
    Text(stringResource(R.string.record_title), style = MaterialTheme.typography.headlineSmall)
    Spacer(Modifier.height(24.dp))
    Button(
        onClick = onStart,
        enabled = !busy,
        modifier = Modifier.size(200.dp),
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(containerColor = Accent),
    ) {
        Text(stringResource(R.string.start), fontSize = 28.sp, fontWeight = FontWeight.Bold)
    }
    if (busy) Text(stringResource(R.string.backup_running_wait), color = LoudC)
    if (delay > 0) Text(stringResource(R.string.delay_info, delay), color = MaterialTheme.colorScheme.secondary)
    if (denied) Text(stringResource(R.string.err_no_mic_permission), color = EpicC, textAlign = TextAlign.Center)
    Spacer(Modifier.height(16.dp))
    TipCard()
}

@Composable
private fun TipCard() {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(stringResource(R.string.tips_title), fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.tip_place), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.tip_charge), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.tip_screen), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.tip_battery_opt), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun RunningView(s: RecorderState.Running) {
    val ctx = LocalContext.current
    val now by rememberTicker()
    val waiting = now < s.detectFromWallMs
    Text(
        stringResource(if (waiting) R.string.waiting_title else R.string.recording_title),
        style = MaterialTheme.typography.headlineSmall,
    )
    if (waiting) {
        val t = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(s.detectFromWallMs))
        Text(stringResource(R.string.detect_starts_at, t), color = MaterialTheme.colorScheme.secondary)
        Text(formatDuration(s.detectFromWallMs - now), fontSize = 48.sp, fontWeight = FontWeight.Light)
    } else {
        Text(formatDuration(now - s.detectFromWallMs), fontSize = 56.sp, fontWeight = FontWeight.Light)
        Text(stringResource(R.string.snores_so_far, s.snores), color = Accent)
        LevelMeter(s.excessDb)
    }
    Spacer(Modifier.height(24.dp))
    Button(
        onClick = { RecorderService.stop(ctx) },
        modifier = Modifier.fillMaxWidth().height(56.dp),
        colors = ButtonDefaults.buttonColors(containerColor = EpicC, contentColor = Color.White),
    ) { Text(stringResource(R.string.stop_and_save), fontSize = 18.sp) }
    Text(
        stringResource(R.string.recording_hint),
        style = MaterialTheme.typography.bodySmall,
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun LevelMeter(excessDb: Float) {
    val frac = (excessDb / 35f).coerceIn(0f, 1f)
    val lvl = when {
        excessDb < 8f -> 0
        else -> tw.owenstudio.snoretrack.audio.SnoreDetector.levelFor(excessDb)
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp)).background(Card)) {
            Box(Modifier.fillMaxWidth(frac).height(14.dp).clip(RoundedCornerShape(7.dp)).background(levelColor(lvl)))
        }
        Text(stringResource(R.string.live_level), style = MaterialTheme.typography.labelSmall)
    }
}

fun formatDuration(ms: Long): String {
    val t = (ms.coerceAtLeast(0) / 1000)
    return "%d:%02d:%02d".format(t / 3600, (t / 60) % 60, t % 60)
}
