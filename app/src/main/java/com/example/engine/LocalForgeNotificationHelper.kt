package com.example.engine

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

/**
 * Standard Android local push notification helper (zero prohibited NotificationListener permissions).
 * Posts real notifications for relativistic relay arrivals, emergent voice reflections,
 * thermal warnings, and live Vessel pulses when the user grants POST_NOTIFICATIONS.
 */
object LocalForgeNotificationHelper {
    const val CHANNEL_ID = "localforge_vessel_pulse"
    const val CALL_CHANNEL_ID = "nexus_comms_calls"
    const val INCOMING_CALL_NOTIF_ID = 47801

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "LocalForge Vessel Pulse",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Live updates from LocalForge relays, emergent voice, and thermal governor"
            }
            val callChannel = NotificationChannel(
                CALL_CHANNEL_ID,
                "Nexus Calls & Messages",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "High-priority alerts for incoming P2P voice, video, AI collaborative calls, and messages"
                enableVibration(true)
            }
            nm.createNotificationChannel(channel)
            nm.createNotificationChannel(callChannel)
        }
    }

    fun hasPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun post(context: Context, title: String, body: String, notificationId: Int = (System.currentTimeMillis() and 0xFFFF).toInt()): Boolean {
        if (!hasPermission(context)) return false
        ensureChannel(context)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        return runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notif)
            true
        }.getOrDefault(false)
    }

    fun postFriendRequest(
        context: Context,
        requestId: String,
        displayName: String,
        body: String,
        notificationId: Int = (requestId.hashCode() and 0x7FFF) + 1000
    ): Boolean {
        if (!hasPermission(context)) return false
        ensureChannel(context)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPi = PendingIntent.getActivity(
            context,
            notificationId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val yesIntent = Intent(context, FriendPingActionReceiver::class.java).apply {
            action = FriendPingActionReceiver.ACTION_ACCEPT_FRIEND
            putExtra(FriendPingActionReceiver.EXTRA_REQUEST_ID, requestId)
            putExtra(FriendPingActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
        }
        val noIntent = Intent(context, FriendPingActionReceiver::class.java).apply {
            action = FriendPingActionReceiver.ACTION_DECLINE_FRIEND
            putExtra(FriendPingActionReceiver.EXTRA_REQUEST_ID, requestId)
            putExtra(FriendPingActionReceiver.EXTRA_NOTIFICATION_ID, notificationId)
        }
        val yesPi = PendingIntent.getBroadcast(
            context,
            notificationId * 2,
            yesIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val noPi = PendingIntent.getBroadcast(
            context,
            notificationId * 2 + 1,
            noIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Add friend: $displayName?")
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openPi)
            .addAction(0, "Yes — Add", yesPi)
            .addAction(0, "No", noPi)
            .setAutoCancel(true)
            .build()
        return runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notif)
            true
        }.getOrDefault(false)
    }

    fun postIncomingCall(
        context: Context,
        remoteLabel: String,
        isVideo: Boolean,
        isAiCollaborative: Boolean = false
    ): Boolean {
        if (!hasPermission(context)) return false
        ensureChannel(context)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPi = PendingIntent.getActivity(
            context,
            INCOMING_CALL_NOTIF_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val callType = when {
            isAiCollaborative -> "AI Collaborative Call"
            isVideo -> "P2P Video Call"
            else -> "P2P Voice Call"
        }
        val notif = NotificationCompat.Builder(context, CALL_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Incoming $callType")
            .setContentText("From $remoteLabel · tap to answer in Nexus Comms")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openPi)
            .setAutoCancel(true)
            .build()
        return runCatching {
            NotificationManagerCompat.from(context).notify(INCOMING_CALL_NOTIF_ID, notif)
            true
        }.getOrDefault(false)
    }

    fun cancelIncomingCall(context: Context) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(INCOMING_CALL_NOTIF_ID)
        }
    }

    fun postIncomingMessage(
        context: Context,
        fromLabel: String,
        preview: String,
        notificationId: Int = (fromLabel.hashCode() and 0x7FFF) + 2000
    ): Boolean {
        if (!hasPermission(context)) return false
        ensureChannel(context)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPi = PendingIntent.getActivity(
            context,
            notificationId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(context, CALL_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Message from $fromLabel")
            .setContentText(preview.take(140))
            .setStyle(NotificationCompat.BigTextStyle().bigText(preview.take(400)))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openPi)
            .setAutoCancel(true)
            .build()
        return runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notif)
            true
        }.getOrDefault(false)
    }
}
