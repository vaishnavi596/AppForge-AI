package ai.appforge.mobile

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager

/** 2.19.0 (shell, needs the new APK): keeps a long AI job alive while the phone screen is off or the app is in the background.
 *  It only shows a small "working" notification and holds a CPU wake lock for the job; it does nothing else. The core starts/stops it
 *  inside try/catch, so an older APK without this class simply works as before. */
class KeepAliveService : Service() {
    private var lock: PowerManager.WakeLock? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { release(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return START_NOT_STICKY }
        val text = intent?.getStringExtra("text") ?: "AI काम कर रहा है"
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL, "AI का काम", NotificationManager.IMPORTANCE_LOW))
        val open = android.app.PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT), android.app.PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.stat_notify_sync).setContentTitle("4G AI").setContentText(text).setContentIntent(open).setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(NOTE_ID, n)
        if (lock == null) {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "appforge:job").also { it.acquire(20 * 60 * 1000L) }   // never longer than 20 minutes
        }
        return START_NOT_STICKY
    }

    private fun release() { try { lock?.let { if (it.isHeld) it.release() } } catch (e: Exception) { }; lock = null }
    override fun onDestroy() { release(); super.onDestroy() }

    companion object {
        const val CHANNEL = "appforge_job"
        const val NOTE_ID = 4417
        const val ACTION_STOP = "ai.appforge.mobile.STOP_KEEPALIVE"
        fun start(ctx: Context, text: String) {
            val i = Intent(ctx, KeepAliveService::class.java).putExtra("text", text)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }
        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, KeepAliveService::class.java).setAction(ACTION_STOP))
        }
    }
}
