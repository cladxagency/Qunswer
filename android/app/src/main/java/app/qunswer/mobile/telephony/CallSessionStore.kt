package app.qunswer.mobile.telephony

import android.telecom.Call
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Process-local bridge between Telecom's InCallService and the full-screen call UI. */
data class ActiveCallSnapshot(val call: Call?, val revision: Long)

object CallSessionStore {
    private val _activeCall = MutableStateFlow(ActiveCallSnapshot(null, 0L))
    val activeCall = _activeCall.asStateFlow()

    private val _muted = MutableStateFlow(false)
    val muted = _muted.asStateFlow()

    private val _connectedAtElapsed = MutableStateFlow(0L)
    val connectedAtElapsed = _connectedAtElapsed.asStateFlow()

    private val _autoAnswerCountdown = MutableStateFlow(0)
    val autoAnswerCountdown = _autoAnswerCountdown.asStateFlow()

    @Volatile private var service: QunswerInCallService? = null

    internal fun attach(owner: QunswerInCallService) { service = owner }
    internal fun detach(owner: QunswerInCallService) {
        if (service === owner) service = null
    }
    internal fun publish(call: Call?) {
        _activeCall.value = ActiveCallSnapshot(call, _activeCall.value.revision + 1L)
    }
    internal fun setConnectedAt(value: Long) { _connectedAtElapsed.value = value }
    internal fun setMutedState(value: Boolean) { _muted.value = value }
    internal fun setAutoAnswerCountdown(value: Int) { _autoAnswerCountdown.value = value.coerceAtLeast(0) }

    fun answer() {
        val call = _activeCall.value.call ?: return
        service?.answerManually(call) ?: call.answer(0)
    }
    fun reject() {
        val call = _activeCall.value.call ?: return
        service?.cancelAutoAnswer(call)
        service?.markRejected(call)
        call.reject(false, null)
    }
    fun disconnect() { _activeCall.value.call?.disconnect() }
    fun toggleMute() {
        val next = !_muted.value
        service?.setMuted(next)
        _muted.value = next
    }
}
