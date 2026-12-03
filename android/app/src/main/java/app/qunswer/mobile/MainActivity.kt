package app.qunswer.mobile

import android.Manifest
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.os.Handler
import android.os.Looper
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
private val Black = Color(0xFF050708)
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

    var name by remember(savedName) { mutableStateOf(savedName) }
    var company by remember(savedCompany) { mutableStateOf(savedCompany) }
    var reply by remember(savedReply) { mutableStateOf(savedReply) }
    var recording by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var ttsReady by remember { mutableStateOf(false) }
    var speaking by remember { mutableStateOf(false) }
    var ttsError by remember { mutableStateOf("") }
    val ttsEngine = remember { mutableStateOf<TextToSpeech?>(null) }
    var notice by remember { mutableStateOf("Local-first mode. Carrier automation is not enabled in this build.") }
    var history by remember { mutableStateOf(emptyList<CallHistoryEntity>()) }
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
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                Handler(Looper.getMainLooper()).post { speaking = true }
            }
            override fun onDone(utteranceId: String?) {
                Handler(Looper.getMainLooper()).post { speaking = false }
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                Handler(Looper.getMainLooper()).post {
                    speaking = false
                    notice = "Text-to-speech playback failed. Check the installed voice data."
                }
            }
            override fun onError(utteranceId: String?, errorCode: Int) {
                Handler(Looper.getMainLooper()).post {
                    speaking = false
                    notice = "Text-to-speech playback failed (code $errorCode)."
                }
            }
        })
        onDispose {
            runCatching { engine.stop(); engine.shutdown() }
            ttsEngine.value = null
            ttsReady = false
            speaking = false
        }
    }

    LaunchedEffect(Unit) { history = db.calls().all() }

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
                    settings.setAudioPath(target.absolutePath)
                    notice = "Audio imported into private app storage."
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
                scope.launch { settings.setAudioPath(output.absolutePath) }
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
                    settings.setEnabled(false) // Safety: imported backup never turns automation on.
                    val audioName = obj.optString("audioFileName")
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
                    history = db.calls().all()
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
                        Text(if (enabled) "AUTOMATION ENABLED" else "AUTOMATION PAUSED",
                            color = if (enabled) Electric else Color.LightGray, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(12.dp))
                        Switch(
                            checked = enabled,
                            onCheckedChange = { value ->
                                scope.launch { settings.setEnabled(value) }
                                notice = if (value) "Master switch enabled. Carrier call actions are not yet implemented." else "Automation paused."
                            },
                            thumbContent = { Icon(if (enabled) Icons.Default.Check else Icons.Default.Pause, null) }
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(if (enabled) "ON" else "OFF", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                        Text("This switch stores your preference; it does not activate unsupported carrier-call automation.",
                            color = Color.Gray, fontSize = 11.sp)
                    }
                }

                SectionTitle("USER PROFILE")
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Your name") }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), singleLine = true)
                OutlinedTextField(value = company, onValueChange = { company = it }, label = { Text("Company name") }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), singleLine = true)
                Button(onClick = {
                    scope.launch {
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
                    }
                }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(30.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Black)) {
                    Text("Save profile", fontWeight = FontWeight.Bold)
                }

                SectionTitle("VOICE MESSAGE")
                OutlinedTextField(value = reply, onValueChange = { reply = it }, label = { Text("Text message (saved locally)") }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), minLines = 3)
                Surface(color = Panel, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("PREVIEW WRITTEN MESSAGE", color = Electric, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Button(onClick = {
                                runCatching {
                                    val text = reply.trim()
                                    require(text.isNotBlank()) { "Write a message first." }
                                    val engine = ttsEngine.value ?: error("Speech engine is not ready yet.")
                                    val locale = if (Regex("[\\u0600-\\u06FF]").containsMatchIn(text)) Locale("ar") else Locale.US
                                    val languageStatus = engine.setLanguage(locale)
                                    if (languageStatus == TextToSpeech.LANG_MISSING_DATA || languageStatus == TextToSpeech.LANG_NOT_SUPPORTED) {
                                        error("The ${if (locale.language == "ar") "Arabic" else "English"} voice data is not installed or supported on this phone.")
                                    }
                                    engine.setSpeechRate(1.0f)
                                    val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "qunswer-text-preview")
                                    check(result == TextToSpeech.SUCCESS) { "The speech engine rejected this text." }
                                    speaking = true
                                    notice = "Reading your written message aloud on this phone."
                                }.onFailure { speaking = false; notice = "Speech preview failed: ${it.message}" }
                            }, enabled = ttsReady && reply.isNotBlank() && !speaking, shape = RoundedCornerShape(30.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Black)) {
                                Icon(Icons.Default.RecordVoiceOver, null); Spacer(Modifier.width(6.dp)); Text("Speak text")
                            }
                            OutlinedButton(onClick = {
                                ttsEngine.value?.stop()
                                speaking = false
                            }, enabled = speaking, shape = RoundedCornerShape(30.dp)) {
                                Icon(Icons.Default.Stop, null); Text("Stop speech")
                            }
                        }
                        Text(if (ttsReady) "Uses the phone's installed speech engine. Arabic or English is selected from the text." else ttsError.ifBlank { "Preparing the phone's speech engine…" }, color = Color.Gray, fontSize = 11.sp)
                        Text("A spoken preview is played locally. It is not transmitted to a cellular caller.", color = Color.Gray, fontSize = 11.sp)
                        HorizontalDivider(color = Color.DarkGray)
                        Text(if (audioPath.isBlank()) "No audio selected" else File(audioPath).name, color = Color.White, fontWeight = FontWeight.Medium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { audioPicker.launch(arrayOf("audio/*")) }, shape = RoundedCornerShape(30.dp)) {
                                Icon(Icons.Default.UploadFile, null); Spacer(Modifier.width(6.dp)); Text("Import")
                            }
                            OutlinedButton(onClick = { micPermission.launch(Manifest.permission.RECORD_AUDIO) }, enabled = !recording, shape = RoundedCornerShape(30.dp)) {
                                Icon(Icons.Default.Mic, null); Spacer(Modifier.width(6.dp)); Text("Record")
                            }
                            OutlinedButton(onClick = {
                                if (recording) {
                                    runCatching { recorder?.stop(); recorder?.release() }
                                    recorder = null; recording = false
                                    notice = "Recording saved."
                                }
                            }, enabled = recording, shape = RoundedCornerShape(30.dp)) {
                                Icon(Icons.Default.Stop, null); Text("Stop")
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Button(onClick = {
                                runCatching {
                                    if (audioPath.isBlank()) error("Import or record an audio file first")
                                    player?.release()
                                    player = MediaPlayer().apply {
                                        setDataSource(audioPath)
                                        setOnCompletionListener { playing = false; it.release(); player = null }
                                        prepare()
                                        start()
                                    }
                                    playing = true
                                    notice = "Playing local preview on this phone only."
                                }.onFailure { notice = "Playback failed: ${it.message}" }
                            }, enabled = !playing, shape = RoundedCornerShape(30.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Cyan)) {
                                Icon(Icons.Default.PlayArrow, null); Text("Preview")
                            }
                            OutlinedButton(onClick = {
                                player?.stop(); player?.release(); player = null; playing = false
                            }, enabled = playing, shape = RoundedCornerShape(30.dp)) {
                                Icon(Icons.Default.Stop, null); Text("Stop preview")
                            }
                        }
                        Text("Imported or recorded audio preview also plays locally only; it is not routed into a SIM call.",
                            color = Color.Gray, fontSize = 11.sp)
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
                Surface(color = Panel, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (history.isEmpty()) {
                            Text("No app call records yet", color = Color.White, fontWeight = FontWeight.SemiBold)
                            Text("Call history will appear here after a supported call-event integration is added. The database and backup format are prepared.", color = Color.Gray, fontSize = 12.sp)
                        } else {
                            history.take(10).forEach { item ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Column(Modifier.weight(1f)) {
                                        Text(item.displayName.ifBlank { item.phoneNumber }, color = Color.White, fontWeight = FontWeight.SemiBold)
                                        Text(item.outcome, color = Color.Gray, fontSize = 11.sp)
                                    }
                                    Text(java.text.DateFormat.getDateTimeInstance().format(java.util.Date(item.startedAt)), color = Cyan, fontSize = 10.sp)
                                }
                                HorizontalDivider(color = Color.DarkGray)
                            }
                        }
                    }
                }
                SectionTitle("CALL AUTOMATION")
                Surface(color = Panel, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Not activated in this build", color = Electric, fontWeight = FontWeight.Bold)
                        Text("Cellular auto-answer, caller-audible audio injection, timed disconnect and WhatsApp API delivery require separate Telecom/provider integration and real-device validation. No call is answered automatically by this starter.",
                            color = Color.LightGray, fontSize = 12.sp)
                    }
                }
                Text(notice, color = Cyan, fontSize = 12.sp)
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, color = Cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
}

@Suppress("DEPRECATION")
private fun createMediaRecorder(context: android.content.Context): MediaRecorder =
    if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
