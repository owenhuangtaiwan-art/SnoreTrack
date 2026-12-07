package tw.owenstudio.snoretrack.ui

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tw.owenstudio.snoretrack.AppExit
import tw.owenstudio.snoretrack.BuildConfig
import tw.owenstudio.snoretrack.LocaleHelper
import tw.owenstudio.snoretrack.R
import tw.owenstudio.snoretrack.RecorderState
import tw.owenstudio.snoretrack.backup.BackupService
import tw.owenstudio.snoretrack.backup.SettingsIO
import tw.owenstudio.snoretrack.data.SessionStore
import tw.owenstudio.snoretrack.data.Settings
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(modifier: Modifier, snack: SnackbarHostState) {
    val ctx = LocalContext.current
    val res = LocalResources.current
    val settings = remember { Settings(ctx) }
    val scope = rememberCoroutineScope()
    var sens by remember { mutableIntStateOf(settings.sensitivity) }
    var delay by remember { mutableIntStateOf(settings.startDelayMin) }
    var maxClips by remember { mutableIntStateOf(settings.maxClips) }
    var autoStop by remember { mutableIntStateOf(settings.autoStopHours) }
    var lang by remember { mutableStateOf(LocaleHelper.current(ctx)) }
    var langDialog by remember { mutableStateOf(false) }
    var exitDialog by remember { mutableStateOf(false) }
    val recState by RecorderState.state.collectAsStateWithLifecycle()
    val recording = recState is RecorderState.Running
    val backupState by BackupService.state.collectAsStateWithLifecycle()
    val busy = backupState is BackupService.Running

    val storageBytes by produceState(-1L) {
        value = withContext(Dispatchers.IO) {
            SessionStore(ctx).run { (sessionsDir.walkTopDown() + clipsRoot.walkTopDown()).filter { it.isFile }.sumOf { it.length() } }
        }
    }

    fun msg(r: Int) { scope.launch { snack.showSnackbar(res.getString(r)) } }

    fun applyLanguage(tag: String) {
        lang = tag
        if (LocaleHelper.apply(ctx, tag)) (ctx as? Activity)?.recreate()
    }

    val stamp = remember { SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date()) }
    val exportSettings = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { SettingsIO.export(ctx, uri) }.isSuccess }
            msg(if (ok) R.string.export_done else R.string.export_failed)
        }
    }
    val importSettings = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { SettingsIO.import(ctx, uri) } }
            if (result.isFailure) { msg(R.string.import_failed); return@launch }
            val tag = result.getOrNull()
            sens = settings.sensitivity; delay = settings.startDelayMin
            maxClips = settings.maxClips; autoStop = settings.autoStopHours
            msg(R.string.import_done)
            if (tag != null && tag != LocaleHelper.current(ctx)) applyLanguage(tag)
        }
    }
    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null && !BackupService.start(ctx, restore = false, uri = uri)) msg(R.string.backup_failed)
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !BackupService.start(ctx, restore = true, uri = uri)) msg(R.string.restore_failed)
    }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.tab_settings), style = MaterialTheme.typography.headlineSmall)

        Section(stringResource(R.string.sec_recording)) {
            if (recording) Text(stringResource(R.string.settings_next_night), style = MaterialTheme.typography.bodySmall, color = LoudC)
            Label(stringResource(R.string.sensitivity), stringResource(R.string.sensitivity_desc))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(R.string.sens_low, R.string.sens_medium, R.string.sens_high).forEachIndexed { i, r ->
                    FilterChip(selected = sens == i, onClick = { sens = i; settings.sensitivity = i }, label = { Text(stringResource(r)) })
                }
            }
            Label(stringResource(R.string.start_delay), stringResource(R.string.start_delay_desc))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (m in listOf(0, 15, 30, 45, 60)) {
                    FilterChip(
                        selected = delay == m, onClick = { delay = m; settings.startDelayMin = m },
                        label = { Text(if (m == 0) stringResource(R.string.none) else stringResource(R.string.minutes_short, m)) },
                    )
                }
            }
            Label(stringResource(R.string.max_clips), stringResource(R.string.max_clips_desc))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (c in listOf(20, 40, 80)) {
                    FilterChip(selected = maxClips == c, onClick = { maxClips = c; settings.maxClips = c }, label = { Text(c.toString()) })
                }
            }
            Label(stringResource(R.string.auto_stop), stringResource(R.string.auto_stop_desc))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (h in listOf(0, 8, 10, 12)) {
                    FilterChip(
                        selected = autoStop == h, onClick = { autoStop = h; settings.autoStopHours = h },
                        label = { Text(if (h == 0) stringResource(R.string.off) else stringResource(R.string.hours_short, h)) },
                    )
                }
            }
        }

        Section(stringResource(R.string.sec_general)) {
            Row(
                Modifier.fillMaxWidth().clickable { langDialog = true }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.language), Modifier.weight(1f))
                Text(langName(lang), color = Accent)
            }
        }

        Section(stringResource(R.string.sec_data)) {
            if (storageBytes >= 0) Text(
                stringResource(R.string.storage_used, storageBytes / (1024f * 1024f)),
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedButton(onClick = { exportSettings.launch("snoretrack-settings-$stamp.json") }, Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.export_settings))
            }
            OutlinedButton(onClick = { importSettings.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }, Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.import_settings))
            }
            OutlinedButton(
                onClick = { backupLauncher.launch("snoretrack-backup-$stamp.zip") },
                enabled = !busy && !recording, modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.backup_data)) }
            OutlinedButton(
                onClick = { restoreLauncher.launch(arrayOf("application/zip", "application/octet-stream")) },
                enabled = !busy && !recording, modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.restore_data)) }
            val b = backupState
            if (b is BackupService.Running) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(if (b.restore) R.string.restoring else R.string.backing_up) +
                            if (b.percent >= 0) " ${b.percent}%" else "",
                        Modifier.weight(1f),
                    )
                    TextButton(onClick = { BackupService.cancel() }) { Text(stringResource(R.string.cancel)) }
                }
            }
            if (recording) Text(stringResource(R.string.backup_blocked_recording), style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.backup_scope), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        Section(stringResource(R.string.sec_about)) {
            Text(stringResource(R.string.about_score), style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.disclaimer), style = MaterialTheme.typography.bodySmall, color = LoudC)
            Text(stringResource(R.string.version, BuildConfig.VERSION_NAME), style = MaterialTheme.typography.bodySmall)
        }

        Button(
            onClick = { exitDialog = true },
            modifier = Modifier.fillMaxWidth().height(52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = EpicC, contentColor = Color.White),
        ) { Text(stringResource(R.string.exit_app)) }
        Spacer(Modifier.height(16.dp))
    }

    if (langDialog) {
        AlertDialog(
            onDismissRequest = { langDialog = false },
            title = { Text(stringResource(R.string.language)) },
            text = {
                Column {
                    for (tag in Settings.LANGS) {
                        Row(
                            Modifier.fillMaxWidth().clickable { langDialog = false; applyLanguage(tag) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = lang == tag, onClick = { langDialog = false; applyLanguage(tag) })
                            Text(langName(tag))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { langDialog = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    if (exitDialog) {
        AlertDialog(
            onDismissRequest = { exitDialog = false },
            title = { Text(stringResource(R.string.exit_app)) },
            text = { Text(stringResource(if (recording) R.string.exit_msg_recording else R.string.exit_msg)) },
            confirmButton = {
                TextButton(onClick = { exitDialog = false; AppExit.requestExit(ctx) }) { Text(stringResource(R.string.exit_confirm), color = EpicC) }
            },
            dismissButton = { TextButton(onClick = { exitDialog = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun langName(tag: String): String = when (tag) {
    "en" -> stringResource(R.string.lang_en)
    "zh-TW" -> stringResource(R.string.lang_zh_tw)
    "zh-CN" -> stringResource(R.string.lang_zh_cn)
    "ja" -> stringResource(R.string.lang_ja)
    "ko" -> stringResource(R.string.lang_ko)
    else -> stringResource(R.string.follow_system)
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Accent)
        content()
    }
}

@Composable
private fun Label(title: String, desc: String) {
    Column(Modifier.padding(top = 4.dp)) {
        Text(title, fontWeight = FontWeight.Bold)
        Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
