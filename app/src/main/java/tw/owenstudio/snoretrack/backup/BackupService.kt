package tw.owenstudio.snoretrack.backup

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.DocumentsContract
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import tw.owenstudio.snoretrack.BuildConfig
import tw.owenstudio.snoretrack.LocaleHelper
import tw.owenstudio.snoretrack.R
import tw.owenstudio.snoretrack.RecorderState
import tw.owenstudio.snoretrack.data.Session
import tw.owenstudio.snoretrack.data.SessionStore
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Backup / restore of all recordings as one ZIP. Exists only while working. */
class BackupService : Service() {

    sealed interface State
    data object Idle : State
    data class Running(val restore: Boolean, val percent: Int) : State
    data class Done(val restore: Boolean, val ok: Boolean, val count: Int, val cancelled: Boolean) : State

    private val main = Handler(Looper.getMainLooper())
    private var lastNotify = 0L

    override fun attachBaseContext(base: Context) = super.attachBaseContext(LocaleHelper.wrap(base))
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == ACTION_CANCEL) {
            cancel(); if (worker == null) stopSelf()
            return START_NOT_STICKY
        }
        val uri = intent?.data
        val restore = action == ACTION_RESTORE
        // startForegroundService() requires startForeground() before any stopSelf()
        createChannel()
        try {
            val n = notification(restore, -1)
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            else startForeground(NOTIF_ID, n)
        } catch (e: Exception) {
            Log.w(TAG, "startForeground failed", e)
            if (worker == null) {
                state.value = Done(restore, ok = false, count = 0, cancelled = false)
                stopSelf()
            }
            return START_NOT_STICKY
        }
        if (worker != null) return START_NOT_STICKY // already working; keep its notification
        if (uri == null || (action != ACTION_BACKUP && action != ACTION_RESTORE) ||
            RecorderState.state.value is RecorderState.Running
        ) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        cancelled = false
        state.value = Running(restore, -1)
        worker = Thread({
            var count = 0
            var ok = false
            try {
                count = if (restore) doRestore(uri) else doBackup(uri)
                ok = true
            } catch (e: Throwable) {
                Log.w(TAG, "backup/restore failed", e)
            }
            val wasCancelled = cancelled && !ok
            main.post {
                getSystemService(NotificationManager::class.java).cancel(NOTIF_ID)
                worker = null
                state.value = Done(restore, ok && !wasCancelled, count, wasCancelled)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }, "backup").also { it.start() }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) { // Android 15 dataSync time limit
        cancel() // the worker still cleans up its partial output
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    // ---------------- backup ----------------

    private fun doBackup(uri: Uri): Int {
        val store = SessionStore(this)
        val sessions = store.list().filter { it.complete || it.recordMs > 0 }
        var total = 0L
        for (s in sessions) {
            total += store.jsonFile(s.id).length()
            for (c in s.clips) total += store.clipFile(s.id, c.file).length()
        }
        var done = 0L
        val buf = ByteArray(BUF)
        val out: OutputStream = contentResolver.openOutputStream(uri, "wt") ?: throw IllegalStateException("open")
        var success = false
        try {
            ZipOutputStream(BufferedOutputStream(out, BUF)).use { zip ->
                zip.setLevel(Deflater.BEST_SPEED)
                val ids = JSONArray(); sessions.forEach { ids.put(it.id) }
                val manifest = JSONObject()
                    .put("format", FORMAT).put("version", VERSION)
                    .put("appId", BuildConfig.APPLICATION_ID).put("appVersion", BuildConfig.VERSION_NAME)
                    .put("created", System.currentTimeMillis()).put("sessions", ids)
                zip.putNextEntry(ZipEntry("manifest.json"))
                zip.write(manifest.toString().toByteArray()); zip.closeEntry()
                for (s in sessions) {
                    checkCancel()
                    done += copyIntoZip(zip, store.jsonFile(s.id), "sessions/${s.id}.json", buf)
                    for (c in s.clips) {
                        checkCancel()
                        val f = store.clipFile(s.id, c.file)
                        if (f.isFile) done += copyIntoZip(zip, f, "clips/${s.id}/${c.file}", buf)
                        progress(false, done, total)
                    }
                    progress(false, done, total)
                }
            }
            success = true
            return sessions.size
        } finally {
            if (!success) runCatching { DocumentsContract.deleteDocument(contentResolver, uri) } // remove half-written file
        }
    }

    private fun copyIntoZip(zip: ZipOutputStream, f: File, name: String, buf: ByteArray): Long {
        zip.putNextEntry(ZipEntry(name))
        var n = 0L
        f.inputStream().use { inp ->
            while (true) {
                val r = inp.read(buf); if (r < 0) break
                zip.write(buf, 0, r); n += r
                checkCancel()
            }
        }
        zip.closeEntry()
        return n
    }

    // ---------------- restore ----------------

    private fun doRestore(uri: Uri): Int {
        val store = SessionStore(this)
        val idMap = HashMap<String, String>()
        val reserved = HashSet<String>()
        val created = ArrayList<String>() // new ids, removed again on failure
        val written = HashSet<String>()     // ids whose session JSON was restored
        var count = 0
        var success = false
        var manifestOk = false
        val buf = ByteArray(BUF)
        fun mapId(old: String): String = idMap.getOrPut(old) {
            var n = old.toLong()
            while (store.exists(n.toString()) || n.toString() in reserved) n++
            n.toString().also { reserved.add(it); created.add(it) }
        }
        try {
            val inp: InputStream = contentResolver.openInputStream(uri) ?: throw IllegalStateException("open")
            ZipInputStream(inp.buffered(BUF)).use { zip ->
                var entries = 0
                while (true) {
                    val e = zip.nextEntry ?: break
                    checkCancel()
                    if (++entries > MAX_ENTRIES) throw IllegalStateException("too many entries")
                    val name = e.name
                    if (!manifestOk) {
                        require(name == "manifest.json") { "manifest first" }
                        val m = JSONObject(String(readLimited(zip, 1 shl 20, buf)))
                        require(m.optString("format") == FORMAT) { "format" }
                        require(m.optInt("version", 0) in 1..VERSION) { "version" }
                        require(m.optString("appId") == BuildConfig.APPLICATION_ID) { "appId" }
                        manifestOk = true
                        continue
                    }
                    val sm = SESSION_RE.matchEntire(name)
                    val cm = CLIP_RE.matchEntire(name)
                    when {
                        sm != null -> {
                            val o = JSONObject(String(readLimited(zip, 4 shl 20, buf)))
                            val newId = mapId(sm.groupValues[1])
                            o.put("id", newId)
                            val s = Session.fromJson(o) // validates
                            store.save(s)
                            written.add(newId)
                            count++
                        }
                        cm != null && SessionStore.isValidClipName(cm.groupValues[2]) -> {
                            val newId = mapId(cm.groupValues[1])
                            val dir = store.clipDir(newId); dir.mkdirs()
                            val f = File(dir, cm.groupValues[2])
                            FileOutputStream(f).use { out ->
                                var n = 0L
                                while (true) {
                                    val r = zip.read(buf); if (r < 0) break
                                    n += r
                                    if (n > MAX_CLIP_BYTES) throw IllegalStateException("clip too large")
                                    out.write(buf, 0, r)
                                    checkCancel()
                                }
                            }
                        }
                        else -> Unit // unknown entries are ignored
                    }
                    progressCount(count)
                }
            }
            require(manifestOk) { "no manifest" }
            for (id in created) if (id !in written) store.delete(id) // clips without a session
            success = true
            return count
        } finally {
            if (!success) for (id in created) store.delete(id)
        }
    }

    private fun readLimited(inp: InputStream, limit: Int, buf: ByteArray): ByteArray {
        val bos = java.io.ByteArrayOutputStream()
        while (true) {
            val r = inp.read(buf); if (r < 0) break
            bos.write(buf, 0, r)
            if (bos.size() > limit) throw IllegalStateException("entry too large")
        }
        return bos.toByteArray()
    }

    // ---------------- progress / notification ----------------

    private fun checkCancel() { if (cancelled) throw InterruptedException("cancelled") }

    private fun progress(restore: Boolean, done: Long, total: Long) {
        val pct = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else -1
        throttled(restore, pct)
    }

    private fun progressCount(count: Int) = throttled(true, -1, count)

    private fun throttled(restore: Boolean, pct: Int, count: Int = 0) {
        if (cancelled) return // the service may already be stopped (e.g. onTimeout)
        val now = SystemClock.elapsedRealtime()
        if (now - lastNotify < 1000) return
        lastNotify = now
        state.value = Running(restore, pct)
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notification(restore, pct, count))
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.channel_backup), NotificationManager.IMPORTANCE_LOW))
        }
    }

    private fun notification(restore: Boolean, pct: Int, count: Int = 0): Notification {
        val cancelPi = PendingIntent.getService(
            this, 3, Intent(this, BackupService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val b = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(getString(if (restore) R.string.restoring else R.string.backing_up))
            .setOngoing(true).setOnlyAlertOnce(true)
            .setProgress(100, pct.coerceAtLeast(0), pct < 0)
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_notif), getString(R.string.cancel), cancelPi).build())
        if (restore && count > 0) b.setContentText(getString(R.string.restored_count, count))
        return b.build()
    }

    companion object {
        private const val TAG = "BackupService"
        private const val CHANNEL = "backup"
        private const val NOTIF_ID = 2
        private const val BUF = 1 shl 20
        private const val MAX_ENTRIES = 100_000
        private const val MAX_CLIP_BYTES = 64L shl 20
        const val FORMAT = "snoretrack-backup"
        const val VERSION = 1
        private val SESSION_RE = Regex("^sessions/([0-9]{1,18})\\.json$")
        private val CLIP_RE = Regex("^clips/([0-9]{1,18})/([^/]+)$")
        const val ACTION_BACKUP = "tw.owenstudio.snoretrack.BACKUP"
        const val ACTION_RESTORE = "tw.owenstudio.snoretrack.RESTORE"
        const val ACTION_CANCEL = "tw.owenstudio.snoretrack.CANCEL_BACKUP"

        val state = MutableStateFlow<State>(Idle)
        @Volatile private var cancelled = false
        @Volatile private var worker: Thread? = null

        fun start(ctx: Context, restore: Boolean, uri: Uri): Boolean {
            if (RecorderState.state.value is RecorderState.Running || worker != null) return false
            val i = Intent(ctx, BackupService::class.java)
                .setAction(if (restore) ACTION_RESTORE else ACTION_BACKUP)
                .setData(uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            return try {
                ctx.startForegroundService(i); true
            } catch (e: Exception) { // e.g. ForegroundServiceStartNotAllowedException
                Log.w(TAG, "start failed", e); false
            }
        }

        fun cancel() { cancelled = true }

        fun cancelAndJoin(ms: Long) {
            cancel()
            runCatching { worker?.join(ms) }
        }
    }
}
