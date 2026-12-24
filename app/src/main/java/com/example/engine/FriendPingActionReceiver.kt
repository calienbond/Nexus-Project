package com.example.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

data class FriendPingDecision(
    val requestId: String,
    val accepted: Boolean,
    val friend: FriendContact?
)

/**
 * Handles Yes / No action button taps directly from Android friend-request push notifications.
 * Strictly internal (exported = false) and persists immediately so decisions survive process death.
 */
class FriendPingActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val requestId = intent.getStringExtra(EXTRA_REQUEST_ID) ?: return
        val notifId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)
        val current = OfflineCommsEngine.load(context)

        when (intent.action) {
            ACTION_ACCEPT_FRIEND -> {
                val (next, friend) = OfflineCommsEngine.acceptPendingRequest(current, requestId)
                OfflineCommsEngine.save(context, next)
                _decisions.tryEmit(FriendPingDecision(requestId, accepted = true, friend = friend))
            }
            ACTION_DECLINE_FRIEND -> {
                val next = OfflineCommsEngine.declinePendingRequest(current, requestId)
                OfflineCommsEngine.save(context, next)
                _decisions.tryEmit(FriendPingDecision(requestId, accepted = false, friend = null))
            }
        }
        if (notifId >= 0) {
            runCatching { NotificationManagerCompat.from(context).cancel(notifId) }
        }
    }

    companion object {
        const val ACTION_ACCEPT_FRIEND = "com.example.action.ACCEPT_FRIEND_PING"
        const val ACTION_DECLINE_FRIEND = "com.example.action.DECLINE_FRIEND_PING"
        const val EXTRA_REQUEST_ID = "extra_request_id"
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"

        private val _decisions = MutableSharedFlow<FriendPingDecision>(extraBufferCapacity = 8)
        val decisions: SharedFlow<FriendPingDecision> = _decisions.asSharedFlow()
    }
}
