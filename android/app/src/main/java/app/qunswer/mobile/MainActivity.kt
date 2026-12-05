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
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.Text as MaterialText
import androidx.compose.runtime.*
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.qunswer.mobile.data.CallHistoryEntity
import app.qunswer.mobile.data.QunswerDatabase
import app.qunswer.mobile.data.SettingsStore
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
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
private val LocalQunswerArabic = staticCompositionLocalOf { false }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { QunswerApp() }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        setContent { QunswerApp() }
    }
    companion object { const val EXTRA_OPEN_HISTORY = "app.qunswer.mobile.OPEN_HISTORY" }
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
    val isArabic by settings.arabicLanguage.collectAsState(initial = false)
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
    val mainScrollState = rememberScrollState()
    val historyBringIntoViewRequester = remember { BringIntoViewRequester() }
    LaunchedEffect(Unit) {
        val activity = context as? MainActivity
        if (activity?.intent?.getBooleanExtra(MainActivity.EXTRA_OPEN_HISTORY, false) == true) {
            delay(350L)
            historyBringIntoViewRequester.bringIntoView()
            activity.intent.removeExtra(MainActivity.EXTRA_OPEN_HISTORY)
        }
    }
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
                        put("arabicLanguage", isArabic)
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
                    settings.setArabicLanguage(obj.optBoolean("arabicLanguage", false))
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

    CompositionLocalProvider(
        LocalQunswerArabic provides isArabic,
        LocalLayoutDirection provides if (isArabic) LayoutDirection.Rtl else LayoutDirection.Ltr
    ) {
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
                        QText("Qunswer", fontWeight = FontWeight.Bold, color = Color.White)
                        QText("CALL ASSISTANT", fontSize = 10.sp, color = Cyan, letterSpacing = 2.sp)
                    }
                },
                actions = {
                    TextButton(onClick = { scope.launch { settings.setArabicLanguage(!isArabic); notice = if (!isArabic) "تم تفعيل اللغة العربية" else "English language enabled" } }) {
                        QText(if (isArabic) "English" else "العربية", color = Electric, fontWeight = FontWeight.Bold)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Black)
            )
        }) { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding).verticalScroll(mainScrollState).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Surface(shape = RoundedCornerShape(30.dp), color = Panel, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        QText(if (enabled) "AUTOMATION PREFERENCE ON" else "AUTOMATION PREFERENCE OFF",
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
                        QText(if (enabled) "ON" else "OFF", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                        QText("When ON, Qunswer waits ${autoAnswerDelay} seconds for a manual answer. If the call is still ringing at the end of the countdown, it answers automatically. When OFF, auto-answer is disabled.",
                            color = Color.Gray, fontSize = 11.sp)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            QText("Auto-answer delay", color = Color.White, fontWeight = FontWeight.Medium)
                            QText("${autoAnswerDelayDraft.toInt()} sec", color = Electric, fontWeight = FontWeight.Bold)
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
                            QText("3 sec", color = Color.Gray, fontSize = 10.sp)
                            QText("60 sec", color = Color.Gray, fontSize = 10.sp)
                        }
                        HorizontalDivider(color = Color.DarkGray)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                QText("Auto-answer unknown numbers only", color = Color.White, fontWeight = FontWeight.Medium)
                                QText("When enabled, saved contacts are not auto-answered. Contacts permission is required.", color = Color.Gray, fontSize = 11.sp)
                            }
                            Switch(checked = autoAnswerUnknownOnly, onCheckedChange = { value ->
                                if (value && !contactsAllowed) contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
                                else scope.launch { settings.setAutoAnswerUnknownOnly(value); notice = if (value) "Unknown numbers only mode enabled." else "All incoming calls mode enabled." }
                            })
                        }
                        if (autoAnswerUnknownOnly && !contactsAllowed) {
                            TextButton(onClick = { contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS) }) { QText("Allow contacts access", color = Electric) }
                        }
                    }
                }

                Surface(color = Panel, shape = RoundedCornerShape(30.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        QText("PHONE APP INTEGRATION", color = Electric, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        QText(if (isDefaultDialer) "Qunswer is your default phone app" else "Set Qunswer as your default phone app", color = Color.White, fontWeight = FontWeight.SemiBold)
                        QText("This enables Android Telecom to deliver SIM calls to Qunswer's incoming-call screen. Android still controls emergency calls.", color = Color.Gray, fontSize = 11.sp)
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
                            QText(if (isDefaultDialer) "Check default phone app" else "Set as default phone app", fontWeight = FontWeight.Bold)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else notice = "Call notification permission is already granted."
                            }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(30.dp)) { QText("Call alerts") }
                            OutlinedButton(onClick = {
                                if (Build.VERSION.SDK_INT >= 34) {
                                    val manager = context.getSystemService(NotificationManager::class.java)
                                    if (manager != null && !manager.canUseFullScreenIntent()) {
                                        context.startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).setData(Uri.parse("package:${context.packageName}")))
                                    } else notice = "Full-screen call alerts are allowed."
                                } else notice = "Full-screen call alerts are controlled by Android notification settings on this version."
                            }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(30.dp)) { QText("Full-screen alerts") }
                        }
                        QText("Call screen: ${if (notificationsAllowed) "notifications allowed" else "notifications blocked"} · ${if (fullScreenAllowed) "full-screen allowed" else "full-screen access needed"}", color = if (notificationsAllowed && fullScreenAllowed) Electric else Color(0xFFFFC36B), fontSize = 11.sp)
                        OutlinedButton(onClick = {
                            if (contactsAllowed) notice = "Contacts permission is already allowed."
                            else contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
                        }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(30.dp)) { QText(if (contactsAllowed) "Contacts allowed" else "Allow contacts") }
                        QText("Incoming call UI appears above other apps through Android Telecom and full-screen call access. Qunswer does not keep a permanent floating overlay running.", color = Color.Gray, fontSize = 11.sp)
                        OutlinedButton(onClick = { showSetupDialog = true }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(30.dp)) {
                            Icon(Icons.Default.Tune, null); Spacer(Modifier.width(6.dp)); QText("Check call setup")
                        }
                        OutlinedButton(onClick = { showDeviceGuide = true }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(30.dp)) {
                            Icon(Icons.Default.SettingsSuggest, null); Spacer(Modifier.width(6.dp)); QText("Device background compatibility")
                        }
                        OutlinedButton(onClick = { context.startActivity(Intent(context, DialerActivity::class.java)) }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(30.dp)) {
                            Icon(Icons.Default.Dialpad, null); Spacer(Modifier.width(6.dp)); QText("Open dial pad")
                        }
                    }
                }

                SectionTitle("USER PROFILE")
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { QText("Your name") }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(30.dp), singleLine = true)
                OutlinedTextField(value = company, onValueChange = { company = it }, label = { QText("Company name") }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(30.dp), singleLine = true)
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
                                notice = if (isArabic) "تم حفظ الملف الشخصي ورسالة الرد بنجاح على هذا الجهاز." else "Profile and reply message saved and verified on this device."
                                android.widget.Toast.makeText(context, notice, android.widget.Toast.LENGTH_SHORT).show()
                            }.onFailure { error ->
                                notice = "Save failed: ${error.message ?: "Unknown storage error"}"
                            }
                        } finally {
                            saving = false
                        }
                    }
                }, enabled = !saving, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(30.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Black)) {
                    QText(if (saving) "Saving…" else "Save profile", fontWeight = FontWeight.Bold)
                }

                SectionTitle("VOICE MESSAGE")
                OutlinedTextField(value = reply, onValueChange = { reply = it }, label = { QText("Text message (saved locally)") }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(30.dp), minLines = 3)
                Surface(color = Panel, shape = RoundedCornerShape(30.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        QText("VOICE MESSAGE PREVIEW", color = Electric, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        QText(
                            if (audioMode) "Audio mode: the selected recording plays by itself. No spoken greeting or text is added."
                            else if (Regex("[\\u0600-\\u06FF]").containsMatchIn(reply)) "Arabic text mode: Egyptian Arabic greeting and sign-off with the message in Arabic (Egypt)."
                            else "Text mode: Welcome I'm {name} from {company} Company, then your message, then Bye bye.",
                            color = Color.Gray, fontSize = 11.sp
                        )
                        if (!audioMode) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                QText("Speech speed", color = Color.White, fontWeight = FontWeight.Medium)
                                QText("${String.format(Locale.US, "%.2f", speechRateDraft)}×", color = Electric, fontWeight = FontWeight.Bold)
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
                                QText("Slower", color = Color.Gray, fontSize = 10.sp)
                                QText("Faster", color = Color.Gray, fontSize = 10.sp)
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
                                Spacer(Modifier.width(6.dp)); QText("Preview message")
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
                                Icon(Icons.Default.Stop, null); QText("Stop")
                            }
                        }
                        QText(if (ttsReady) "Arabic text uses the best installed Arabic (Egypt) voice; a female voice is selected when the engine exposes one. English and other text use the English voice." else ttsError.ifBlank { "Preparing the phone's speech engine…" }, color = Color.Gray, fontSize = 11.sp)
                        Surface(color = Color(0xFF0B1215), shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                QText("TTS VOICE LIBRARIES", color = Electric, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                                QText("Install or manage language voices supplied by Google Speech Services, Samsung TTS, or another engine available on this phone. Qunswer cannot silently download proprietary voice packs.", color = Color.Gray, fontSize = 11.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { runCatching { context.startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)) }.onFailure { notice = "TTS data installer is unavailable." } }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(30.dp)) { QText("Install voices") }
                                    OutlinedButton(onClick = { runCatching { context.startActivity(Intent("com.android.settings.TTS_SETTINGS")) }.onFailure { notice = "TTS settings are unavailable on this device." } }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(30.dp)) { QText("TTS settings") }
                                }
                            }
                        }
                        HorizontalDivider(color = Color.DarkGray)
                        QText(if (audioPath.isBlank()) "No recording selected — text mode is active" else "Selected audio: ${File(audioPath).name}", color = Color.White, fontWeight = FontWeight.Medium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(onClick = { audioPicker.launch(arrayOf("audio/*")) }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(30.dp)) {
                                Icon(Icons.Default.UploadFile, null); Spacer(Modifier.width(5.dp)); QText("Import")
                            }
                            OutlinedButton(onClick = { micPermission.launch(Manifest.permission.RECORD_AUDIO) }, enabled = !recording, modifier = Modifier.weight(1f), shape = RoundedCornerShape(30.dp)) {
                                Icon(Icons.Default.Mic, null); Spacer(Modifier.width(5.dp)); QText("Record")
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
                                Icon(Icons.Default.VolumeUp, contentDescription = "Preview selected audio", tint = Electric)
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
                                Icon(Icons.Default.Stop, null); Spacer(Modifier.width(5.dp)); QText("Finish")
                            }
                            OutlinedButton(onClick = {
                                val value = !audioMode
                                if (value && (audioPath.isBlank() || !File(audioPath).exists())) audioPicker.launch(arrayOf("audio/*"))
                                else scope.launch { settings.setAudioMode(value); notice = if (value) "Audio mode selected." else "Text mode selected." }
                            }, enabled = !recording, modifier = Modifier.weight(1f), shape = RoundedCornerShape(30.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                                    QText("Text", fontWeight = if (!audioMode) FontWeight.Bold else FontWeight.Normal)
                                    Switch(checked = audioMode, onCheckedChange = { value ->
                                        if (value && (audioPath.isBlank() || !File(audioPath).exists())) audioPicker.launch(arrayOf("audio/*"))
                                        else scope.launch { settings.setAudioMode(value); notice = if (value) "Audio mode selected." else "Text mode selected." }
                                    }, enabled = !recording, modifier = Modifier.padding(horizontal = 6.dp))
                                    QText("Audio", fontWeight = if (audioMode) FontWeight.Bold else FontWeight.Normal)
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(onClick = {
                                runCatching {
                                    require(audioPath.isNotBlank()) { "Import or record audio first." }
                                    val source = File(audioPath)
                                    require(source.exists() && source.isFile) { "The selected audio file is missing." }
                                    val saved = File(audioDir, "Qunswer-voice-message.${source.extension.ifBlank { "m4a" }}")
                                    if (source.canonicalFile != saved.canonicalFile) {
                                        source.copyTo(saved, overwrite = true)
                                        source.delete()
                                    }
                                    scope.launch { settings.setAudioPath(saved.absolutePath); settings.setAudioMode(true); notice = "Voice message saved locally." }
                                }.onFailure { notice = "Could not save audio: ${it.message}" }
                            }, enabled = !recording && audioPath.isNotBlank(), modifier = Modifier.weight(1f), shape = RoundedCornerShape(30.dp)) {
                                Icon(Icons.Default.Save, null); Spacer(Modifier.width(5.dp)); QText("Save audio")
                            }
                            OutlinedButton(onClick = {
                                runCatching {
                                    player?.let { runCatching { it.stop() }; it.release() }; player = null; playing = false
                                    if (audioPath.isNotBlank()) File(audioPath).delete()
                                    scope.launch { settings.setAudioPath(""); settings.setAudioMode(false); notice = "Saved audio deleted from this device." }
                                }.onFailure { notice = "Could not delete audio: ${it.message}" }
                            }, enabled = !recording && audioPath.isNotBlank(), modifier = Modifier.weight(1f), shape = RoundedCornerShape(30.dp)) {
                                Icon(Icons.Default.Delete, null); Spacer(Modifier.width(5.dp)); QText("Delete audio")
                            }
                        }
                        if (audioPath.isNotBlank()) {
                            QText("Saved recording: ${File(audioPath).name}", color = Color.Gray, fontSize = 11.sp)
                        }
                    }
                }

                SectionTitle("DATA & BACKUP")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { exportBackup.launch("Qunswer-backup.zip") }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(30.dp)) {
                        Icon(Icons.Default.FileDownload, null); QText("Export")
                    }
                    OutlinedButton(onClick = { importBackup.launch(arrayOf("application/zip", "application/octet-stream")) }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(30.dp)) {
                        Icon(Icons.Default.FileUpload, null); QText("Import")
                    }
                }
                Box(Modifier.fillMaxWidth().bringIntoViewRequester(historyBringIntoViewRequester)) {
                    SectionTitle("CALL HISTORY")
                }
                Surface(color = Panel, shape = RoundedCornerShape(30.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (history.isEmpty()) {
                            QText("No app call records yet", color = Color.White, fontWeight = FontWeight.SemiBold)
                            QText("Calls handled by Qunswer will appear here after they end.", color = Color.Gray, fontSize = 12.sp)
                        } else {
                            history.take(10).forEach { item ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Column(Modifier.weight(1f)) {
                                        QText(item.displayName.ifBlank { item.phoneNumber }, color = Color.White, fontWeight = FontWeight.SemiBold)
                                        val outcomeLabel = when (item.outcome) {
                                            "auto_answered" -> if (isArabic) "تم الرد تلقائياً" else "Auto-answered"
                                            "answered_manually", "answered" -> if (isArabic) "تم الرد يدوياً" else "Answered manually"
                                            "rejected" -> if (isArabic) "مرفوضة" else "Declined"
                                            else -> if (isArabic) "مكالمة فائتة" else "Missed"
                                        }
                                        QText("$outcomeLabel · ${item.durationSeconds}${if (isArabic) "ث" else "s"}", color = Color.Gray, fontSize = 11.sp)
                                        if (item.displayName.isNotBlank() && item.displayName != item.phoneNumber) {
                                            QText(item.phoneNumber, color = Color.Gray, fontSize = 10.sp)
                                        }
                                        QText(java.text.DateFormat.getDateTimeInstance().format(java.util.Date(item.startedAt)), color = Cyan, fontSize = 10.sp)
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
                                            Icon(painter = androidx.compose.ui.res.painterResource(R.drawable.ic_whatsapp), contentDescription = "Open WhatsApp chat for ${item.phoneNumber}", tint = Color.Unspecified)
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
                        QText("SIM calls: incoming call screen and manual controls", color = Electric, fontWeight = FontWeight.Bold)
                        QText("Qunswer can answer, reject, mute and time SIM calls when selected as the default phone app. It does not inject local audio into a SIM call.", color = Color.LightGray, fontSize = 12.sp)
                        QText("PBX/SIP announcement: provider setup required", color = Electric, fontWeight = FontWeight.Bold)
                        QText("Caller-audible greeting, recording playback and automatic hang-up will run through the PBX call flow after the SIP provider and business number are configured.", color = Color.LightGray, fontSize = 12.sp)
                    }
                }
                QText(notice, color = Cyan, fontSize = 12.sp)
                Spacer(Modifier.height(20.dp))
            }
        }
    }

    if (showSetupDialog) {
        AlertDialog(
            onDismissRequest = { showSetupDialog = false },
            containerColor = Panel,
            title = { QText("Incoming call setup", color = Color.White) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SetupStatus("Default phone app", isDefaultDialer)
                    SetupStatus("Notifications", notificationsAllowed)
                    SetupStatus("Full-screen call alerts", fullScreenAllowed)
                    QText("Android requires these system approvals to show Qunswer over the lock screen. Some approvals must be enabled in Android settings; the app cannot grant them silently. Manufacturer battery controls may also need an optional adjustment.", color = Color.LightGray, fontSize = 12.sp)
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
                }) { QText("Continue", color = Electric) }
            },
            dismissButton = { TextButton(onClick = { showSetupDialog = false }) { QText("Close", color = Color.LightGray) } }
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
            title = { QText("${manufacturer} background compatibility", color = Color.White) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    QText(advice, color = Color.LightGray, fontSize = 13.sp)
                    QText("These are optional manufacturer settings, not Android permissions. Qunswer cannot change them silently. Do not disable system security features or grant unrelated permissions.", color = Color.Gray, fontSize = 11.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showDeviceGuide = false
                    runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))) }
                        .onFailure { notice = "Could not open app settings: ${it.message}" }
                }) { QText("Open app settings", color = Electric) }
            },
            dismissButton = {
                TextButton(onClick = {
                    showDeviceGuide = false
                    runCatching { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                        .onFailure { notice = "Battery optimization settings are not available on this device." }
                }) { QText("Battery settings", color = Color.LightGray) }
            }
        )
    }
    }
}


@Composable
private fun QText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textAlign: TextAlign? = null,
    maxLines: Int = Int.MAX_VALUE,
    softWrap: Boolean = true,
    overflow: TextOverflow = TextOverflow.Clip
) {
    val arabic = LocalQunswerArabic.current
    MaterialText(
        text = translateQunswerText(text, arabic), modifier = modifier, color = color,
        fontSize = fontSize, fontWeight = fontWeight, letterSpacing = letterSpacing,
        textAlign = textAlign, maxLines = maxLines, softWrap = softWrap, overflow = overflow
    )
}

private fun translateQunswerText(value: String, arabic: Boolean): String {
    if (!arabic) return value
    val exact = mapOf(
        "CALL ASSISTANT" to "مساعد المكالمات", "AUTOMATION PREFERENCE ON" to "الرد التلقائي مفعّل",
        "AUTOMATION PREFERENCE OFF" to "الرد التلقائي متوقف", "ON" to "مفعّل", "OFF" to "متوقف",
        "Auto-answer delay" to "مدة انتظار الرد التلقائي", "sec" to "ثانية", "Auto-answer unknown numbers only" to "الرد على الأرقام غير المسجلة فقط",
        "When enabled, saved contacts are not auto-answered. Contacts permission is required." to "عند التفعيل لن يتم الرد تلقائياً على جهات الاتصال المسجلة. يلزم إذن جهات الاتصال.",
        "Allow contacts access" to "السماح بالوصول إلى جهات الاتصال", "PHONE APP INTEGRATION" to "تكامل تطبيق الهاتف",
        "Qunswer is your default phone app" to "Qunswer هو تطبيق الهاتف الافتراضي", "Set Qunswer as your default phone app" to "اجعل Qunswer تطبيق الهاتف الافتراضي",
        "Call alerts" to "إشعارات المكالمات", "Full-screen alerts" to "تنبيهات ملء الشاشة", "USER PROFILE" to "الملف الشخصي",
        "Your name" to "اسمك", "Company name" to "اسم الشركة", "Save profile" to "حفظ الملف الشخصي", "Saving…" to "جارٍ الحفظ…",
        "VOICE MESSAGE" to "الرسالة الصوتية", "Text message (saved locally)" to "نص الرسالة (يُحفظ محلياً)",
        "VOICE MESSAGE PREVIEW" to "معاينة الرسالة الصوتية", "Speech speed" to "سرعة النطق", "Preview message" to "معاينة الرسالة",
        "Stop" to "إيقاف", "TTS VOICE LIBRARIES" to "مكتبات الأصوات TTS", "Install voices" to "تثبيت الأصوات", "TTS settings" to "إعدادات TTS",
        "Import" to "استيراد", "Record" to "تسجيل", "Finish" to "إنهاء", "Audio" to "صوت", "Text" to "نص",
        "Save audio" to "حفظ الصوت", "Delete audio" to "حذف الصوت", "DATA & BACKUP" to "البيانات والنسخ الاحتياطي",
        "Export" to "تصدير", "CALL HISTORY" to "سجل المكالمات", "No app call records yet" to "لا توجد مكالمات مسجلة بعد",
        "CALL AUTOMATION" to "أتمتة المكالمات", "Incoming call setup" to "إعداد استقبال المكالمات",
        "Continue" to "متابعة", "Close" to "إغلاق", "Ready" to "جاهز", "Action needed" to "يتطلب إجراء",
        "Slower" to "أبطأ", "Faster" to "أسرع", "Preview stopped." to "تم إيقاف المعاينة.",
        "Preview message" to "معاينة الرسالة", "Preview selected audio" to "معاينة الصوت المحدد",
        "No recording selected — text mode is active" to "لم يتم اختيار تسجيل — وضع النص نشط",
        "No phone number is available for this record." to "لا يوجد رقم هاتف لهذا السجل.",
        "This phone number is not valid for WhatsApp. Use an international number with country code." to "رقم واتساب غير صالح. استخدم الرقم الدولي مع مفتاح الدولة.",
        "Open app settings" to "فتح إعدادات التطبيق", "Battery settings" to "إعدادات البطارية",
        "Default phone app" to "تطبيق الهاتف الافتراضي", "Notifications" to "الإشعارات", "Full-screen call alerts" to "تنبيهات المكالمات بملء الشاشة",
        "Profile and reply message saved and verified on this device." to "تم حفظ الملف الشخصي ورسالة الرد والتحقق منهما على هذا الجهاز.",
        "English language enabled" to "تم تفعيل اللغة الإنجليزية",
        "Check default phone app" to "التحقق من تطبيق الهاتف الافتراضي", "Set as default phone app" to "تعيين كتطبيق الهاتف الافتراضي",
        "Contacts allowed" to "جهات الاتصال مسموح بها", "Allow contacts" to "السماح بجهات الاتصال",
        "Check call setup" to "فحص إعداد المكالمات",
        "Incoming call UI appears above other apps through Android Telecom and full-screen call access. Qunswer does not keep a permanent floating overlay running." to "تظهر واجهة المكالمة فوق التطبيقات عبر Android Telecom وإذن ملء الشاشة. لا يشغّل Qunswer نافذة عائمة دائمة." ,
        "Device background compatibility" to "توافق العمل في الخلفية", "Open dial pad" to "فتح لوحة الاتصال",
        "Audio mode: the selected recording plays by itself. No spoken greeting or text is added." to "وضع الصوت: يتم تشغيل التسجيل المحدد فقط دون تحية منطوقة أو إضافة النص.",
        "Arabic text mode: Egyptian Arabic greeting and sign-off with the message in Arabic (Egypt)." to "وضع النص العربي: تحية وختام باللهجة المصرية مع نطق الرسالة بالعربية (مصر).",
        "Text mode: Welcome I'm {name} from {company} Company, then your message, then Bye bye." to "وضع النص: أهلاً معك {name} من شركة {company}، ثم رسالتك، ثم مع السلامة.",
        "Text mode: Welcome I'm {name} from {company} Company, then your message, then Bye bye." to "وضع النص: أهلاً معك {name} من شركة {company}، ثم رسالتك، ثم مع السلامة.",
        "Arabic text uses the best installed Arabic (Egypt) voice; a female voice is selected when the engine exposes one. English and other text use the English voice." to "يستخدم النص العربي أفضل صوت عربي (مصر) مثبت، ويتم اختيار صوت نسائي إذا أتاحه المحرك. تستخدم الإنجليزية واللغات الأخرى الصوت الإنجليزي.",
        "Preparing the phone's speech engine…" to "جارٍ تجهيز محرك النطق على الهاتف…",
        "Playing the selected audio only. No text is added." to "يتم تشغيل التسجيل المحدد فقط دون إضافة نص.",
        "Playing the greeting, your message, and the sign-off on this phone." to "يتم تشغيل التحية ورسالتك والختام على هذا الهاتف.",
        "Recording started. Keep Qunswer open while recording." to "بدأ التسجيل. اترك Qunswer مفتوحاً أثناء التسجيل.",
        "Recording saved and selected. Audio mode is active." to "تم حفظ التسجيل واختياره. وضع الصوت نشط.",
        "Recording could not be finalized. Record a new message." to "تعذر إنهاء التسجيل. سجّل رسالة جديدة.",
        "SIM calls: incoming call screen and manual controls" to "مكالمات SIM: واجهة استقبال وتحكم يدوي",
        "PBX/SIP announcement: provider setup required" to "إعلان PBX/SIP: يتطلب إعداد مزود الخدمة",
        "3 sec" to "3 ثوانٍ", "60 sec" to "60 ثانية", "This enables Android Telecom to deliver SIM calls to Qunswer's incoming-call screen. Android still controls emergency calls." to "يسمح هذا لـ Android Telecom بتوجيه مكالمات SIM إلى واجهة Qunswer. يظل النظام مسؤولاً عن مكالمات الطوارئ.",
        "Check call setup" to "فحص إعداد المكالمات",
        "Incoming call UI appears above other apps through Android Telecom and full-screen call access. Qunswer does not keep a permanent floating overlay running." to "تظهر واجهة المكالمة فوق التطبيقات عبر Android Telecom وإذن ملء الشاشة. لا يشغّل Qunswer نافذة عائمة دائمة." , "Device background compatibility" to "توافق العمل في الخلفية",
        "Open dial pad" to "فتح لوحة الاتصال", "VOICE MESSAGE PREVIEW" to "معاينة الرسالة الصوتية",
        "Install or manage language voices supplied by Google Speech Services, Samsung TTS, or another engine available on this phone. Qunswer cannot silently download proprietary voice packs." to "ثبّت أو أدر أصوات Google Speech Services أو Samsung TTS أو أي محرك متاح على الهاتف. لا يستطيع Qunswer تنزيل حزم أصوات مملوكة دون موافقتك.",
        "Saved recording: " to "التسجيل المحفوظ: ", "Calls handled by Qunswer will appear here after they end." to "ستظهر هنا المكالمات التي يديرها Qunswer بعد انتهائها.",
        "Qunswer can answer, reject, mute and time SIM calls when selected as the default phone app. It does not inject local audio into a SIM call." to "يمكن لـ Qunswer الرد على مكالمات SIM ورفضها وكتمها واحتساب مدتها عند اختياره كتطبيق الهاتف الافتراضي. لا يحقن التطبيق الصوت المحلي داخل مكالمة SIM.",
        "Caller-audible greeting, recording playback and automatic hang-up will run through the PBX call flow after the SIP provider and business number are configured." to "سيتم تشغيل التحية والتسجيل للمتصل وإنهاء المكالمة تلقائياً عبر تدفق PBX بعد إعداد مزود SIP ورقم الشركة.",
        "Android requires these system approvals to show Qunswer over the lock screen. Some approvals must be enabled in Android settings; the app cannot grant them silently. Manufacturer battery controls may also need an optional adjustment." to "يتطلب Android هذه الموافقات لعرض Qunswer فوق شاشة القفل. يجب تفعيل بعض الأذونات يدوياً من إعدادات النظام، وقد تتطلب قيود البطارية لدى الشركة المصنعة ضبطاً اختيارياً.",
        "These are optional manufacturer settings, not Android permissions. Qunswer cannot change them silently. Do not disable system security features or grant unrelated permissions." to "هذه إعدادات اختيارية خاصة بالشركة المصنعة وليست أذونات Android. لا يستطيع Qunswer تغييرها دون موافقتك. لا تعطّل حماية النظام ولا تمنح أذونات غير مرتبطة.",
        "Open app settings" to "فتح إعدادات التطبيق", "Battery settings" to "إعدادات البطارية",
        "Preview failed: " to "فشلت المعاينة: ", "Save failed: " to "فشل الحفظ: ", "Could not save automation setting: " to "تعذر حفظ إعداد الرد التلقائي: ",
        "Could not start recording: " to "تعذر بدء التسجيل: ", "Audio preview failed: " to "فشلت معاينة الصوت: ",
        "Audio mode selected." to "تم اختيار وضع الصوت.", "Text mode selected." to "تم اختيار وضع النص.",
        "Voice message saved locally." to "تم حفظ الرسالة الصوتية محلياً.", "Saved audio deleted from this device." to "تم حذف الصوت المحفوظ من هذا الجهاز.",
        "Backup exported successfully." to "تم تصدير النسخة الاحتياطية بنجاح.", "Backup imported. Automation remains OFF for safety." to "تم استيراد النسخة الاحتياطية. يظل الرد التلقائي متوقفاً للأمان.",
        "Call notification permission is already granted." to "إذن إشعارات المكالمات مفعّل بالفعل.",
        "Full-screen call alerts are allowed." to "تنبيهات المكالمات بملء الشاشة مسموح بها.",
        "The default dialer role is not available on this device." to "ميزة تطبيق الهاتف الافتراضي غير متاحة على هذا الجهاز.",
        "Qunswer is now the default phone app." to "أصبح Qunswer تطبيق الهاتف الافتراضي.",
        "Default phone app selection was not completed." to "لم يكتمل اختيار تطبيق الهاتف الافتراضي.",
        "Call notifications allowed." to "تم السماح بإشعارات المكالمات.",
        "Notifications are disabled; incoming call alerts may be limited." to "الإشعارات متوقفة؛ قد تكون تنبيهات المكالمات الواردة محدودة.",
        "Contacts access enabled. Unknown-number-only auto-answer is now active." to "تم السماح بالوصول إلى جهات الاتصال وتفعيل الرد التلقائي على الأرقام غير المسجلة فقط.",
        "Contacts access denied. Unknown-number-only mode remains off." to "تم رفض الوصول إلى جهات الاتصال؛ سيظل وضع الأرقام غير المسجلة متوقفاً.",
        "Phone permission was not granted." to "لم يتم منح إذن الهاتف.",
        "Automation OFF: incoming calls will not be auto-answered." to "الرد التلقائي متوقف: لن يتم الرد تلقائياً على المكالمات الواردة.",
        "Unknown numbers only mode enabled." to "تم تفعيل الرد على الأرقام غير المسجلة فقط.",
        "All incoming calls mode enabled." to "تم تفعيل الرد على جميع المكالمات الواردة."
    )
    exact[value]?.let { return it }
    if (value.startsWith("When ON, Qunswer waits ")) return "عند التفعيل، ينتظر Qunswer ${value.substringAfter("waits ").substringBefore(" seconds")} ثانية للرد اليدوي، ثم يرد تلقائياً إذا ظلت المكالمة ترن."
    if (Regex("^\\d+ sec$").matches(value)) return value.removeSuffix(" sec") + " ثانية"
    if (value.startsWith("Text mode: Welcome I'm")) return "وضع النص: أهلاً معك {name} من شركة {company}، ثم رسالتك، ثم مع السلامة."
    if (value.startsWith("Saved recording: ")) return "التسجيل المحفوظ: " + value.removePrefix("Saved recording: ")
    if (value.startsWith("Selected audio: ")) return "الصوت المحدد: " + value.removePrefix("Selected audio: ")
    if (value.startsWith("Call screen: ")) {
        val notifications = if (value.contains("notifications allowed")) "الإشعارات مسموح بها" else "الإشعارات محظورة"
        val fullscreen = if (value.contains("full-screen allowed")) "ملء الشاشة مسموح" else "يلزم إذن ملء الشاشة"
        return "حالة واجهة المكالمات: $notifications · $fullscreen"
    }
    if (value.contains("background compatibility")) return "إعدادات توافق الخلفية الخاصة بالشركة المصنعة"
    if (value.startsWith("Samsung:")) return "Samsung: الإعدادات ← التطبيقات ← Qunswer ← البطارية ← غير مقيّد. أزل التطبيق من التطبيقات النائمة والعميقة."
    if (value.startsWith("Xiaomi/Redmi/POCO:")) return "Xiaomi/Redmi/POCO: معلومات التطبيق ← موفر البطارية ← بلا قيود، وفعّل التشغيل التلقائي إذا توفر."
    if (value.startsWith("OPPO/realme/OnePlus:")) return "OPPO/realme/OnePlus: إدارة بطارية التطبيق ← السماح بنشاط الخلفية والتشغيل التلقائي."
    if (value.startsWith("vivo/iQOO:")) return "vivo/iQOO: البطارية ← إدارة استهلاك الخلفية ← السماح لـ Qunswer بالتشغيل التلقائي."
    if (value.startsWith("Huawei/HONOR:")) return "Huawei/HONOR: إدارة تشغيل التطبيقات ← إدارة يدوية ← فعّل التشغيل الثانوي والعمل بالخلفية."
    if (value.startsWith("Google Pixel:")) return "Google Pixel: معلومات التطبيق ← استخدام البطارية ← السماح بالاستخدام في الخلفية."
    if (value.startsWith("Sony:")) return "Sony: إعدادات التطبيق ← استخدام البطارية ← السماح بنشاط الخلفية."
    if (value.startsWith("Nokia/HMD:")) return "Nokia/HMD: تحسين البطارية ← Qunswer ← عدم التحسين، إن توفر."
    if (value.startsWith("Automation ON:")) return "الرد التلقائي مفعّل: ينتظر Qunswer الرد اليدوي ثم يرد بعد انتهاء العد التنازلي إذا ظلت المكالمة واردة."
    if (value.startsWith("Could not start call:")) return "تعذر بدء المكالمة: " + value.substringAfter(":")
    if (value.startsWith("Could not open WhatsApp:")) return "تعذر فتح WhatsApp: " + value.substringAfter(":")
    if (value.startsWith("Could not start recording:")) return "تعذر بدء التسجيل: " + value.substringAfter(":")
    return value
}

@Composable
private fun SetupStatus(label: String, ready: Boolean) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        QText(label, color = Color.White, fontSize = 13.sp)
        QText(if (ready) "Ready" else "Action needed", color = if (ready) Electric else Color(0xFFFFC36B), fontSize = 12.sp, fontWeight = FontWeight.Bold)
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
    QText(text, color = Cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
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
