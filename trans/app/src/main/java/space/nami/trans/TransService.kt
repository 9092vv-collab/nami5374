package space.nami.trans

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager

/** 번역하는 동안 알림을 띄워 두는 서비스: 화면을 나가거나 꺼도 네트워크·CPU가 안 끊기게. */
class TransService : Service() {
    private var lock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        lock = (getSystemService(Context.POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nami:trans").apply { setReferenceCounted(false); acquire(6 * 60 * 60 * 1000L) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(ID, build(this, intent?.getStringExtra("text") ?: "번역 중"), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        return START_NOT_STICKY
    }

    override fun onDestroy() { lock?.let { if (it.isHeld) it.release() }; super.onDestroy() }

    companion object {
        private const val ID = 7
        private const val CH = "trans"
        private fun build(ctx: Context, text: String): Notification {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CH) == null) nm.createNotificationChannel(NotificationChannel(CH, "번역 진행", NotificationManager.IMPORTANCE_LOW))
            val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
            return Notification.Builder(ctx, CH).setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("Nami 번역")
                .setContentText(text).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open).build()
        }
        /** 시작하거나 알림 문구 바꾸기. */
        fun update(ctx: Context, text: String) {
            runCatching { ctx.startForegroundService(Intent(ctx, TransService::class.java).putExtra("text", text)) }
        }
        fun stop(ctx: Context) { ctx.stopService(Intent(ctx, TransService::class.java)) }
    }
}
