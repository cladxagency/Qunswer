package app.qunswer.mobile.telephony

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.telecom.Call
import android.telecom.InCallService
import androidx.core.app.NotificationCompat
import app.qunswer.mobile.IncomingCallActivity
import app.qunswer.mobile.R
import app.qunswer.mobile.data.CallHistoryEntity
import app.qunswer.mobile.data.QunswerDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

class QunswerInCallService : InCallService() {
    private data class CallRecord(
        val startedAt: Long,
        var connectedAtElapsed: Long = 0L,
        var outcome: String = "missed"
    )

    private val records = ConcurrentHashMap<Call, CallRecord>()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val callbacks = ConcurrentHashMap<Call, Call.Callback>()

    override fun onCreate() {
        super.onCreate()
        CallSessionStore.attach(this)
        createCallChannel()
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        records[call] = CallRecord(startedAt = System.currentTimeMillis())
        if (call.state == Call.STATE_ACTIVE) {
            val connected = SystemClock.elapsedRealtime()
            records[call]?.apply { connectedAtElapsed = connected; outcome = "answered" }
            CallSessionStore.setConnectedAt(connected)
        } else {
            CallSessionStore.setConnectedAt(0L)
        }
        CallSessionStore.publish(call)
        CallSessionStore.setMutedState(false)

        val callback = object : Call.Callback() {
            override fun onStateChanged(call: Call, state: Int) {
                when (state) {
                    Call.STATE_ACTIVE -> {
                        records[call]?.apply {
                            if (connectedAtElapsed == 0L) connectedAtElapsed = SystemClock.elapsedRealtime()
                            outcome = "answered"
                        }
                        CallSessionStore.setConnectedAt(records[call]?.connectedAtElapsed ?: SystemClock.elapsedRealtime())
                    }
                    Call.STATE_DISCONNECTED -> Unit
                }
                CallSessionStore.publish(call)
                showCallNotification(call)
            }
        }
        callbacks[call] = callback
        call.registerCallback(callback)
        showCallNotification(call)
    }

    internal fun markRejected(call: Call) {
        records[call]?.outcome = "rejected"
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        callbacks.remove(call)?.let { runCatching { call.unregisterCallback(it) } }
        val record = records.remove(call)
        val number = call.details.handle?.schemeSpecificPart.orEmpty()
        val displayName = call.details.callerDisplayName.orEmpty()
        if (record != null) {
            val duration = if (record.connectedAtElapsed > 0L)
                ((SystemClock.elapsedRealtime() - record.connectedAtElapsed) / 1000L).coerceAtLeast(0L)
            else 0L
            serviceScope.launch {
                runCatching {
                    QunswerDatabase.get(applicationContext).calls().insert(
                        CallHistoryEntity(
                            phoneNumber = number,
                            displayName = displayName,
                            startedAt = record.startedAt,
                            durationSeconds = duration,
                            outcome = record.outcome
                        )
                    )
                }
            }
        }
        if (CallSessionStore.activeCall.value.call === call) {
            CallSessionStore.publish(null)
            CallSessionStore.setConnectedAt(0L)
            CallSessionStore.setMutedState(false)
        }
        getSystemService(NotificationManager::class.java).cancel(CALL_NOTIFICATION_ID)
    }

    override fun onCallAudioStateChanged(audioState: android.telecom.CallAudioState) {
        super.onCallAudioStateChanged(audioState)
        CallSessionStore.setMutedState(audioState.isMuted)
    }

    override fun onDestroy() {
        CallSessionStore.detach(this)
        super.onDestroy()
    }

    private fun createCallChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CALL_CHANNEL_ID,
                "Incoming and ongoing calls",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Shows Qunswer's full-screen incoming and ongoing call controls"
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun showCallNotification(call: Call) {
        val handle = call.details.handle?.schemeSpecificPart.orEmpty()
        val title = call.details.callerDisplayName?.takeIf { it.isNotBlank() } ?: handle.ifBlank { "Unknown caller" }
        val incoming = call.state == Call.STATE_RINGING
        val screenIntent = Intent(this, IncomingCallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val screenPendingIntent = PendingIntent.getActivity(
            this, CALL_NOTIFICATION_ID, screenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, CALL_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_call_notification)
            .setContentTitle(if (incoming) "Incoming call" else "Call in progress")
            .setContentText(title)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(screenPendingIntent)
            .setFullScreenIntent(screenPendingIntent, true)
            .build()
        runCatching {
            getSystemService(NotificationManager::class.java).notify(CALL_NOTIFICATION_ID, notification)
        }
    }

    companion object {
        private const val CALL_CHANNEL_ID = "qunswer_calls"
        private const val CALL_NOTIFICATION_ID = 7101
    }
}
