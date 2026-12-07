package tw.owenstudio.snoretrack.ui

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import tw.owenstudio.snoretrack.AppExit
import tw.owenstudio.snoretrack.LocaleHelper
import tw.owenstudio.snoretrack.R
import tw.owenstudio.snoretrack.RecorderState

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(LocaleHelper.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        lifecycleScope.launch { AppExit.closeAll.collect { finishAndRemoveTask() } }
        setContent { SnoreTheme { AppRoot() } }
    }
}

@Composable
private fun AppRoot() {
    val res = LocalResources.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var openSession by rememberSaveable { mutableStateOf<String?>(null) }
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val finished by RecorderState.finished.collectAsStateWithLifecycle()
    val error by RecorderState.error.collectAsStateWithLifecycle()

    LaunchedEffect(finished) {
        finished?.let { openSession = it; RecorderState.finished.value = null }
    }
    val backupState by tw.owenstudio.snoretrack.backup.BackupService.state.collectAsStateWithLifecycle()
    LaunchedEffect(backupState) {
        val s = backupState
        if (s is tw.owenstudio.snoretrack.backup.BackupService.Done) {
            tw.owenstudio.snoretrack.backup.BackupService.state.value = tw.owenstudio.snoretrack.backup.BackupService.Idle
            val text = when {
                s.cancelled -> res.getString(R.string.cancelled)
                !s.ok -> res.getString(if (s.restore) R.string.restore_failed else R.string.backup_failed)
                s.restore -> res.getString(R.string.restore_done, s.count)
                else -> res.getString(R.string.backup_done, s.count)
            }
            scope.launch { snack.showSnackbar(text) }
        }
    }
    LaunchedEffect(error) {
        error?.let {
            RecorderState.error.value = null
            scope.launch { snack.showSnackbar(res.getString(it)) }
        }
    }

    Box(Modifier.fillMaxSize()) {
        val current = openSession
        if (current != null) {
            BackHandler { openSession = null }
            SessionScreen(current, onBack = { openSession = null }, onDeleted = { openSession = null; tab = 1 })
        } else {
            Scaffold(
                bottomBar = {
                    NavigationBar {
                        val items = listOf(
                            Triple(R.string.tab_record, R.drawable.ic_mic, 0),
                            Triple(R.string.tab_history, R.drawable.ic_history, 1),
                            Triple(R.string.tab_settings, R.drawable.ic_tune, 2),
                        )
                        for ((label, icon, idx) in items) {
                            NavigationBarItem(
                                selected = tab == idx,
                                onClick = { tab = idx },
                                icon = { Icon(painterResource(icon), contentDescription = null) },
                                label = { Text(stringResource(label)) },
                            )
                        }
                    }
                },
            ) { pad ->
                val m = Modifier.padding(pad)
                when (tab) {
                    0 -> RecordScreen(m)
                    1 -> HistoryScreen(m, onOpen = { openSession = it })
                    else -> SettingsScreen(m, snack)
                }
            }
        }
        // one host above every screen, so messages also show while a night's results are open
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(bottom = 80.dp))
    }
}
