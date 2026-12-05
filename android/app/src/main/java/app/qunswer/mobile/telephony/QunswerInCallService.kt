package app.qunswer.mobile.telephony

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.telecom.Call
import android.telecom.InCallService
import android.provider.ContactsContract
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.Person as CompatPerson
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
    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(serviceJob + Dispatchers.IO)
    private val callbacks = ConcurrentHashMap<Call, Call.Callback>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val autoAnswerTasks = ConcurrentHashMap<Call, Runnable>()
    private val pendingAutoAnswerChecks = ConcurrentHashMap.newKeySet<Call>()
    private val autoAnswerWakeLocks = ConcurrentHashMap<Call, PowerManager.WakeLock>()
    private val fullScreenShown = ConcurrentHashMap.newKeySet<Call>()

    override fun onCreate() {
        super.onCreate()
        CallSessionStore.attach(this)
        createCallChannel()
    }

    /** Telecom calls this when the in-call UI should be brought to the foreground. */
    override fun onBringToForeground(showDialpad: Boolean) {
        super.onBringToForeground(showDialpad)
        val intent = Intent(this, IncomingCallActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_SHOW_DIALPAD, showDialpad)
        }
        runCatching { startActivity(intent) }
            .onFailure { error -> android.util.Log.e("QunswerInCallService", "IN_CALL_UI_LAUNCH_FAILED", error) }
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
                            outcome = if (autoAnswerTriggered) "auto_answered" else "answered_manually"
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
        autoAnswerWakeLocks.remove(call)?.let { lock -> runCatching { if (lock.isHeld) lock.release() } }
        CallSessionStore.setAutoAnswerCountdown(0)
    }

    private fun startAutoAnswerCountdown(call: Call) {
        if (call.state != Call.STATE_RINGING || autoAnswerTasks.containsKey(call)) return
        if (!pendingAutoAnswerChecks.add(call)) return

        // Keep the CPU awake briefly so the 10-second manual-answer window also advances
        // while the display is off and the device enters idle.
        runCatching {
            val power = getSystemService(PowerManager::class.java)
            val lock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Qunswer:IncomingCallTimer")
            lock.setReferenceCounted(false)
            lock.acquire(62_000L)
            autoAnswerWakeLocks.put(call, lock)?.let { old -> runCatching { if (old.isHeld) old.release() } }
        }
        // Anchor the countdown to the ring event, not to the completion of DataStore I/O.
        val ringingAt = SystemClock.elapsedRealtime()
        serviceScope.launch {
            val settings = SettingsStore(applicationContext)
            val enabled = runCatching { settings.enabled.first() }.getOrDefault(false)
            val unknownOnly = runCatching { settings.autoAnswerUnknownOnly.first() }.getOrDefault(false)
            val contactPermission = checkSelfPermission(android.Manifest.permission.READ_CONTACTS) == android.content.pm.PackageManager.PERMISSION_GRANTED
            val isKnownContact = if (unknownOnly && contactPermission) {
                runCatching { isNumberInContacts(call.details.handle?.schemeSpecificPart.orEmpty()) }.getOrDefault(true)
            } else if (unknownOnly) true else false
            val delaySeconds = runCatching { settings.autoAnswerDelaySeconds.first() }.getOrDefault(10).coerceIn(3, 60)
            val deadline = ringingAt + delaySeconds * 1000L
            mainHandler.post {
                // A manual answer/reject removes this pending marker and wins the race.
                if (!pendingAutoAnswerChecks.remove(call)) return@post
                if (!enabled || (unknownOnly && isKnownContact) || call.state != Call.STATE_RINGING || records[call] == null) {
                    autoAnswerWakeLocks.remove(call)?.let { lock -> runCatching { if (lock.isHeld) lock.release() } }
                    return@post
                }
                if (autoAnswerTasks.containsKey(call)) return@post
                scheduleAutoAnswer(call, deadline)
            }
        }
    }

    private fun isNumberInContacts(number: String): Boolean {
        if (number.isBlank()) return true
        val uri = ContactsContract.PhoneLookup.CONTENT_FILTER_URI.buildUpon()
            .appendPath(number).build()
        contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup._ID), null, null, null)?.use { cursor ->
            return cursor.moveToFirst()
        }
        // Fail closed: if contacts cannot be queried, do not auto-answer an uncertain number.
        return true
    }

    private fun scheduleAutoAnswer(call: Call, deadline: Long) {
        lateinit var task: Runnable
        task = Runnable {
            if (call.state != Call.STATE_RINGING || records[call] == null) {
                autoAnswerTasks.remove(call)
                autoAnswerWakeLocks.remove(call)?.let { lock -> runCatching { if (lock.isHeld) lock.release() } }
                CallSessionStore.setAutoAnswerCountdown(0)
                return@Runnable
            }
            val remainingMs = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
            val remainingSeconds = ((remainingMs + 999L) / 1000L).toInt()
            CallSessionStore.setAutoAnswerCountdown(remainingSeconds)
            if (remainingMs == 0L) {
                autoAnswerTasks.remove(call)
                autoAnswerWakeLocks.remove(call)?.let { lock -> runCatching { if (lock.isHeld) lock.release() } }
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
        fullScreenShown.remove(call)
        val record = records.remove(call)
        val number = call.details.handle?.schemeSpecificPart.orEmpty()
        val displayName = call.details.callerDisplayName.orEmpty()
        if (record != null) {
            val duration = if (record.connectedAtElapsed > 0L)
                ((SystemClock.elapsedRealtime() - record.connectedAtElapsed) / 1000L).coerceAtLeast(0L)
            else 0L
            showCompletedCallNotification(number, displayName, duration, record.outcome)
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
                }.onFailure { error ->
                    android.util.Log.e("QunswerInCallService", "CALL_HISTORY_WRITE_FAILED", error)
                }
            }
        } else {
            getSystemService(NotificationManager::class.java).cancel(CALL_NOTIFICATION_ID)
        }
        val remainingCall = records.keys.firstOrNull()
        if (remainingCall != null) {
            CallSessionStore.publish(remainingCall)
            showCallNotification(remainingCall)
        } else {
            getSystemService(NotificationManager::class.java).cancel(CALL_NOTIFICATION_ID)
            if (CallSessionStore.activeCall.value.call === call) {
                CallSessionStore.publish(null)
                CallSessionStore.setConnectedAt(0L)
                CallSessionStore.setMutedState(false)
                CallSessionStore.setAutoAnswerCountdown(0)
            }
        }
    }

    private fun showCompletedCallNotification(number: String, displayName: String, durationSeconds: Long, outcome: String) {
        val manager = getSystemService(NotificationManager::class.java)
        val caller = displayName.takeIf { it.isNotBlank() } ?: number.ifBlank { "Unknown caller" }
        val method = when (outcome) {
            "auto_answered" -> "Auto-answered"
            "answered_manually", "answered" -> "Answered manually"
            "rejected" -> "Declined"
            else -> "Missed"
        }
        val title = if (outcome == "missed") "Missed call" else "Call ended"
        val details = "${number.ifBlank { caller }} · ${durationSeconds}s · $method"
        val openHistory = Intent(this, app.qunswer.mobile.MainActivity::class.java).apply {
            putExtra(app.qunswer.mobile.MainActivity.EXTRA_OPEN_HISTORY, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val contentIntent = PendingIntent.getActivity(
            this, COMPLETED_NOTIFICATION_ID, openHistory,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, CALL_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_call_notification)
            .setContentTitle("$title · $caller")
            .setContentText(details)
            .setStyle(NotificationCompat.BigTextStyle().bigText(details))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setOngoing(false)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentIntent)
            .build()
        runCatching { manager.notify(COMPLETED_NOTIFICATION_ID, notification) }
            .onFailure { error -> android.util.Log.e("QunswerInCallService", "CALL_SUMMARY_NOTIFICATION_FAILED", error) }
    }

    override fun onCallAudioStateChanged(audioState: android.telecom.CallAudioState) {
        super.onCallAudioStateChanged(audioState)
        CallSessionStore.setMutedState(audioState.isMuted)
    }

    override fun onDestroy() {
        autoAnswerTasks.values.forEach { task -> mainHandler.removeCallbacks(task) }
        autoAnswerTasks.clear()
        pendingAutoAnswerChecks.clear()
        autoAnswerWakeLocks.values.forEach { lock -> runCatching { if (lock.isHeld) lock.release() } }
        autoAnswerWakeLocks.clear()
        serviceJob.cancel()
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
                description = "Incoming call alerts and controls for Qunswer"
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun showCallNotification(call: Call) {
        val incoming = call.state == Call.STATE_RINGING
        val manager = getSystemService(NotificationManager::class.java)
        // Keep caller details outside runCatching so the fallback notification can use them too.
        val handle = call.details.handle?.schemeSpecificPart.orEmpty()
        val title = call.details.callerDisplayName?.takeIf { it.isNotBlank() }
            ?: handle.ifBlank { "Unknown caller" }
        runCatching {
            val screenIntent = Intent(this, IncomingCallActivity::class.java).apply {
                action = Intent.ACTION_MAIN
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val screenPendingIntent = PendingIntent.getActivity(
                this, CALL_NOTIFICATION_ID, screenIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            fun actionPendingIntent(action: String, requestCode: Int): PendingIntent = PendingIntent.getBroadcast(
                this,
                requestCode,
                Intent(this, CallActionReceiver::class.java).setAction(action),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val declineIntent = actionPendingIntent(CallActionReceiver.ACTION_DECLINE, CALL_NOTIFICATION_ID + 1)
            val answerIntent = actionPendingIntent(CallActionReceiver.ACTION_ANSWER, CALL_NOTIFICATION_ID + 2)
            val endIntent = actionPendingIntent(CallActionReceiver.ACTION_END, CALL_NOTIFICATION_ID + 3)
            val fullScreenAllowed = if (Build.VERSION.SDK_INT >= 34) {
                runCatching { manager.canUseFullScreenIntent() }.getOrDefault(false)
            } else true
            val builder = NotificationCompat.Builder(this, CALL_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_call_notification)
                .setContentTitle(if (incoming) "Incoming call · $title" else "Call in progress · $title")
                .setContentText(handle.ifBlank { "Unknown number" })
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setAutoCancel(false)
                .setContentIntent(screenPendingIntent)
                .setOnlyAlertOnce(true)
            if (incoming) {
                if (fullScreenAllowed && !fullScreenShown.contains(call)) builder.setFullScreenIntent(screenPendingIntent, true)
                val person = CompatPerson.Builder().setName(title).setImportant(true).build()
                if (Build.VERSION.SDK_INT >= 31) {
                    builder.setStyle(NotificationCompat.CallStyle.forIncomingCall(person, declineIntent, answerIntent))
                } else {
                    builder.setColorized(true)
                    builder.addAction(android.R.drawable.sym_action_call, "Answer", answerIntent)
                    builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Decline", declineIntent)
                }
            } else {
                val person = CompatPerson.Builder().setName(title).setImportant(true).build()
                if (Build.VERSION.SDK_INT >= 31) {
                    builder.setStyle(NotificationCompat.CallStyle.forOngoingCall(person, endIntent))
                } else {
                    builder.setColorized(true)
                    builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "End call", endIntent)
                }
            }
            manager.notify(CALL_NOTIFICATION_ID, builder.build())
            if (incoming && fullScreenAllowed) fullScreenShown.add(call)
        }.onFailure { error ->
            // Never let notification styling failure take down Telecom's bound InCallService.
            runCatching {
                val fallbackIntent = PendingIntent.getActivity(
                    this, CALL_NOTIFICATION_ID,
                    Intent(this, IncomingCallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val fallback = NotificationCompat.Builder(this, CALL_CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_call_notification)
                    .setContentTitle(if (incoming) "Incoming call · $title" else "Call in progress · $title")
                    .setContentText(handle.ifBlank { "Open Qunswer to manage this call" })
                    .setCategory(NotificationCompat.CATEGORY_CALL)
                    .setPriority(NotificationCompat.PRIORITY_MAX)
                    .setOngoing(true)
                    .setContentIntent(fallbackIntent)
                fun fallbackAction(action: String, requestCode: Int) = PendingIntent.getBroadcast(
                    this, requestCode, Intent(this, CallActionReceiver::class.java).setAction(action),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                if (incoming) {
                    fallback.addAction(android.R.drawable.sym_action_call, "Answer", fallbackAction(CallActionReceiver.ACTION_ANSWER, CALL_NOTIFICATION_ID + 2))
                    fallback.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Decline", fallbackAction(CallActionReceiver.ACTION_DECLINE, CALL_NOTIFICATION_ID + 1))
                    val fullScreenAllowed = Build.VERSION.SDK_INT < 34 || runCatching { manager.canUseFullScreenIntent() }.getOrDefault(false)
                    if (fullScreenAllowed) fallback.setFullScreenIntent(fallbackIntent, true)
                } else {
                    fallback.addAction(android.R.drawable.ic_menu_close_clear_cancel, "End call", fallbackAction(CallActionReceiver.ACTION_END, CALL_NOTIFICATION_ID + 3))
                }
                manager.notify(CALL_NOTIFICATION_ID, fallback.build())
            }
            android.util.Log.e("QunswerInCallService", "CALL_NOTIFICATION_FAILED", error)
        }
    }

    companion object {
        private const val CALL_CHANNEL_ID = "qunswer_calls_v4"
        private const val CALL_NOTIFICATION_ID = 7101
        private const val COMPLETED_NOTIFICATION_ID = 7102
        private const val EXTRA_SHOW_DIALPAD = "app.qunswer.mobile.SHOW_DIALPAD"
    }
}
