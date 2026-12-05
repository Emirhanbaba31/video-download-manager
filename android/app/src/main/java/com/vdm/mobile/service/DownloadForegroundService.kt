package com.vdm.mobile.service

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.vdm.mobile.MainActivity
import com.vdm.mobile.R
import com.vdm.mobile.VdmApplication
import com.vdm.mobile.data.DownloadJob
import com.vdm.mobile.engine.ProgressParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class DownloadForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observerJob: Job? = null
    private var eventsJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastNotifyMs: Long = 0L

    private val downloadManager: DownloadManager
        get() = VdmApplication.instance.downloadManager

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // CRITICAL (Android 14-16): Must call startForeground as the VERY FIRST line
        // before awaiting any async init or work, to avoid ForegroundServiceDidNotStartInTimeException.
        val initialJob = downloadManager.activeJob()
        val initialNotif = buildProgressNotification(initialJob)
        startForegroundSafely(initialNotif)

        when (intent?.action) {
            ACTION_CANCEL_JOB -> {
                val jobId = intent.getStringExtra(EXTRA_JOB_ID)
                if (!jobId.isNullOrBlank()) {
                    downloadManager.cancelJob(jobId)
                }
            }
            ACTION_CANCEL_ALL -> {
                downloadManager.cancelAllActive()
            }
        }

        acquireWakeLock()
        startObservingQueue()

        return START_NOT_STICKY
    }

    private fun startForegroundSafely(notification: Notification) {
        try {
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            }
            ServiceCompat.startForeground(this, PROGRESS_NOTIFICATION_ID, notification, fgsType)
        } catch (e: Throwable) {
            Log.e(TAG, "startForeground failed: ${e.message}", e)
            stopSelf()
        }
    }

    private fun startObservingQueue() {
        if (observerJob?.isActive != true) {
            observerJob = serviceScope.launch {
                downloadManager.jobs.collect { jobs ->
                    val active = jobs.firstOrNull { it.status.isActive }
                    if (active == null) {
                        // Brief grace delay in case next queued item transitions immediately
                        delay(450L)
                        if (!downloadManager.hasActiveOrQueuedJobs()) {
                            releaseWakeLock()
                            stopForeground(STOP_FOREGROUND_REMOVE)
                            stopSelf()
                        }
                    } else {
                        val now = System.currentTimeMillis()
                        if (now - lastNotifyMs >= 900L) {
                            lastNotifyMs = now
                            val nm = getSystemService(NotificationManager::class.java)
                            nm?.notify(PROGRESS_NOTIFICATION_ID, buildProgressNotification(active))
                        }
                    }
                }
            }
        }

        if (eventsJob?.isActive != true) {
            eventsJob = serviceScope.launch {
                downloadManager.events.collect { event ->
                    val nm = getSystemService(NotificationManager::class.java) ?: return@collect
                    when (event) {
                        is DownloadNotificationEvent.Completed -> {
                            nm.notify(
                                event.jobId.hashCode(),
                                buildResultNotification(
                                    title = "İndirme tamamlandı",
                                    body = event.title
                                )
                            )
                        }
                        is DownloadNotificationEvent.Failed -> {
                            nm.notify(
                                event.jobId.hashCode(),
                                buildResultNotification(
                                    title = "İndirme başarısız",
                                    body = "${event.title} — ${event.reason}"
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    // Android 15+ (API 35) 6-hour dataSync FGS timeout handler
    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "dataSync FGS timeout reached (startId=$startId, type=$fgsType); pausing queue cleanly")
        downloadManager.pauseAllForTimeout()
        releaseWakeLock()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        observerJob?.cancel()
        eventsJob?.cancel()
        serviceScope.cancel()
        releaseWakeLock()
        super.onDestroy()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        runCatching {
            val pm = getSystemService(PowerManager::class.java) ?: return
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "vdm:DownloadWakeLock").apply {
                setReferenceCounted(false)
                acquire(5L * 60L * 60L * 1000L) // Max 5 hours safety cap
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        }
        wakeLock = null
    }

    private fun buildProgressNotification(job: DownloadJob?): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = job?.request?.title?.takeIf { it.isNotBlank() } ?: "VDM İndirme Motoru"
        val details = buildList {
            if (job != null) {
                add(job.phaseLabel)
                if (job.speedText.isNotBlank()) add(job.speedText)
                if (job.etaText.isNotBlank()) add("Kalan ${job.etaText}")
            } else {
                add("Kuyruk hazırlanıyor…")
            }
        }.joinToString(" • ")

        val builder = NotificationCompat.Builder(this, VdmApplication.CHANNEL_DOWNLOADS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(details)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(openPending)

        if (job != null && job.progress >= 0f) {
            builder.setProgress(100, ProgressParser.percentInt(job.progress), false)
        } else {
            builder.setProgress(100, 0, true)
        }

        if (job != null) {
            val cancelIntent = Intent(this, DownloadForegroundService::class.java).apply {
                action = ACTION_CANCEL_JOB
                putExtra(EXTRA_JOB_ID, job.id)
            }
            val cancelPending = PendingIntent.getService(
                this,
                job.id.hashCode(),
                cancelIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "İptal Et", cancelPending)
        }

        return builder.build()
    }

    private fun buildResultNotification(title: String, body: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            1,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, VdmApplication.CHANNEL_COMPLETE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(openPending)
            .build()
    }

    companion object {
        private const val TAG = "DownloadFgService"
        private const val PROGRESS_NOTIFICATION_ID = 4001
        const val ACTION_START = "com.vdm.mobile.action.START"
        const val ACTION_CANCEL_JOB = "com.vdm.mobile.action.CANCEL_JOB"
        const val ACTION_CANCEL_ALL = "com.vdm.mobile.action.CANCEL_ALL"
        const val EXTRA_JOB_ID = "extra_job_id"

        fun start(context: Context) {
            val intent = Intent(context, DownloadForegroundService::class.java).apply {
                action = ACTION_START
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (e: Throwable) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    e is ForegroundServiceStartNotAllowedException
                ) {
                    Log.w(TAG, "ForegroundServiceStartNotAllowedException; job continues in process", e)
                } else {
                    Log.e(TAG, "Could not start DownloadForegroundService: ${e.message}", e)
                }
            }
        }
    }
}
