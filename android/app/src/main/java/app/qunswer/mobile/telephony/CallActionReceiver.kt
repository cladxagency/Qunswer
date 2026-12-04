package app.qunswer.mobile.telephony

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Handles the lock-screen call notification actions through Telecom's active call session. */
class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            ACTION_ANSWER -> CallSessionStore.answer()
            ACTION_DECLINE -> CallSessionStore.reject()
            ACTION_END -> CallSessionStore.disconnect()
        }
    }

    companion object {
        const val ACTION_ANSWER = "app.qunswer.mobile.action.ANSWER_CALL"
        const val ACTION_DECLINE = "app.qunswer.mobile.action.DECLINE_CALL"
        const val ACTION_END = "app.qunswer.mobile.action.END_CALL"
    }
}
