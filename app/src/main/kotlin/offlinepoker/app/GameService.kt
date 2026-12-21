package offlinepoker.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import offlinepoker.server.GameServer
import java.io.IOException

/** Keeps the game server running while the host uses another app or locks the screen. */
class GameService : Service() {
    inner class LocalBinder : Binder() {
        /** The host's page, or null if the server could not start. */
        val hostUrl: String? get() = server?.hostUrl
        val hotspot get() = this@GameService.hotspot
    }

    private var server: GameServer? = null
    private lateinit var hotspot: LocalHotspot
    private lateinit var wakeLock: PowerManager.WakeLock

    override fun onCreate() {
        super.onCreate()
        hotspot = LocalHotspot(this)
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "offlinepoker:server")
        wakeLock.acquire()
        try {
            server = GameServer.launch()
        } catch (e: IOException) {
            Log.e("OfflinePoker", "Could not start the server", e)
        }
    }

    override fun onBind(intent: Intent): IBinder = LocalBinder()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            sendBroadcast(Intent(ACTION_CLOSED).setPackage(packageName))
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        } else {
            startForeground(1, buildNotification())
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        hotspot.stop()
        server?.stop()
        wakeLock.release()
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                CHANNEL, getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW,
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
            Notification.Builder(this, CHANNEL)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 0, Intent(this, GameService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return builder
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.notification_text))
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, getString(R.string.notification_stop), stop).build())
            .setOngoing(true)
            .build()
    }

    companion object {
        const val ACTION_STOP = "offlinepoker.app.STOP"
        const val ACTION_CLOSED = "offlinepoker.app.CLOSED"
        private const val CHANNEL = "game"
    }
}
