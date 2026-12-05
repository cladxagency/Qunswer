package app.qunswer.mobile

import android.Manifest
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.app.role.RoleManager
import android.telecom.TelecomManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.app.NotificationManager
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qunswer.mobile.data.CallHistoryEntity
import app.qunswer.mobile.data.QunswerDatabase
import app.qunswer.mobile.data.SettingsStore
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

private val Cyan = Color(0xFF00B5D9)
private val Electric = Color(0xFF00FFFF)
private val Black = Color(0xFF000000)
private val Panel = Color(0xFF11191D)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { QunswerApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QunswerApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = remember { SettingsStore(context) }
    val db = remember { QunswerDatabase.get(context) }

    val enabled by settings.enabled.collectAsState(initial = false)
    val savedName by settings.profileName.collectAsState(initial = "")
    val savedCompany by settings.companyName.collectAsState(initial = "")
    val savedReply by settings.replyText.collectAsState(initial = "Thank you for calling. We will get back to you soon.")
    val audioPath by settings.audioPath.collectAsState(initial = "")
    val speechRate by settings.speechRate.collectAsState(initial = 1.0f)
    val audioMode by settings.audioMode.collectAsState(initial = audioPath.isNotBlank())
    val autoAnswerDelay by settings.autoAnswerDelaySeconds.collectAsState(initial = 10)
    val autoAnswerUnknownOnly by settings.autoAnswerUnknownOnly.collectAsState(initial = false)
    var speechRateDraft by remember(speechRate) { mutableFloatStateOf(speechRate) }
    var autoAnswerDelayDraft by remember(autoAnswerDelay) { mutableFloatStateOf(autoAnswerDelay.toFloat()) }

    var name by remember(savedName) { mutableStateOf(savedName) }
    var company by remember(savedCompany) { mutableStateOf(savedCompany) }
    var reply by remember(savedReply) { mutableStateOf(savedReply) }
    var recording by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var ttsReady by remember { mutableStateOf(false) }
    var speaking by remember { mutableStateOf(false) }
    var ttsError by remember { mutableStateOf("") }
    val ttsEngine = remember { mutableStateOf<TextToSpeech?>(null) }
    var notice by remember { mutableStateOf("Save your profile, then set Qunswer as the default phone app to manage SIM calls.") }
    var showSetupDialog by remember { mutableStateOf(false) }
    var showDeviceGuide by remember { mutableStateOf(false) }
    var notificationsAllowed by remember { mutableStateOf(Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) }
    var fullScreenAllowed by remember { mutableStateOf(Build.VERSION.SDK_INT < 34 || (context.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() == true)) }
    var contactsAllowed by remember { mutableStateOf(context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) }
    var isDefaultDialer by remember { mutableStateOf(isQunswerDefaultDialer(context)) }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(isDefaultDialer, notificationsAllowed, fullScreenAllowed) {
        if (!isDefaultDialer || !notificationsAllowed || !fullScreenAllowed) showSetupDialog = true
    }
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notificationsAllowed = Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                fullScreenAllowed = Build.VERSION.SDK_INT < 34 || (context.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() == true)
                contactsAllowed = context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
                isDefaultDialer = isQunswerDefaultDialer(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var saving by remember { mutableStateOf(false) }
    var pendingCallNumber by remember { mutableStateOf("") }
    val history by db.calls().observeAll().collectAsState(initial = emptyList())
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }

    val audioDir = remember { File(context.filesDir, "audio").apply { mkdirs() } }

    DisposableEffect(context) {
        val engine = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true
                ttsError = ""
            } else {
                ttsReady = false
                ttsError = "The device text-to-speech engine could not be initialized."
            }
        }
        ttsEngine.value = engine
        onDispose {
            runCatching { recorder?.stop() }
            runCatching { recorder?.release() }
            recorder = null
            runCatching { player?.stop() }
            runCatching { player?.release() }
            player = null
            runCatching { engine.stop(); engine.shutdown() }
            ttsEngine.value = null
            ttsReady = false
            speaking = false
        }
    }

    val voiceSequence = remember(ttsEngine.value, speechRate) {
        ttsEngine.value?.let { engine ->
            VoiceMessageSequence(
                engine = engine,
                onStarted = { speaking = true },
                onFinished = { speaking = false; notice = "Voice message preview completed." },
                onFailure = { message -> speaking = false; notice = message },
                speechRate = speechRate
            )
        }
    }
    val roleRequestLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        isDefaultDialer = isQunswerDefaultDialer(context)
        notice = if (isDefaultDialer) "Qunswer is now the default phone app." else "Default phone app selection was not completed."
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notice = if (granted) "Call notifications allowed." else "Notifications are disabled; incoming call alerts may be limited."
    }
    val contactsPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        contactsAllowed = granted
        if (granted) {
            scope.launch { settings.setAutoAnswerUnknownOnly(true) }
            notice = "Contacts access enabled. Unknown-number-only auto-answer is now active."
        } else {
            scope.launch { settings.setAutoAnswerUnknownOnly(false) }
            notice = "Contacts access denied. Unknown-number-only mode remains off."
        }
    }
    val directCallPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val numberToCall = pendingCallNumber
        pendingCallNumber = ""
        if (granted && numberToCall.isNotBlank()) {
            runCatching {
                (context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager)
                    .placeCall(Uri.fromParts("tel", numberToCall, null), Bundle())
            }.onFailure { notice = "Could not start call: ${it.message}" }
        } else if (!granted) notice = "Phone permission was not granted."
    }


    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                val displayName = context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                    val index = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (c.moveToFirst() && index >= 0) c.getString(index) else "voice-message"
                } ?: "voice-message"
                val safeName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val target = File(audioDir, "${System.currentTimeMillis()}_$safeName")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(target).use { output -> input.copyTo(output) }
                } ?: error("Cannot open selected audio file")
                scope.launch {
                    runCatching {
                        settings.setAudioPath(target.absolutePath)
                        settings.setAudioMode(true)
                        check(settings.audioPath.first() == target.absolutePath) { "The selected audio path could not be saved." }
                    }.onSuccess { notice = "Audio imported and saved in private app storage." }
                        .onFailure { notice = "Audio imported but could not be saved: ${it.message}" }
                }
            }.onFailure { notice = "Audio import failed: ${it.message}" }
        }
    }

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            runCatching {
                val output = File(audioDir, "Qunswer-recording-${System.currentTimeMillis()}.m4a")
                val r = createMediaRecorder(context)
                r.setAudioSource(MediaRecorder.AudioSource.MIC)
                r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                r.setAudioEncodingBitRate(128000)
                r.setAudioSamplingRate(44100)
                r.setOutputFile(output.absolutePath)
                r.prepare()
                r.start()
                recorder = r
                recording = true
                scope.launch {
                    runCatching {
                        settings.setAudioPath(output.absolutePath)
                        check(settings.audioPath.first() == output.absolutePath) { "Recording path could not be saved." }
                    }.onFailure { notice = "Recording is active, but its path could not be saved: ${it.message}" }
                }
                notice = "Recording started. Keep Qunswer open while recording."
            }.onFailure { recording = false; notice = "Could not start recording: ${it.message}" }
        } else notice = "Microphone permission was not granted."
    }

    val exportBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val history = db.calls().all()
                    val json = JSONObject().apply {
                        put("format", "qunswer-backup-v1")
                        put("createdAt", System.currentTimeMillis())
                        put("profileName", savedName)
                        put("companyName", savedCompany)
                        put("replyText", savedReply)
                        put("automationEnabled", enabled)
                        put("speechRate", speechRate)
                        put("audioMode", audioMode)
                        put("autoAnswerDelaySeconds", autoAnswerDelay)
                        put("autoAnswerUnknownOnly", autoAnswerUnknownOnly)
                        put("audioFileName", if (audioPath.isBlank()) "" else File(audioPath).name)
                        put("calls", JSONArray().apply {
                            history.forEach { item ->
                                put(JSONObject().apply {
                                    put("phoneNumber", item.phoneNumber)
                                    put("displayName", item.displayName)
                                    put("startedAt", item.startedAt)
                                    put("durationSeconds", item.durationSeconds)
                                    put("outcome", item.outcome)
                                    put("audioFileName", item.audioFileName)
                                    put("whatsappState", item.whatsappState)
                                })
                            }
                        })
                    }.toString(2)
                    context.contentResolver.openOutputStream(uri)?.use { raw ->
                        ZipOutputStream(raw).use { zip ->
                            zip.putNextEntry(ZipEntry("backup.json"))
                            zip.write(json.toByteArray())
                            zip.closeEntry()
                            if (audioPath.isNotBlank()) {
                                val audio = File(audioPath)
                                if (audio.exists()) {
                                    zip.putNextEntry(ZipEntry("audio/${audio.name}"))
                                    audio.inputStream().use { it.copyTo(zip) }
                                    zip.closeEntry()
                                }
                            }
                        }
                    } ?: error("Could not create backup file")
                    notice = "Backup exported successfully."
                }.onFailure { notice = "Export failed: ${it.message}" }
            }
        }
    }

    val importBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    var backupJson = ""
                    context.contentResolver.openInputStream(uri)?.use { raw ->
                        ZipInputStream(raw).use { zip ->
                            var entry = zip.nextEntry
                            while (entry != null) {
                                if (entry.name == "backup.json") {
                                    backupJson = zip.readBytes().toString(Charsets.UTF_8)
                                } else if (entry.name.startsWith("audio/") && !entry.isDirectory) {
                                    val target = File(audioDir, File(entry.name).name)
                                    FileOutputStream(target).use { zip.copyTo(it) }
                                }
                                zip.closeEntry()
                                entry = zip.nextEntry
                            }
                        }
                    } ?: error("Cannot read backup")
                    val obj = JSONObject(backupJson)
                    require(obj.optString("format") == "qunswer-backup-v1") { "Unsupported backup format" }
                    settings.setProfileName(obj.optString("profileName"))
                    settings.setCompanyName(obj.optString("companyName"))
                    settings.setReplyText(obj.optString("replyText"))
                    settings.setSpeechRate(obj.optDouble("speechRate", 1.0).toFloat().coerceIn(0.5f, 2.0f))
                    settings.setAutoAnswerDelaySeconds(obj.optInt("autoAnswerDelaySeconds", 10).coerceIn(3, 60))
                    settings.setAutoAnswerUnknownOnly(obj.optBoolean("autoAnswerUnknownOnly", false))
                    val audioName = obj.optString("audioFileName")
                    settings.setAudioMode(obj.optBoolean("audioMode", audioName.isNotBlank()))
                    settings.setEnabled(false) // Safety: imported backup never turns automation on.
                    if (audioName.isNotBlank()) {
                        val restored = File(audioDir, File(audioName).name)
                        if (restored.exists()) settings.setAudioPath(restored.absolutePath)
                    }
                    db.calls().clear()
                    val calls = obj.optJSONArray("calls") ?: JSONArray()
                    for (i in 0 until calls.length()) {
                        val c = calls.getJSONObject(i)
                        db.calls().insert(CallHistoryEntity(
                            phoneNumber = c.optString("phoneNumber"),
                            displayName = c.optString("displayName"),
                            startedAt = c.optLong("startedAt"),
                            durationSeconds = c.optLong("durationSeconds"),
                            outcome = c.optString("outcome"),
                            audioFileName = c.optString("audioFileName"),
                            whatsappState = c.optString("whatsappState")
                        ))
                    }
                    notice = "Backup imported. Automation remains OFF for safety."
                }.onFailure { notice = "Import failed: ${it.message}" }
            }
        }
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Cyan, secondary = Electric, background = Black,
            surface = Panel, onPrimary = Black, onBackground = Color.White,
            onSurface = Color.White
        )
    ) {
        Scaffold(containerColor = Black, topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Qunswer", fontWeight = FontWeight.Bold, color = Color.White)
                        Text("CALL ASSISTANT", fontSize = 10.sp, color = Cyan, letterSpacing = 2.sp)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Black)
            )
        }) { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Surface(shape = RoundedCornerShape(30.dp), color = Panel, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(if (enabled) "AUTOMATION PREFERENCE ON" else "AUTOMATION PREFERENCE OFF",
                            color = if (enabled) Electric else Color.LightGray, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(12.dp))
                        Switch(
                            checked = enabled,
                            onCheckedChange = { value ->
                                scope.launch {
                                    runCatching {
                                        settings.setEnabled(value)
                                        check(settings.enabled.first() == value) { "The saved setting could not be verified." }
                                    }.onSuccess {
                                        notice = if (value) "Automation ON: incoming calls wait ${autoAnswerDelay} seconds for your manual answer, then Qunswer answers if the call is still ringing." else "Automation OFF: incoming calls will not be auto-answered."
                                    }.onFailure { notice = "Could not save automation setting: ${it.message}" }
                                }
                            },
                            thumbContent = { Icon(if (enabled) Icons.Default.Check else Icons.Default.Pause, null) }
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(if (enabled) "ON" else "OFF", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                        Text("When ON, Qunswer waits ${autoAnswerDelay} seconds for a manual answer. If the call is still ringing at the end of the countdown, it answers automatically. When OFF, auto-answer is disabled.",
                            color = Color.Gray, fontSize = 11.sp)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Auto-answer delay", color = Color.White, fontWeight = FontWeight.Medium)
                            Text("${autoAnswerDelayDraft.toInt()} sec", color = Electric, fontWeight = FontWeight.Bold)
                        }
                        Slider(
                            value = autoAnswerDelayDraft,
                            onValueChange = { autoAnswerDelayDraft = it },
                            onValueChangeFinished = { scope.launch { settings.setAutoAnswerDelaySeconds(autoAnswerDelayDraft.toInt().coerceIn(3, 60)) } },
                            valueRange = 3f..60f,
                            steps = 56,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("3 sec", color = Color.Gray, fontSize = 10.sp)
                            Text("60 sec", color = Color.Gray, fontSize = 10.sp)
                        }
                        HorizontalDivider(color = Color.DarkGray)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Auto-answer unknown numbers only", color = Color.White, fontWeight = FontWeight.Medium)
                                Text("When enabled, saved contacts are not auto-answered. Contacts permission is required.", color = Color.Gray, fontSize = 11.sp)
                            }
                            Switch(checked = autoAnswerUnknownOnly, onCheckedChange = { value ->
                                if (value && !contactsAllowed) contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
                                else scope.launch { settings.setAutoAnswerUnknownOnly(value); notice = if (value) "Unknown numbers only mode enabled." else "All incoming calls mode enabled." }
                            })
                        }
                        if (autoAnswerUnknownOnly && !contactsAllowed) {
                            TextButton(onClick = { contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS) }) { Text("Allow contacts access", color = Electric) }
                        }
                    }
                }

                Surface(color = Panel, shape = RoundedCornerShape(30.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("PHONE APP INTEGRATION", color = Electric, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text(if (isDefaultDialer) "Qunswer is your default phone app" else "Set Qunswer as your default phone app", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("This enables Android Telecom to deliver SIM calls to Qunswer's incoming-call screen. Android still controls emergency calls.", color = Color.Gray, fontSize = 11.sp)
                        Button(onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                val manager = context.getSystemService(RoleManager::class.java)
                                if (manager != null && manager.isRoleAvailable(RoleManager.ROLE_DIALER)) {
                                    roleRequestLauncher.launch(manager.createRequestRoleIntent(RoleManager.ROLE_DIALER))
                                } else notice = "The default dialer role is not available on this device."
                            } else {
                                @Suppress("DEPRECATION")
                                val changeDefault = Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER).putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, context.packageName)
                                roleRequestLauncher.launch(changeDefault)
                            }
                        }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(30.dp), colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Black)) {
                            Text(if (isDefaultDialer) "Check default phone app" else "Set as default phone app", fontWeight = FontWeight.Bold)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else notice = "Call notification permission is already granted."
                            }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(30.dp)) { Text("Call alerts") }
                            OutlinedButton(onClick = {
                                if (Build.VERSION.SDK_INT >= 34) {
                                    val manager = context.getSystemService(NotificationManager::class.java)
                                    if (manager != null && !manager.canUseFullScreenIntent()) {
                                        context.startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).setData(Uri.parse("package:${context.packageName}")))
                                    } else notice = "Full-screen call alerts are allowed."
                                } else notice = "Full-screen call alerts are controlled by Android notification settings on this version."
                            }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(30.dp)) { Text("Full-screen alerts") }
                        }
                        Text("Call screen: ${if (notificationsAllowed) "notifications allowed" else "notifications blocked"} · ${if (fullScreenAllowed) "full-screen allowed" else "full-screen access needed"}", color = if (notificationsAllowed && fullScreenAllowed) Electric else Color(0xFFFFC36B), fontSize = 11.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(onClick = {
                                if (contactsAllowed) notice = "Contacts permission is already allowed."
                                else contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
                            }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(30.dp)) { Text(if (contactsAllowed) "Contacts allowed" else "Allow contacts") }
                            OutlinedButton(onClick = {
                                if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(context)) {
                                    context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
                                } else notice = "Appear-on-top special access is enabled. Qunswer uses its full-screen call notification for incoming calls."
                            }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(30.dp)) { Text("Appear on top") }
                        }
                        OutlinedButton(onClick = { showSetupDialog = true }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(30.dp)) {
                            Icon(Icons.Default.Tune, null); Spacer(Modifier.width(6.dp)); Text("Check call setup")
                        }
                        OutlinedButton(onClick = { showDeviceGuide = true }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(30.dp)) {
                            Icon(Icons.Default.SettingsSuggest, null); Spacer(Modifier.width(6.dp)); Text("Device background compatibility")
                        }
                        OutlinedButton(onClick = { context.startActivity(Intent(context, DialerActivity::class.java)) }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(30.dp)) {
                            Icon(Icons.Default.Dialpad, null); Spacer(Modifier.width(6.dp)); Text("Open dial pad")
                        }
                    }
                }

                SectionTitle("USER PROFILE")
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Your name") }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(30.dp), singleLine = true)
                OutlinedTextField(value = company, onValueChange = { company = it }, label = { Text("Company name") }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(30.dp), singleLine = true)
                Button(onClick = {
                    scope.launch {
                        saving = true
                        try {
                            runCatching {
                                settings.saveProfile(name.trim(), company.trim(), reply.trim())
                                val storedName = settings.profileName.first()
                                val storedCompany = settings.companyName.first()
                                val storedReply = settings.replyText.first()
                                check(storedName == name.trim() && storedCompany == company.trim() && storedReply == reply.trim()) {
                                    "Saved values could not be verified."
                                }
                                notice = "Profile and reply message saved and verified on this device."
                            }.onFailure { error ->
                                notice = "Save failed: ${error.message ?: "Unknown storage error"}"
                            }
                        } finally {
                            saving = false
                        }
                    }
                }, enabled = !saving, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(30.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Black)) {
                    Text(if (saving) "Saving…" else "Save profile", fontWeight = FontWeight.Bold)
                }

                SectionTitle("VOICE MESSAGE")
                OutlinedTextField(value = reply, onValueChange = { reply = it }, label = { Text("Text message (saved locally)") }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(30.dp), minLines = 3)
                Surface(color = Panel, shape = RoundedCornerShape(30.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("VOICE MESSAGE PREVIEW", color = Electric, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text(
                            if (audioMode) "Audio mode: the selected recording plays by itself. No spoken greeting or text is added."
                            else if (Regex("[\\u0600-\\u06FF]").containsMatchIn(reply)) "Arabic text mode: Egyptian Arabic greeting and sign-off with the message in Arabic (Egypt)."
                            else "Text mode: Welcome I'm {name} from {company} Company, then your message, then Bye bye.",
                            color = Color.Gray, fontSize = 11.sp
                        )
                        if (!audioMode) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                Text("Speech speed", color = Color.White, fontWeight = FontWeight.Medium)
                                Text("${String.format(Locale.US, "%.2f", speechRateDraft)}×", color = Electric, fontWeight = FontWeight.Bold)
                            }
                            Slider(
                                value = speechRateDraft,
                                onValueChange = { value -> speechRateDraft = value },
                                onValueChangeFinished = { scope.launch { settings.setSpeechRate(speechRateDraft) } },
                                valueRange = 0.5f..2.0f,
                                steps = 14,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Slower", color = Color.Gray, fontSize = 10.sp)
                                Text("Faster", color = Color.Gray, fontSize = 10.sp)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Button(onClick = {
                                runCatching {
                                    if (audioMode) {
                                        require(audioPath.isNotBlank()) { "Select or record an audio file first, or switch to text mode." }
                                        val audio = File(audioPath)
                                        require(audio.exists() && audio.isFile) { "The selected audio file is missing. Import or record it again." }
                                        voiceSequence?.stop()
                                        speaking = false
                                        player?.release()
                                        player = MediaPlayer().apply {
                                            setDataSource(audio.absolutePath)
                                            setOnCompletionListener {
                                                playing = false
                                                it.release()
                                                player = null
                                                notice = "Audio preview completed."
                                            }
                                            prepare()
                                            start()
                                        }
                                        playing = true
                                        notice = "Playing the selected audio only. No text is added."
                                    } else {
                                        val sequence = voiceSequence ?: error("Speech engine is not ready yet.")
                                        speaking = true
                                        sequence.speak(name, company, reply)
                                        notice = "Playing the greeting, your message, and the sign-off on this phone."
                                    }
                                }.onFailure { speaking = false; playing = false; notice = "Preview failed: ${it.message}" }
                            }, enabled = !speaking && !playing && (if (audioMode) audioPath.isNotBlank() else (ttsReady && reply.isNotBlank() && name.isNotBlank() && company.isNotBlank())), shape = RoundedCornerShape(30.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Black)) {
                                Icon(if (audioMode) Icons.Default.PlayArrow else Icons.Default.RecordVoiceOver, null)
                                Spacer(Modifier.width(6.dp)); Text("Preview message")
                            }
                            OutlinedButton(onClick = {
                                voiceSequence?.stop()
                                ttsEngine.value?.stop()
                                player?.let { runCatching { it.stop() }; it.release() }
                                player = null
                                playing = false
                                speaking = false
                                notice = "Preview stopped."
                            }, enabled = speaking || playing, shape = RoundedCornerShape(30.dp)) {
                                Icon(Icons.Default.Stop, null); Text("Stop")
                            }
                        }
                        Text(if (ttsReady) "Arabic text uses the best installed Arabic (Egypt) voice; a female voice is selected when the engine exposes one. English and other text use the English voice." else ttsError.ifBlank { "Preparing the phone's speech engine…" }, color = Color.Gray, fontSize = 11.sp)
                        Surface(color = Color(0xFF0B1215), shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("TTS VOICE LIBRARIES", color = Electric, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                                Text("Install or manage language voices supplied by Google Speech Services, Samsung TTS, or another engine available on this phone. Qunswer cannot silently download proprietary voice packs.", color = Color.Gray, fontSize = 11.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { runCatching { context.startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)) }.onFailure { notice = "TTS data installer is unavailable." } }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(30.dp)) { Text("Install voices") }
                                    OutlinedButton(onClick = { runCatching { context.startActivity(Intent("com.android.settings.TTS_SETTINGS")) }.onFailure { notice = "TTS settings are unavailable on this device." } }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(30.dp)) { Text("TTS settings") }
                                }
                            }
                        }
                        HorizontalDivider(color = Color.DarkGray)
                        Text(if (audioPath.isBlank()) "No recording selected — text mode is active" else "Selected audio: ${File(audioPath).name}", color = Color.White, fontWeight = FontWeight.Medium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(onClick = { audioPicker.launch(arrayOf("audio/*")) }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(30.dp)) {
                                Icon(Icons.Default.UploadFile, null); Spacer(Modifier.width(5.dp)); Text("Import")
                            }
                            OutlinedButton(onClick = { micPermission.launch(Manifest.permission.RECORD_AUDIO) }, enabled = !recording, modifier = Modifier.weight(1f), shape = RoundedCornerShape(30.dp)) {
                                Icon(Icons.Default.Mic, null); Spacer(Modifier.width(5.dp)); Text("Record")
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(onClick = {
                                if (recording) {
                                    val finalized = runCatching { recorder?.stop() }.isSuccess
                                    runCatching { recorder?.release() }
                                    recorder = null
                                    recording = false
                                    if (finalized) {
                                        scope.launch { settings.setAudioMode(true) }
                                        notice = "Recording saved and selected. Audio mode is active."
                                    } else {
                                        scope.launch { settings.setAudioMode(false) }
                                        notice = "Recording could not be finalized. Record a new message."
                                    }
                                }
                            }, enabled = recording, modifier = Modifier.weight(1f), shape = RoundedCornerShape(30.dp)) {
                                Icon(Icons.Default.Stop, null); Spacer(Modifier.width(5.dp)); Text("Finish")
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Switch(checked = audioMode, enabled = !recording && (audioPath.isNotBlank() || !audioMode), onCheckedChange = { value ->
                                    if (value && (audioPath.isBlank() || !File(audioPath).exists())) {
                                        audioPicker.launch(arrayOf("audio/*"))
                                    } else scope.launch { settings.setAudioMode(value); notice = if (value) "Uploaded/recorded audio selected." else "Custom text selected." }
                                })
                                Text(if (audioMode) "Audio" else "Text", color = Color.Gray, fontSize = 10.sp)
                            }
                            IconButton(onClick = {
                                runCatching {
                                    require(audioPath.isNotBlank()) { "Select or record an audio file first." }
                                    val audio = File(audioPath)
                                    require(audio.exists() && audio.isFile) { "The selected audio file is missing." }
                                    player?.release()
                                    player = MediaPlayer().apply {
                                        setDataSource(audio.absolutePath)
                                        setOnCompletionListener { playing = false; it.release(); player = null; notice = "Audio preview completed." }
                                        prepare(); start()
                                    }
                                    playing = true
                                }.onFailure { notice = "Audio preview failed: ${it.message}" }
                            }, enabled = !recording && !playing && audioPath.isNotBlank()) {
                                Icon(Icons.Default.Headphones, contentDescription = "Preview selected recording", tint = Electric)
                            }
                        }
                        if (audioPath.isNotBlank()) {
                            Text("Saved recording: ${File(audioPath).name}", color = Color.Gray, fontSize = 11.sp)
                        }
                    }
                }

                SectionTitle("DATA & BACKUP")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { exportBackup.launch("Qunswer-backup.zip") }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(30.dp)) {
                        Icon(Icons.Default.FileDownload, null); Text("Export")
                    }
                    OutlinedButton(onClick = { importBackup.launch(arrayOf("application/zip", "application/octet-stream")) }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(30.dp)) {
                        Icon(Icons.Default.FileUpload, null); Text("Import")
                    }
                }
                SectionTitle("CALL HISTORY")
                Surface(color = Panel, shape = RoundedCornerShape(30.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (history.isEmpty()) {
                            Text("No app call records yet", color = Color.White, fontWeight = FontWeight.SemiBold)
                            Text("Calls handled by Qunswer will appear here after they end.", color = Color.Gray, fontSize = 12.sp)
                        } else {
                            history.take(10).forEach { item ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Column(Modifier.weight(1f)) {
                                        Text(item.displayName.ifBlank { item.phoneNumber }, color = Color.White, fontWeight = FontWeight.SemiBold)
                                        Text("${item.outcome} · ${item.durationSeconds}s", color = Color.Gray, fontSize = 11.sp)
                                        Text(item.phoneNumber, color = Color.Gray, fontSize = 10.sp)
                                        Text(java.text.DateFormat.getDateTimeInstance().format(java.util.Date(item.startedAt)), color = Cyan, fontSize = 10.sp)
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(onClick = {
                                            val number = item.phoneNumber.trim()
                                            if (number.isBlank()) notice = "No phone number is available for this record."
                                            else {
                                                pendingCallNumber = number
                                                if (context.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
                                                    runCatching { (context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager).placeCall(Uri.fromParts("tel", number, null), Bundle()) }
                                                        .onFailure { notice = "Could not start call: ${it.message}" }
                                                } else directCallPermissionLauncher.launch(Manifest.permission.CALL_PHONE)
                                            }
                                        }, enabled = item.phoneNumber.isNotBlank()) {
                                            Icon(Icons.Default.Call, contentDescription = "Call ${item.phoneNumber}", tint = Electric)
                                        }
                                        IconButton(onClick = {
                                            val digits = normalizeWhatsAppNumber(item.phoneNumber)
                                            if (digits == null) notice = "This phone number is not valid for WhatsApp. Use an international number with country code."
                                            else runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$digits"))) }
                                                .onFailure { notice = "Could not open WhatsApp: ${it.message}" }
                                        }, enabled = item.phoneNumber.isNotBlank()) {
                                            Icon(Icons.Default.Chat, contentDescription = "Open WhatsApp chat for ${item.phoneNumber}", tint = Cyan)
                                        }
                                    }
                                }
                                HorizontalDivider(color = Color.DarkGray)
                            }
                        }
                    }
                }
                SectionTitle("CALL AUTOMATION")
                Surface(color = Panel, shape = RoundedCornerShape(30.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("SIM calls: incoming call screen and manual controls", color = Electric, fontWeight = FontWeight.Bold)
                        Text("Qunswer can answer, reject, mute and time SIM calls when selected as the default phone app. It does not inject local audio into a SIM call.", color = Color.LightGray, fontSize = 12.sp)
                        Text("PBX/SIP announcement: provider setup required", color = Electric, fontWeight = FontWeight.Bold)
                        Text("Caller-audible greeting, recording playback and automatic hang-up will run through the PBX call flow after the SIP provider and business number are configured.", color = Color.LightGray, fontSize = 12.sp)
                    }
                }
                Text(notice, color = Cyan, fontSize = 12.sp)
                Spacer(Modifier.height(20.dp))
            }
        }
    }

    if (showSetupDialog) {
        AlertDialog(
            onDismissRequest = { showSetupDialog = false },
            containerColor = Panel,
            title = { Text("Incoming call setup", color = Color.White) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SetupStatus("Default phone app", isDefaultDialer)
                    SetupStatus("Notifications", notificationsAllowed)
                    SetupStatus("Full-screen call alerts", fullScreenAllowed)
                    Text("Android requires these system approvals to show Qunswer over the lock screen. Some approvals must be enabled in Android settings; the app cannot grant them silently. Manufacturer battery controls may also need an optional adjustment.", color = Color.LightGray, fontSize = 12.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showSetupDialog = false
                    when {
                        !isDefaultDialer -> {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                context.getSystemService(RoleManager::class.java)?.let { role -> roleRequestLauncher.launch(role.createRequestRoleIntent(RoleManager.ROLE_DIALER)) }
                            } else {
                                @Suppress("DEPRECATION")
                                roleRequestLauncher.launch(Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER).putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, context.packageName))
                            }
                        }
                        Build.VERSION.SDK_INT >= 33 && !notificationsAllowed -> notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        Build.VERSION.SDK_INT >= 34 && !fullScreenAllowed -> context.startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).setData(Uri.parse("package:${context.packageName}")))
                        else -> notice = "Call setup approvals are complete. Keep Qunswer selected as the default phone app."
                    }
                }) { Text("Continue", color = Electric) }
            },
            dismissButton = { TextButton(onClick = { showSetupDialog = false }) { Text("Close", color = Color.LightGray) } }
        )
    }

    if (showDeviceGuide) {
        val manufacturer = (Build.MANUFACTURER.ifBlank { Build.BRAND }).replaceFirstChar { it.uppercase() }
        val advice = when (Build.MANUFACTURER.lowercase(Locale.ROOT)) {
            "samsung" -> "Samsung: Settings → Apps → Qunswer → Battery → Unrestricted. Also check Sleeping apps and ensure Qunswer is not placed in Deep sleeping apps."
            "xiaomi", "redmi", "poco" -> "Xiaomi/Redmi/POCO: App info → Battery saver → No restrictions. If available, enable Autostart for Qunswer and lock it in Recents."
            "oppo", "realme", "oneplus" -> "OPPO/realme/OnePlus: App battery management → Allow background activity / Auto launch. Menu names vary by OS version."
            "vivo", "iqoo" -> "vivo/iQOO: Battery → Background power consumption management → allow Qunswer; enable Auto-start if the option exists."
            "huawei", "honor" -> "Huawei/HONOR: App launch / App launch management → Manage manually → enable Auto-launch, Secondary launch and Run in background."
            "google" -> "Google Pixel: App info → App battery usage → Allow background usage. Keep unrestricted battery access only if Android's call UI is still suppressed."
            "sony" -> "Sony: Settings → Apps → Qunswer → App battery usage; allow background activity and confirm battery optimization is not restricting it."
            "nokia", "hmd global" -> "Nokia/HMD: Battery settings → Battery optimization → Qunswer → Don't optimize, if available."
            else -> "Open Qunswer App info → Battery. Allow background activity and select Unrestricted / No restrictions if the manufacturer provides that option."
        }
        AlertDialog(
            onDismissRequest = { showDeviceGuide = false },
            containerColor = Panel,
            title = { Text("${manufacturer} background compatibility", color = Color.White) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(advice, color = Color.LightGray, fontSize = 13.sp)
                    Text("These are optional manufacturer settings, not Android permissions. Qunswer cannot change them silently. Do not disable system security features or grant unrelated permissions.", color = Color.Gray, fontSize = 11.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showDeviceGuide = false
                    runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))) }
                        .onFailure { notice = "Could not open app settings: ${it.message}" }
                }) { Text("Open app settings", color = Electric) }
            },
            dismissButton = {
                TextButton(onClick = {
                    showDeviceGuide = false
                    runCatching { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                        .onFailure { notice = "Battery optimization settings are not available on this device." }
                }) { Text("Battery settings", color = Color.LightGray) }
            }
        )
    }
}

@Composable
private fun SetupStatus(label: String, ready: Boolean) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, fontSize = 13.sp)
        Text(if (ready) "Ready" else "Action needed", color = if (ready) Electric else Color(0xFFFFC36B), fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

private fun isQunswerDefaultDialer(context: android.content.Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_DIALER) == true
    } else {
        @Suppress("DEPRECATION")
        (context.getSystemService(android.content.Context.TELECOM_SERVICE) as? TelecomManager)?.defaultDialerPackage == context.packageName
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, color = Cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
}

@Suppress("DEPRECATION")
private fun normalizeWhatsAppNumber(raw: String): String? {
    var digits = raw.filter { it.isDigit() }
    if (digits.startsWith("00")) digits = digits.drop(2)
    // Egyptian local mobile numbers are normalized to the international 20 country code.
    if (digits.length == 11 && digits.startsWith("01")) digits = "20" + digits.drop(1)
    return digits.takeIf { it.length in 8..15 }
}

private fun createMediaRecorder(context: android.content.Context): MediaRecorder =
    if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
