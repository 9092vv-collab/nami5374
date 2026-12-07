package space.sgu.next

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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import space.sgu.next.core.platform.PlatformBridge
import space.sgu.next.data.background.BackgroundJob
import space.sgu.next.data.background.BackgroundWorkRepository

object AndroidKeepAlive {
    const val CHANNEL_WORK = "sgu_work"
    const val CHANNEL_DONE = "sgu_done"
    const val NOTIFICATION_ID_WORK = 7101
    const val NOTIFICATION_ID_DONE = 7102

    @Volatile
    var appVisible: Boolean = true

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var bound = false
    private var serviceRunning = false

    fun bind(context: Context, repository: BackgroundWorkRepository) {
        if (bound) return
        bound = true
        val app = context.applicationContext
        ensureChannels(app)

        PlatformBridge.isAppVisible = { appVisible }
        PlatformBridge.notifyWorkCompleted = { title, body ->
            notifyDone(app, title, body)
        }

        scope.launch {
            combine(repository.activeJobs, repository.settings) { jobs, settings ->
                jobs to settings
            }.collect { (jobs, settings) ->
                WorkService.keepAwake = settings.keepAwake
                WorkService.jobsSnapshot = jobs
                if (jobs.isNotEmpty()) {
                    runCatching {
                        app.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID_DONE)
                    }
                }
                if (jobs.isNotEmpty() && settings.foregroundService) {
                    if (!serviceRunning) {
                        serviceRunning = true
                        runCatching { app.startForegroundService(Intent(app, WorkService::class.java)) }
                    } else {
                        WorkService.refresh(app)
                    }
                } else if (serviceRunning) {
                    serviceRunning = false
                    runCatching { app.stopService(Intent(app, WorkService::class.java)) }
                }
            }
        }
    }

    private fun ensureChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_WORK, "백그라운드 작업 진행", NotificationManager.IMPORTANCE_LOW),
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_DONE, "백그라운드 작업 완료", NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    fun openAppIntent(ctx: Context): PendingIntent {
        val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            ?: Intent()
        return PendingIntent.getActivity(
            ctx,
            0,
            launch,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    fun buildWorkNotification(ctx: Context, jobs: List<BackgroundJob>): Notification {
        val title = if (jobs.size <= 1) {
            jobs.firstOrNull()?.title ?: "Nami next 작업 중"
        } else {
            "Nami next 작업 ${jobs.size}개 진행 중"
        }
        val body = jobs.joinToString("\n") { j ->
            buildString {
                append(j.title)
                if (j.detail.isNotBlank()) append(" · ${j.detail}")
                if (j.total > 0) append(" (${j.done}/${j.total})")
            }
        }
        val doneSum = jobs.sumOf { it.done }
        val totalSum = jobs.sumOf { it.total }
        return Notification.Builder(ctx, CHANNEL_WORK)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(title)
            .setContentText(body.lineSequence().firstOrNull().orEmpty())
            .setStyle(Notification.BigTextStyle().bigText(body))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent(ctx))
            .apply {
                if (totalSum > 0) setProgress(totalSum, doneSum, false)
            }
            .build()
    }

    private fun notifyDone(ctx: Context, title: String, body: String) {
        runCatching {
            val n = Notification.Builder(ctx, CHANNEL_DONE)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(title)
                .setContentText(body)
                .setContentIntent(openAppIntent(ctx))
                .setAutoCancel(true)
                .build()
            ctx.getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID_DONE, n)
        }
    }
}

class WorkService : Service() {
    companion object {
        @Volatile
        var jobsSnapshot: List<BackgroundJob> = emptyList()

        @Volatile
        var keepAwake: Boolean = false

        fun refresh(ctx: Context) {
            runCatching {
                ctx.getSystemService(NotificationManager::class.java)
                    ?.notify(AndroidKeepAlive.NOTIFICATION_ID_WORK, AndroidKeepAlive.buildWorkNotification(ctx, jobsSnapshot))
            }
        }
    }

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = AndroidKeepAlive.buildWorkNotification(this, jobsSnapshot)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(AndroidKeepAlive.NOTIFICATION_ID_WORK, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(AndroidKeepAlive.NOTIFICATION_ID_WORK, notification)
        }
        if (keepAwake && wakeLock == null) {
            wakeLock = getSystemService(PowerManager::class.java)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nami:work")
                ?.apply {
                    setReferenceCounted(false)
                    acquire(6 * 60 * 60 * 1000L)
                }
        } else if (!keepAwake && wakeLock != null) {
            wakeLock?.let { if (it.isHeld) it.release() }
            wakeLock = null
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSelf(startId)
    }

    override fun onDestroy() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        super.onDestroy()
    }
}
