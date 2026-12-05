package app.qunswer.mobile

import android.os.Bundle
import android.os.SystemClock
import android.telecom.Call
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qunswer.mobile.telephony.CallSessionStore
import app.qunswer.mobile.data.SettingsStore
import kotlinx.coroutines.delay

private val QunswerCyan = Color(0xFF00B5D9)
private val QunswerAqua = Color(0xFF00FFFF)
private val QunswerBlack = Color(0xFF000000)

class IncomingCallActivity : ComponentActivity() {
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = android.graphics.Color.BLACK
        window.navigationBarColor = android.graphics.Color.BLACK
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.hide(android.view.WindowInsets.Type.statusBars() or android.view.WindowInsets.Type.navigationBars())
            window.insetsController?.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (
                android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                    android.view.View.SYSTEM_UI_FLAG_FULLSCREEN or
                    android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                )
        }
        setContent { IncomingCallScreen(onCallFinished = { finish() }) }
    }
}

@Composable
private fun IncomingCallScreen(onCallFinished: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val arabic by SettingsStore(context).arabicLanguage.collectAsState(initial = false)
    val callSnapshot by CallSessionStore.activeCall.collectAsState()
    val call = callSnapshot.call
    val muted by CallSessionStore.muted.collectAsState()
    val connectedAt by CallSessionStore.connectedAtElapsed.collectAsState()
    val autoAnswerSeconds by CallSessionStore.autoAnswerCountdown.collectAsState()
    val state = call?.state
    val incoming = state == Call.STATE_RINGING
    val active = state == Call.STATE_ACTIVE

    // Full-screen notification delivery and Telecom's state publication can race on cold start.
    // Do not finish on the first empty snapshot; wait briefly for onCallAdded() to publish the call.
    LaunchedEffect(callSnapshot.revision) {
        if (call == null) {
            delay(5000L)
            if (CallSessionStore.activeCall.value.call == null) onCallFinished()
        }
    }

    val elapsedSeconds by produceState(initialValue = 0L, call, connectedAt, active) {
        value = 0L
        while (active && connectedAt > 0L) {
            value = ((SystemClock.elapsedRealtime() - connectedAt) / 1000L).coerceAtLeast(0L)
            delay(1000L)
        }
    }

    val number = call?.details?.handle?.schemeSpecificPart.orEmpty()
    val caller = call?.details?.callerDisplayName?.takeIf { it.isNotBlank() } ?: number.ifBlank { if (arabic) "متصل غير معروف" else "Unknown caller" }

    CompositionLocalProvider(LocalLayoutDirection provides if (arabic) LayoutDirection.Rtl else LayoutDirection.Ltr) {
    MaterialTheme(colorScheme = darkColorScheme(primary = QunswerCyan, secondary = QunswerAqua, background = QunswerBlack)) {
        Surface(modifier = Modifier.fillMaxSize(), color = QunswerBlack) {
            Column(
                modifier = Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(Color(0xFF08232A), Color(0xFF030809), QunswerBlack))
                ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                    Text("QUNSWER", color = QunswerCyan, fontSize = 13.sp, letterSpacing = 5.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(54.dp))
                    Box(
                        modifier = Modifier.size(124.dp).background(
                            Brush.linearGradient(listOf(QunswerCyan, Color(0xFF12343D))), CircleShape
                        ),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(Modifier.size(116.dp).background(Color(0xFF071216), CircleShape), contentAlignment = Alignment.Center) {
                            Text(caller.take(1).uppercase(), color = QunswerAqua, fontSize = 48.sp, fontWeight = FontWeight.Light)
                        }
                    }
                    Spacer(Modifier.height(28.dp))
                    Text(caller, color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                    if (call == null) {
                        Spacer(Modifier.height(12.dp))
                        Text(if (arabic) "جارٍ تجهيز المكالمة الواردة…" else "Preparing incoming call…", color = Color.LightGray, fontSize = 14.sp)
                    }
                    if (caller != number && number.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(number, color = Color.LightGray, fontSize = 15.sp)
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        when {
                            incoming -> if (arabic) "مكالمة واردة" else "Incoming call"
                            active -> "${elapsedSeconds / 60}:${(elapsedSeconds % 60).toString().padStart(2, '0')}"
                            state == Call.STATE_DISCONNECTED || state == Call.STATE_DISCONNECTING -> if (arabic) "انتهت المكالمة" else "Call ended"
                            else -> if (arabic) "جارٍ الاتصال…" else "Connecting…"
                        },
                        color = if (incoming) QunswerAqua else Color.LightGray,
                        fontSize = if (active) 30.sp else 17.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (incoming && autoAnswerSeconds > 0) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            if (arabic) "سيتم الرد تلقائياً خلال ${autoAnswerSeconds} ثانية · اضغط رد للرد الآن" else "Auto-answer in ${autoAnswerSeconds}s · tap Answer to respond now",
                            color = Color(0xFF9CB7BE),
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                if (incoming) {
                    Row(
                        modifier = Modifier.fillMaxWidth().weight(0.55f),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CallAction(label = if (arabic) "رفض" else "Decline", color = Color(0xFFDB3D50), icon = { Icon(Icons.Default.CallEnd, null) }, onClick = CallSessionStore::reject)
                        CallAction(label = if (arabic) "رد" else "Answer", color = Color(0xFF18A66A), icon = { Icon(Icons.Default.Call, null) }, onClick = CallSessionStore::answer)
                    }
                } else if (active) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(0.55f), verticalArrangement = Arrangement.Center) {
                        Row(horizontalArrangement = Arrangement.spacedBy(34.dp), verticalAlignment = Alignment.CenterVertically) {
                            CallAction(
                                label = if (arabic) { if (muted) "إلغاء الكتم" else "كتم" } else if (muted) "Unmute" else "Mute",
                                color = if (muted) QunswerCyan else Color(0xFF263238),
                                icon = { Icon(if (muted) Icons.Default.MicOff else Icons.Default.Mic, null) },
                                onClick = CallSessionStore::toggleMute
                            )
                        }
                        Spacer(Modifier.height(38.dp))
                        CallAction(label = if (arabic) "إنهاء المكالمة" else "End call", color = Color(0xFFDB3D50), icon = { Icon(Icons.Default.CallEnd, null) }, onClick = CallSessionStore::disconnect)
                    }
                } else {
                    Spacer(Modifier.height(80.dp))
                }
                Spacer(Modifier.height(28.dp))
            }
        }
    }
    }
}

@Composable
private fun CallAction(label: String, color: Color, icon: @Composable () -> Unit, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(
            onClick = onClick,
            modifier = Modifier.size(84.dp).semantics { contentDescription = label },
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Color.White),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
        ) {
            icon()
        }
        Text(label, color = Color.White, fontSize = 13.sp)
    }
}
