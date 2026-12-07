package tw.owenstudio.snoretrack.audio

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import tw.owenstudio.snoretrack.AppExit
import tw.owenstudio.snoretrack.LocaleHelper
import tw.owenstudio.snoretrack.R
import tw.owenstudio.snoretrack.RecorderState
import tw.owenstudio.snoretrack.data.Session
import tw.owenstudio.snoretrack.data.SessionStore
import tw.owenstudio.snoretrack.data.Settings
import tw.owenstudio.snoretrack.ui.MainActivity
import java.text.DateFormat
import java.util.Date

/**
 * Exists only while a night is being recorded. No WakeLock: an active AudioRecord in a
 * microphone foreground service keeps delivering audio. The audio thread blocks on read()
 * for 0.5 s chunks, so it wakes only twice a second; analysis is a few multiply-adds per sample.
 */
class RecorderService : Service() {
    @Volatile private var stopRequested = false
    @Volatile private var exitAfter = false
    private var restartAfter = false
    private var worker: Thread? = null
    private val main = Handler(Looper.getMainLooper())

    override fun attachBaseContext(base: Context) = super.attachBaseContext(LocaleHelper.wrap(base))

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> if (worker == null) begin() else if (stopRequested && !exitAfter) restartAfter = true
            ACTION_STOP, ACTION_EXIT -> {
                if (intent.action == ACTION_EXIT) exitAfter = true
                restartAfter = false
                stopRequested = true
                if (worker == null) finish(null)
            }
            else -> if (worker == null) stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun begin() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            RecorderState.error.value = R.string.err_no_mic_permission
            // started with startForegroundService(): must call startForeground() before stopping
            createChannel()
            runCatching { startForeground(NOTIF_ID, buildNotification(0L)) }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(); return
        }
        val settings = Settings(this)
        val now = System.currentTimeMillis()
        val detectFrom = now + settings.startDelayMin * 60_000L
        createChannel()
        try {
            val n = buildNotification(detectFrom)
            if (Build.VERSION.SDK_INT >= 30) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            else startForeground(NOTIF_ID, n)
        } catch (e: Exception) {
            Log.w(TAG, "startForeground failed", e)
            RecorderState.error.value = R.string.err_start_failed
            stopSelf(); return
        }
        stopRequested = false
        RecorderState.state.value = RecorderState.Running(now, detectFrom)
        worker = Thread({ runLoop(settings, now, detectFrom) }, "snore-rec").also { it.start() }
    }

    @Suppress("MissingPermission")
    private fun openRecorder(sr: Int): AudioRecord? {
        val minBuf = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) return null
        val bufBytes = maxOf(minBuf, sr * 2 * 2) // 2 s of headroom so the thread can sleep between reads
        val am = getSystemService(AudioManager::class.java)
        val unprocessed = am?.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
        val sources = buildList {
            if (unprocessed) add(MediaRecorder.AudioSource.UNPROCESSED) // no AGC: loudness stays comparable
            add(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            add(MediaRecorder.AudioSource.MIC)
        }
        for (src in sources) {
            try {
                val r = AudioRecord(src, sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufBytes)
                if (r.state == AudioRecord.STATE_INITIALIZED) return r
                r.release()
            } catch (e: Exception) {
                Log.w(TAG, "source $src failed", e)
            }
        }
        return null
    }

    private fun runLoop(settings: Settings, startedWall: Long, detectFromWall: Long) {
        val sr = SAMPLE_RATE
        val store = SessionStore(this)
        val id = startedWall.toString()
        var sessionStart = 0L
        var processed = 0L
        var skipped = 0L
        val delaySamples = (detectFromWall - startedWall) / 1000 * sr
        val autoStopSamples = settings.autoStopHours * 3600L * sr
        val clip = ClipRecorder(store.clipDir(id), sr, settings.maxClips)
        val detector = SnoreDetector(sr, settings.sensitivity, object : SnoreDetector.Listener {
            override fun onSnore(onsetSample: Long, endSample: Long, peakExcessDb: Float) =
                clip.onSnore(onsetSample, endSample, peakExcessDb)
        })
        var rec: AudioRecord? = null
        var saved = false
        fun snapshot(complete: Boolean): Session {
            val recordMs = processed * 1000 / sr
            return Session(
                id, sessionStart, sessionStart + recordMs, recordMs, settings.sensitivity,
                detector.levels(), detector.noise(), detector.snoreCount, ArrayList(clip.clips), complete,
            )
        }
        clip.onClipsChanged = { if (sessionStart != 0L) runCatching { store.save(snapshot(false)) } }
        try {
            rec = openRecorder(sr)
            if (rec == null) {
                RecorderState.error.value = R.string.err_mic_unavailable
                return
            }
            rec.startRecording()
            if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                RecorderState.error.value = R.string.err_mic_unavailable
                return
            }
            val chunk = ShortArray(sr / 2)
            var errors = 0
            var lastUi = 0L
            var lastCheckpoint = 0L
            while (!stopRequested) {
                val n = rec.read(chunk, 0, chunk.size)
                if (n <= 0) {
                    if (++errors > 20) { RecorderState.error.value = R.string.err_mic_lost; break }
                    Thread.sleep(250)
                    continue
                }
                errors = 0
                if (skipped < delaySamples) {
                    skipped += n
                    continue
                }
                if (sessionStart == 0L) {
                    sessionStart = System.currentTimeMillis()
                    main.post { updateNotificationRecording(sessionStart) }
                }
                clip.write(chunk, n)
                detector.process(chunk, n)
                processed += n

                if (processed - lastUi >= sr / 2) {
                    lastUi = processed
                    val s = RecorderState.state.value
                    if (s is RecorderState.Running) {
                        RecorderState.state.value = s.copy(
                            levelDb = detector.lastFrameDb, excessDb = detector.lastExcessDb, snores = detector.snoreCount,
                        )
                    }
                }
                if (processed - lastCheckpoint >= CHECKPOINT_SAMPLES) {
                    lastCheckpoint = processed
                    runCatching { store.save(snapshot(false)) }
                }
                if (autoStopSamples > 0 && skipped + processed >= autoStopSamples) break // counted from Start
            }
        } catch (e: Throwable) {
            Log.e(TAG, "recording failed", e)
            RecorderState.error.value = R.string.err_mic_lost
        } finally {
            runCatching { rec?.stop() }
            runCatching { rec?.release() }
            detector.finish()
            clip.onClipsChanged = null
            clip.closeClip()
            if (sessionStart != 0L && processed >= MIN_SESSION_SAMPLES) {
                saved = runCatching { store.save(snapshot(true)) }.isSuccess
                if (!saved) RecorderState.error.value = R.string.err_save_failed
            } else {
                store.delete(id)
                // stopping during the start delay is a normal cancel, not an error
                if (sessionStart != 0L && RecorderState.error.value == null) RecorderState.error.value = R.string.err_too_short
            }
            val result = if (saved) id else null
            main.post { finish(result) }
        }
    }

    private fun finish(sessionId: String?) {
        worker = null
        RecorderState.state.value = RecorderState.Idle
        if (sessionId != null) RecorderState.finished.value = sessionId
        if (restartAfter && !exitAfter) { // Start was tapped while the previous night was being saved
            restartAfter = false
            begin()
            return
        }
        restartAfter = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        if (exitAfter) AppExit.performExit(applicationContext)
    }

    override fun onDestroy() {
        stopRequested = true // the worker saves what it has
        super.onDestroy()
    }

    // ---------- notification ----------

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.channel_recording), NotificationManager.IMPORTANCE_LOW)
                    .apply { setShowBadge(false) }
            )
        }
    }

    private fun pending(action: String, req: Int): PendingIntent =
        PendingIntent.getService(
            this, req, Intent(this, RecorderService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun baseBuilder(): Notification.Builder {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val icon = Icon.createWithResource(this, R.drawable.ic_notif)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(getString(R.string.notif_title))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .addAction(Notification.Action.Builder(icon, getString(R.string.action_stop_save), pending(ACTION_STOP, 1)).build())
            .addAction(Notification.Action.Builder(icon, getString(R.string.action_stop_exit), pending(ACTION_EXIT, 2)).build())
            .apply { if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) }
    }

    private fun buildNotification(detectFrom: Long): Notification {
        val b = baseBuilder()
        if (detectFrom > System.currentTimeMillis() + 1000) {
            val t = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(detectFrom))
            b.setContentText(getString(R.string.notif_waiting, t))
        } else {
            b.setContentText(getString(R.string.notif_recording)).setUsesChronometer(true).setWhen(System.currentTimeMillis())
        }
        return b.build()
    }

    /** Called once when detection starts; the chronometer then counts without further updates. */
    private fun updateNotificationRecording(start: Long) {
        if (worker == null) return
        val n = baseBuilder().setContentText(getString(R.string.notif_recording))
            .setUsesChronometer(true).setShowWhen(true).setWhen(start).build()
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, n)
    }

    companion object {
        private const val TAG = "RecorderService"
        const val SAMPLE_RATE = 16000
        private const val CHANNEL = "recording"
        private const val NOTIF_ID = 1
        private const val CHECKPOINT_SAMPLES = 3L * 60 * SAMPLE_RATE
        private const val MIN_SESSION_SAMPLES = 60L * SAMPLE_RATE
        const val ACTION_START = "tw.owenstudio.snoretrack.START"
        const val ACTION_STOP = "tw.owenstudio.snoretrack.STOP"
        const val ACTION_EXIT = "tw.owenstudio.snoretrack.EXIT"

        fun start(ctx: Context) {
            if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                RecorderState.error.value = R.string.err_no_mic_permission // never start an FGS that cannot go foreground
                return
            }
            try {
                ctx.startForegroundService(Intent(ctx, RecorderService::class.java).setAction(ACTION_START))
            } catch (e: Exception) { // e.g. ForegroundServiceStartNotAllowedException
                Log.w(TAG, "start failed", e)
                RecorderState.error.value = R.string.err_start_failed
            }
        }

        fun stop(ctx: Context, exitAfter: Boolean = false) {
            ctx.startService(
                Intent(ctx, RecorderService::class.java).setAction(if (exitAfter) ACTION_EXIT else ACTION_STOP)
            )
        }
    }
}
