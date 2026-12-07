package tw.owenstudio.snoretrack.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tw.owenstudio.snoretrack.R
import tw.owenstudio.snoretrack.data.Session
import tw.owenstudio.snoretrack.data.SessionStore
import java.text.DateFormat
import java.util.Date

@Composable
fun HistoryScreen(modifier: Modifier, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    val sessions by produceState<List<Session>?>(null) {
        value = withContext(Dispatchers.IO) {
            SessionStore(ctx).run {
                // never clean up while a night is being recorded
                if (tw.owenstudio.snoretrack.RecorderState.state.value is tw.owenstudio.snoretrack.RecorderState.Idle) {
                    repair(null)
                    val st = tw.owenstudio.snoretrack.data.Settings(ctx)
                    applyRetention(planRetention(st.audioRetentionDays, st.recordRetentionDays, System.currentTimeMillis(), null))
                }
                list()
            }
        }
    }
    Column(modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text(
            stringResource(R.string.tab_history),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(vertical = 16.dp),
        )
        val list = sessions
        when {
            list == null -> Unit
            list.isEmpty() -> Text(stringResource(R.string.history_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(list, key = { it.id }) { s -> SessionRow(s) { onOpen(s.id) } }
            }
        }
    }
}

@Composable
private fun SessionRow(s: Session, onClick: () -> Unit) {
    val df = DateFormat.getDateInstance(DateFormat.MEDIUM)
    val tf = DateFormat.getTimeInstance(DateFormat.SHORT)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Card).clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(56.dp).clip(CircleShape).background(scoreColor(s.score)), contentAlignment = Alignment.Center) {
            Text(s.score.toString(), color = Color(0xFF1A1A1A), fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.padding(start = 16.dp).weight(1f)) {
            Text(df.format(Date(s.startMs)), fontWeight = FontWeight.Bold)
            Text(
                tf.format(Date(s.startMs)) + " – " + tf.format(Date(s.endMs)) + "  ·  " + formatHm(LocalContext.current, s.recordMs),
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                stringResource(R.string.snoring_percent, s.snorePercent) +
                    if (!s.complete) "  ·  " + stringResource(R.string.incomplete) else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

fun formatHm(ctx: android.content.Context, ms: Long): String {
    val m = (ms / 60000).toInt()
    return ctx.getString(R.string.duration_hm, m / 60, m % 60)
}
