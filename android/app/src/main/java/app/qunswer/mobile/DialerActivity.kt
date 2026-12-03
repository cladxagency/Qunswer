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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.Alignment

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

    MaterialTheme(colorScheme = darkColorScheme(primary = DialerCyan, background = DialerBlack)) {
        Surface(modifier = Modifier.fillMaxSize(), color = DialerBlack) {
            Column(modifier = Modifier.fillMaxSize().padding(22.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Text("Qunswer dialer", color = Color.White, fontSize = 25.sp)
                OutlinedTextField(
                    value = number,
                    onValueChange = { number = it.filter { ch -> ch.isDigit() || ch == '+' || ch == '*' || ch == '#' } },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Phone number") },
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
                        Text("Delete")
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
                        Text("Call")
                    }
                }
                if (message.isNotBlank()) Text(message, color = DialerCyan)
            }
        }
    }
}
