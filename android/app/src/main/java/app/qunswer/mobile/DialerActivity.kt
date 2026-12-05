package app.qunswer.mobile

import android.Manifest
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.telecom.TelecomManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import app.qunswer.mobile.data.SettingsStore
import kotlinx.coroutines.launch

private val DialerCyan = Color(0xFF00B5D9)
private val DialerBlack = Color(0xFF000000)

class DialerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val initial = intent?.data?.schemeSpecificPart.orEmpty()
        setContent { DialerScreen(initial) }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }
}

@Composable
private fun DialerScreen(initialNumber: String) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val settings = remember { SettingsStore(context) }
    val arabic by settings.arabicLanguage.collectAsState(initial = false)
    val scope = rememberCoroutineScope()
    var number by remember { mutableStateOf(initialNumber) }
    var message by remember { mutableStateOf("") }
    fun placeCall() {
        runCatching {
            val telecom = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            telecom.placeCall(Uri.fromParts("tel", number.trim(), null), Bundle())
            message = "Calling…"
        }.onFailure { message = "Could not place call: ${it.message}" }
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) placeCall() else message = "Phone permission is required to place a call."
    }

    CompositionLocalProvider(LocalLayoutDirection provides if (arabic) LayoutDirection.Rtl else LayoutDirection.Ltr) {
    MaterialTheme(colorScheme = darkColorScheme(primary = DialerCyan, background = DialerBlack)) {
        Surface(modifier = Modifier.fillMaxSize(), color = DialerBlack) {
            Column(modifier = Modifier.fillMaxSize().padding(22.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (arabic) "Qunswer للاتصال" else "Qunswer dialer", color = Color.White, fontSize = 25.sp)
                    androidx.compose.material3.TextButton(onClick = { scope.launch { settings.setArabicLanguage(!arabic) } }) {
                        Text(if (arabic) "English" else "العربية", color = DialerCyan)
                    }
                }
                OutlinedTextField(
                    value = number,
                    onValueChange = { number = it.filter { ch -> ch.isDigit() || ch == '+' || ch == '*' || ch == '#' } },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(if (arabic) "رقم الهاتف" else "Phone number") },
                    singleLine = true,
                    shape = RoundedCornerShape(30.dp)
                )
                val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("*", "0", "#"))
                rows.forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                        row.forEach { digit ->
                            Button(
                                onClick = { number += digit },
                                modifier = Modifier.weight(1f).height(58.dp),
                                shape = RoundedCornerShape(30.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF17252A))
                            ) { Text(digit, color = Color.White, fontSize = 22.sp) }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { number = number.dropLast(1) }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(30.dp)) {
                        Text(if (arabic) "حذف" else "Delete")
                    }
                    Button(
                        onClick = {
                            if (number.isBlank()) message = "Enter a phone number first."
                            else permissionLauncher.launch(Manifest.permission.CALL_PHONE)
                        },
                        modifier = Modifier.weight(1.5f),
                        shape = RoundedCornerShape(30.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF18A66A), contentColor = Color.White)
                    ) {
                        androidx.compose.material3.Icon(Icons.Default.Call, null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (arabic) "اتصال" else "Call")
                    }
                }
                if (message.isNotBlank()) Text(if (arabic) message.replace("Enter a phone number first.", "أدخل رقم الهاتف أولاً.").replace("Phone permission is required to place a call.", "يلزم إذن الهاتف لإجراء المكالمة.") else message, color = DialerCyan)
            }
        }
    }
    }
}
