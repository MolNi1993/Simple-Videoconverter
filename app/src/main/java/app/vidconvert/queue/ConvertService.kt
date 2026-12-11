package app.vidconvert.queue

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import app.vidconvert.MainActivity
import app.vidconvert.R
import app.vidconvert.core.Eta
import app.vidconvert.core.Fmt
import app.vidconvert.core.Lang
import app.vidconvert.core.Logx
import app.vidconvert.core.SettingsStore
import app.vidconvert.core.Storage
import app.vidconvert.engine.Engine
import app.vidconvert.model.JobStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job as CJob
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Arbeitet die Warteschlange im Vordergrunddienst ab. Dadurch laufen
 * Konvertierungen weiter, wenn der Bildschirm ausgeht oder der Benutzer
 * die App verlässt.
 */
class ConvertService : Service() {

    companion object {
        const val CHANNEL_ID = "convert"
        const val NOTIF_ID = 4711
        const val ACTION_START = "app.vidconvert.action.START"
        const val ACTION_PAUSE = "app.vidconvert.action.PAUSE"
        const val ACTION_RESUME = "app.vidconvert.action.RESUME"
        const val ACTION_SKIP = "app.vidconvert.action.SKIP"
        const val ACTION_STOP = "app.vidconvert.action.STOP"

        fun start(ctx: Context) {
            val i = Intent(ctx, ConvertService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }

        fun send(ctx: Context, action: String) {
            runCatching { ctx.startService(Intent(ctx, ConvertService::class.java).setAction(action)) }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var worker: CJob? = null
    private var engine: Engine? = null
    private var wakeLock: PowerManager.WakeLock? = null

    @Volatile
    private var stopAll = false

    override fun onBind(intent: Intent?): IBinder? = null

    /** Texte in der gewählten App-Sprache. */
    private fun str(id: Int, vararg args: Any): String = Lang.localized(this).getString(id, *args)

    override fun onCreate() {
        super.onCreate()
        Logx.init(applicationContext)
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> { QueueRepo.setPaused(true); updateNotification() }
            ACTION_RESUME -> { QueueRepo.setPaused(false); updateNotification(); ensureWorker() }
            ACTION_SKIP -> engine?.cancel()
            ACTION_STOP -> { stopAll = true; engine?.cancel(); QueueRepo.setPaused(false) }
            else -> { stopAll = false; QueueRepo.setPaused(false) }
        }
        startForegroundSafe()
        if (intent?.action != ACTION_STOP) ensureWorker()
        else if (worker?.isActive != true) stopForegroundAndSelf()
        return START_STICKY
    }

    /** Android 15+: Vordergrunddienste dieses Typs werden nach längerer Zeit beendet. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Logx.w("Service", "Zeitlimit für Vordergrunddienste erreicht – Warteschlange wird angehalten")
        QueueRepo.setPaused(true)
        engine?.cancel()
        notifyPlain(str(R.string.notif_timeout_title), str(R.string.notif_timeout_text))
        stopForegroundAndSelf()
    }

    private fun ensureWorker() {
        if (worker?.isActive == true) return
        worker = scope.launch { workLoop() }
    }

    private suspend fun workLoop() {
        QueueRepo.setRunning(true)
        acquireWake()
        try {
            while (!stopAll && scope.isActive) {
                if (QueueRepo.paused.value) { kotlinx.coroutines.delay(500); continue }
                val item = QueueRepo.nextQueued() ?: break
                runOne(item)
            }
        } finally {
            QueueRepo.setRunning(false)
            releaseWake()
            Storage.clearTemp(applicationContext)
            Logx.flushBlocking()
            if (QueueRepo.pendingCount == 0) {
                val done = QueueRepo.items.value.count { it.state.status == JobStatus.DONE }
                val failed = QueueRepo.items.value.count { it.state.status == JobStatus.FAILED }
                notifyPlain(
                    if (failed == 0) str(R.string.notif_done_title) else str(R.string.notif_done_failed_title, failed),
                    str(R.string.notif_done_text, done)
                )
                stopForegroundAndSelf()
            }
        }
    }

    private fun runOne(item: JobItem) {
        val id = item.job.id
        QueueRepo.update(id) {
            it.copy(status = JobStatus.RUNNING, startedAt = System.currentTimeMillis(), progress = 0f, message = "")
        }
        updateNotification(item.job.title, 0f)
        val e = Engine(applicationContext)
        engine = e
        var last = 0L
        val res = e.run(item.job) { p, stage ->
            val now = System.currentTimeMillis()
            QueueRepo.update(id) { it.copy(progress = p, stage = stage) }
            if (now - last > 700) { last = now; updateNotification(item.job.title, p) }
        }
        engine = null
        QueueRepo.update(id) {
            it.copy(
                status = when {
                    res.cancelled -> JobStatus.CANCELLED
                    res.ok && res.outputs.isEmpty() -> JobStatus.SKIPPED
                    res.ok -> JobStatus.DONE
                    else -> JobStatus.FAILED
                },
                progress = if (res.ok) 1f else it.progress,
                message = res.message,
                outputs = res.outputs,
                finishedAt = System.currentTimeMillis()
            )
        }
        Logx.i("Service", "«${item.job.title}»: ${if (res.ok) "OK" else "FEHLER"} – ${res.message}")
        if (res.ok && SettingsStore.current.deleteSourceAfter && res.outputs.isNotEmpty()) {
            item.job.inputs.forEach { ref ->
                (ref as? app.vidconvert.core.MediaRef.PathRef)?.file?.let {
                    if (it.delete()) Logx.i("Service", "Quelle gelöscht: ${it.name}")
                }
            }
        }
        res.outputs.forEach { Storage.scan(applicationContext, it) }
    }

    // ------------------------------------------------------------- Benachrichtigung

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, str(R.string.channel_convert), NotificationManager.IMPORTANCE_LOW).apply {
                    description = str(R.string.channel_convert_desc)
                    setShowBadge(false)
                }
            )
        }
    }

    private fun contentIntent(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun action(title: String, act: String): NotificationCompat.Action {
        val pi = PendingIntent.getService(
            this, act.hashCode(), Intent(this, ConvertService::class.java).setAction(act),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Action.Builder(0, title, pi).build()
    }

    private fun etaText(ms: Long): String =
        if (ms < 0) str(R.string.eta_unknown) else str(R.string.eta_approx, Fmt.timeShort(ms))

    private fun build(title: String, progress: Float): Notification {
        val pending = QueueRepo.pendingCount
        val total = QueueRepo.totalCount
        val overall = QueueRepo.overallProgress
        val paused = QueueRepo.paused.value
        val now = System.currentTimeMillis()
        val line1 = str(R.string.notif_progress, Fmt.percent(progress), Fmt.percent(overall))
        val line2 = str(
            R.string.progress_times,
            Fmt.timeShort(QueueRepo.runElapsedMs(now)), etaText(QueueRepo.runRemainingMs(now))
        )
        val cur = QueueRepo.current()
        val line3 = if (cur != null && cur.state.startedAt > 0) {
            val el = now - cur.state.startedAt
            str(R.string.notif_file_times, Fmt.timeShort(el), etaText(Eta.remainingMs(el, cur.state.progress)))
        } else null
        val line4 = str(R.string.notif_pending, pending, total)
        val big = listOfNotNull(line1, line2, line3, line4).joinToString("\n")
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_convert)
            .setContentTitle(if (paused) str(R.string.notif_paused_title, title) else title)
            .setContentText("$line1 · $line2")
            .setStyle(NotificationCompat.BigTextStyle().bigText(big))
            .setProgress(1000, (overall * 1000).toInt(), false)
            .setOngoing(!paused)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(contentIntent())
            .addAction(
                if (paused) action(str(R.string.queue_resume), ACTION_RESUME)
                else action(str(R.string.queue_pause), ACTION_PAUSE)
            )
            .addAction(action(str(R.string.queue_skip), ACTION_SKIP))
            .addAction(action(str(R.string.queue_stop), ACTION_STOP))
            .build()
    }

    private fun startForegroundSafe() {
        val n = build(QueueRepo.items.value.firstOrNull { !it.state.done }?.job?.title ?: str(R.string.queue_title), 0f)
        runCatching {
            ServiceCompat.startForeground(
                this, NOTIF_ID, n,
                if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING else 0
            )
        }.onFailure { Logx.e("Service", "startForeground fehlgeschlagen", it) }
    }

    private fun updateNotification(title: String? = null, progress: Float = 0f) {
        val t = title ?: QueueRepo.items.value.firstOrNull { !it.state.done }?.job?.title ?: str(R.string.queue_title)
        runCatching {
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID, build(t, progress))
        }
    }

    private fun notifyPlain(title: String, text: String) {
        runCatching {
            getSystemService(NotificationManager::class.java).notify(
                NOTIF_ID + 1,
                NotificationCompat.Builder(this, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_stat_convert)
                    .setContentTitle(title).setContentText(text)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                    .setAutoCancel(true).setContentIntent(contentIntent())
                    .build()
            )
        }
    }

    private fun stopForegroundAndSelf() {
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    private fun acquireWake() {
        if (!SettingsStore.current.keepAwake) return
        runCatching {
            val pm = getSystemService(PowerManager::class.java)
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Vidconvert:convert").apply {
                setReferenceCounted(false); acquire(6 * 60 * 60 * 1000L)
            }
            Logx.d("Service", "WakeLock aktiv")
        }
    }

    private fun releaseWake() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wakeLock = null
    }

    override fun onDestroy() {
        engine?.cancel()
        scope.cancel()
        releaseWake()
        QueueRepo.setRunning(false)
        Logx.i("Service", "Dienst beendet")
        super.onDestroy()
    }
}
