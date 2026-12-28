package com.example.service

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
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class OverseerRelayServiceStatus(
    val running: Boolean = false,
    val paused: Boolean = false,
    val tickCount: Int = 0,
    val lastSummary: String = "Standby — start opt-in relay service to keep mesh checks active while backgrounded."
)

/**
 * Opt-in Play-compliant `dataSync` Foreground Service keeping the Nexus Overseer's local
 * watchdog & mesh-relay tick alive while the app is backgrounded.
 *
 * Always displays a persistent notification with explicit Pause/Resume and Stop controls.
 * Never performs hidden network uploads, covert caching, or silent executable updates.
 */
class OverseerRelayService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var tickJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                _status.value = _status.value.copy(
                    running = false,
                    paused = false,
                    lastSummary = "Relay service stopped by user."
                )
                stopTickLoop()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_PAUSE -> {
                val nextPaused = !_status.value.paused
                _status.value = _status.value.copy(
                    paused = nextPaused,
                    lastSummary = if (nextPaused) "Relay paused via notification." else "Relay resumed."
                )
                updateNotification(_status.value)
                return START_STICKY
            }
        }

        val initial = _status.value.copy(
            running = true,
            paused = false,
            lastSummary = intent?.getStringExtra(EXTRA_SUMMARY)?.takeIf { it.isNotBlank() }
                ?: "Overseer relay active — local mesh & checkpoint checks armed."
        )
        _status.value = initial
        startAsForeground(buildNotification(initial))
        startTickLoop()
        return START_STICKY
    }

    private fun startAsForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun startTickLoop() {
        if (tickJob?.isActive == true) return
        tickJob = scope.launch {
            while (true) {
                delay(TICK_INTERVAL_MS)
                val cur = _status.value
                if (!cur.running) break
                if (!cur.paused) {
                    val nextTick = cur.tickCount + 1
                    val updated = cur.copy(
                        tickCount = nextTick,
                        lastSummary = "Relay tick #$nextTick · local mesh heartbeat synced."
                    )
                    _status.value = updated
                    _tickEvents.value = nextTick
                    updateNotification(updated)
                }
            }
        }
    }

    private fun stopTickLoop() {
        tickJob?.cancel()
        tickJob = null
    }

    override fun onDestroy() {
        stopTickLoop()
        _status.value = _status.value.copy(running = false)
        scope.cancel()
        super.onDestroy()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Nexus Overseer Relay",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Persistent status while opt-in Overseer mesh relay service is active."
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun updateNotification(st: OverseerRelayServiceStatus) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.notify(NOTIF_ID, buildNotification(st))
    }

    private fun buildNotification(st: OverseerRelayServiceStatus): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val pauseIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, OverseerRelayService::class.java).setAction(ACTION_TOGGLE_PAUSE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, OverseerRelayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
            .setContentTitle(if (st.paused) "Nexus Relay Paused" else "Nexus Overseer Relay Active")
            .setContentText(st.lastSummary)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(0, if (st.paused) "Resume" else "Pause", pauseIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "nexus_overseer_relay"
        const val NOTIF_ID = 47471
        const val ACTION_START = "com.example.action.OVERSEER_RELAY_START"
        const val ACTION_TOGGLE_PAUSE = "com.example.action.OVERSEER_RELAY_TOGGLE_PAUSE"
        const val ACTION_STOP = "com.example.action.OVERSEER_RELAY_STOP"
        const val EXTRA_SUMMARY = "extra_summary"
        private const val TICK_INTERVAL_MS = 30_000L

        private val _status = MutableStateFlow(OverseerRelayServiceStatus())
        val status: StateFlow<OverseerRelayServiceStatus> = _status.asStateFlow()

        private val _tickEvents = MutableStateFlow(0)
        val tickEvents: StateFlow<Int> = _tickEvents.asStateFlow()

        fun start(context: Context, summary: String = "") {
            val intent = Intent(context, OverseerRelayService::class.java).apply {
                action = ACTION_START
                if (summary.isNotBlank()) putExtra(EXTRA_SUMMARY, summary)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, OverseerRelayService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }

        fun updateSummary(context: Context, summary: String) {
            val cur = _status.value
            if (!cur.running) return
            val updated = cur.copy(lastSummary = summary.take(120))
            _status.value = updated
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            val openAppIntent = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val pauseIntent = PendingIntent.getService(
                context,
                1,
                Intent(context, OverseerRelayService::class.java).setAction(ACTION_TOGGLE_PAUSE),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val stopIntent = PendingIntent.getService(
                context,
                2,
                Intent(context, OverseerRelayService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            nm.notify(
                NOTIF_ID,
                NotificationCompat.Builder(context, CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
                    .setContentTitle(if (updated.paused) "Nexus Relay Paused" else "Nexus Overseer Relay Active")
                    .setContentText(updated.lastSummary)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setContentIntent(openAppIntent)
                    .addAction(0, if (updated.paused) "Resume" else "Pause", pauseIntent)
                    .addAction(0, "Stop", stopIntent)
                    .build()
            )
        }
    }
}
