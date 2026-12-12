package com.nexora.ai.service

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
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.nexora.ai.MainActivity
import com.nexora.ai.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Keeps NEXORA running while an answer, an arena run or a knowledge install is in progress, even when
 * the user leaves the app. Without it Android freezes background apps and drops their network
 * sockets ("Software caused connection abort").
 */
object KeepAlive {
    /** Active work: tag -> human readable label. */
    val holders = MutableStateFlow<Map<String, String>>(emptyMap())

    fun acquire(context: Context, tag: String, label: String) {
        val wasEmpty = holders.value.isEmpty()
        holders.update { it + (tag to label) }
        val intent = Intent(context, GenerationService::class.java)
        try {
            if (wasEmpty) ContextCompat.startForegroundService(context, intent) else context.startService(intent)
        } catch (e: Exception) {
            // Starting from the background can be refused on some Android versions; the work still
            // continues while the app process is alive.
        }
    }

    fun release(tag: String) = holders.update { it - tag }
}

class GenerationService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannels(this)
        startInForeground(KeepAlive.holders.value.values.firstOrNull())
        wakeLock = (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "NEXORA:generation")
            .apply { setReferenceCounted(false); acquire(WAKE_TIMEOUT_MS) }
        scope.launch {
            KeepAlive.holders.collect { work ->
                if (work.isEmpty()) {
                    ServiceCompat.stopForeground(this@GenerationService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else {
                    NotificationManagerCompat.from(this@GenerationService).takeIf { canNotify(this@GenerationService) }
                        ?.notify(ONGOING_ID, ongoing(work.values.first(), work.size))
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startInForeground(KeepAlive.holders.value.values.firstOrNull())
        if (KeepAlive.holders.value.isEmpty()) stopSelf()
        return START_NOT_STICKY
    }

    private fun startInForeground(label: String?) {
        val n = ongoing(label, KeepAlive.holders.value.size)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        runCatching { ServiceCompat.startForeground(this, ONGOING_ID, n, type) }
    }

    private fun ongoing(label: String?, count: Int): Notification =
        NotificationCompat.Builder(this, CHANNEL_WORK)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(getString(R.string.notif_working))
            .setContentText(label ?: getString(R.string.generating) + if (count > 1) " (+${count - 1})" else "")
            .setProgress(0, 0, true)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openApp(this))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()

    /** Android 15 limits dataSync services; stop gracefully if the system says time is up. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSelf()
    }

    override fun onDestroy() {
        scope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_WORK = "work"
        const val CHANNEL_DONE = "done"
        private const val ONGOING_ID = 1001
        private const val WAKE_TIMEOUT_MS = 30 * 60 * 1000L

        fun createChannels(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL_WORK, context.getString(R.string.channel_work), NotificationManager.IMPORTANCE_LOW))
            nm.createNotificationChannel(NotificationChannel(CHANNEL_DONE, context.getString(R.string.channel_done), NotificationManager.IMPORTANCE_DEFAULT))
        }

        fun canNotify(context: Context) = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

        fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        /** "Answer ready" notification, shown only when the user is outside the app. */
        @android.annotation.SuppressLint("MissingPermission")
        fun notifyDone(context: Context, id: Int, title: String, text: String) {
            if (!canNotify(context)) return
            createChannels(context)
            val n = NotificationCompat.Builder(context, CHANNEL_DONE)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setContentIntent(openApp(context))
                .build()
            NotificationManagerCompat.from(context).notify(2000 + id, n)
        }
    }
}
