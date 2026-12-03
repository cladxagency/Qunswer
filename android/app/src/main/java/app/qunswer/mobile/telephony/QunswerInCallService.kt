package app.qunswer.mobile.telephony

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.telecom.Call
import android.telecom.InCallService
import androidx.core.app.NotificationCompat
import app.qunswer.mobile.IncomingCallActivity
import app.qunswer.mobile.R
import app.qunswer.mobile.data.CallHistoryEntity
import app.qunswer.mobile.data.QunswerDatabase
import app.qunswer.mobile.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import java.util.concurrent.ConcurrentHashMap

class QunswerInCallService : InCallService() {
    private data class CallRecord(
        val startedAt: Long,
        var connectedAtElapsed: Long = 0L,
        var outcome: String = "missed",
        var autoAnswerTriggered: Boolean = false
    )

    private val records = ConcurrentHashMap<Call, CallRecord>()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val callbacks = ConcurrentHashMap<Call, Call.Callback>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val autoAnswerTasks = ConcurrentHashMap<Call, Runnable>()
    private val pendingAutoAnswerChecks = ConcurrentHashMap.newKeySet<Call>()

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
        CallSessionStore.setAutoAnswerCountdown(0)

        val callback = object : Call.Callback() {
            override fun onStateChanged(call: Call, state: Int) {
                when (state) {
                    Call.STATE_RINGING -> startAutoAnswerCountdown(call)
                    Call.STATE_ACTIVE -> {
                        cancelAutoAnswer(call)
                        records[call]?.apply {
                            if (connectedAtElapsed == 0L) connectedAtElapsed = SystemClock.elapsedRealtime()
                            outcome = if (autoAnswerTriggered) "auto_answered" else "answered"
                        }
                        CallSessionStore.setConnectedAt(records[call]?.connectedAtElapsed ?: SystemClock.elapsedRealtime())
                    }
                    else -> cancelAutoAnswer(call)
                }
                CallSessionStore.publish(call)
                showCallNotification(call)
            }
        }
        callbacks[call] = callback
        call.registerCallback(callback)
        if (call.state == Call.STATE_RINGING) startAutoAnswerCountdown(call)
        showCallNotification(call)
    }

    /** Called by the Answer button; cancel the timer before asking Telecom to answer. */
    internal fun answerManually(call: Call) {
        cancelAutoAnswer(call)
        if (call.state == Call.STATE_RINGING) call.answer(0)
    }

    internal fun cancelAutoAnswer(call: Call) {
        pendingAutoAnswerChecks.remove(call)
        autoAnswerTasks.remove(call)?.let { runnable -> mainHandler.removeCallbacks(runnable) }
        CallSessionStore.setAutoAnswerCountdown(0)
    }

    private fun startAutoAnswerCountdown(call: Call) {
        if (call.state != Call.STATE_RINGING || autoAnswerTasks.containsKey(call)) return
        if (!pendingAutoAnswerChecks.add(call)) return

        // Start the 10-second window from the incoming-call event, not after storage reads.
        val deadline = SystemClock.elapsedRealtime() + AUTO_ANSWER_DELAY_MS
        serviceScope.launch {
            val enabled = runCatching {
                SettingsStore(applicationContext).enabled.first()
            }.getOrDefault(false)
            mainHandler.post {
                // A manual answer/reject removes this pending marker and wins the race.
                if (!pendingAutoAnswerChecks.remove(call)) return@post
                if (!enabled || call.state != Call.STATE_RINGING || records[call] == null) return@post
                if (autoAnswerTasks.containsKey(call)) return@post
                scheduleAutoAnswer(call, deadline)
            }
        }
    }

    private fun scheduleAutoAnswer(call: Call, deadline: Long) {
        lateinit var task: Runnable
        task = Runnable {
            if (call.state != Call.STATE_RINGING || records[call] == null) {
                autoAnswerTasks.remove(call)
                CallSessionStore.setAutoAnswerCountdown(0)
                return@Runnable
            }
            val remainingMs = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
            val remainingSeconds = ((remainingMs + 999L) / 1000L).toInt()
            CallSessionStore.setAutoAnswerCountdown(remainingSeconds)
            if (remainingMs == 0L) {
                autoAnswerTasks.remove(call)
                records[call]?.autoAnswerTriggered = true
                records[call]?.outcome = "auto_answered"
                if (call.state == Call.STATE_RINGING) call.answer(0)
                CallSessionStore.setAutoAnswerCountdown(0)
            } else {
                mainHandler.postDelayed(task, minOf(1000L, remainingMs))
            }
        }
        autoAnswerTasks[call] = task
        CallSessionStore.setAutoAnswerCountdown(
            (((deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L) + 999L) / 1000L).toInt()
        )
        mainHandler.post(task)
    }

    internal fun markRejected(call: Call) {
        records[call]?.outcome = "rejected"
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        callbacks.remove(call)?.let { runCatching { call.unregisterCallback(it) } }
        cancelAutoAnswer(call)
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
            CallSessionStore.setAutoAnswerCountdown(0)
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
        private const val AUTO_ANSWER_DELAY_SECONDS = 10
        private const val AUTO_ANSWER_DELAY_MS = AUTO_ANSWER_DELAY_SECONDS * 1000L
        private const val CALL_CHANNEL_ID = "qunswer_calls"
        private const val CALL_NOTIFICATION_ID = 7101
    }
}
