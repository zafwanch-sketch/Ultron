package com.safwan.openultron

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.*
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlin.concurrent.thread

private val Red = Color(0xFFFF1E2D)

class MainActivity : ComponentActivity() {
    private lateinit var store: Store
    private var recognizer: SpeechRecognizer? = null
    private lateinit var tts: TextToSpeech
    private var status by mutableStateOf("STANDBY")
    private var continuous by mutableStateOf(false)
    private var busy by mutableStateOf(false)
    private var chat by mutableStateOf(listOf<Pair<String, String>>())
    private var visible = false

    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) listen() else status = "MICROPHONE PERMISSION DENIED"
    }
    private val notifyPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        store = Store(this)
        chat = store.history
        tts = TextToSpeech(this) { if (it == TextToSpeech.SUCCESS) { tts.setPitch(0.6f); tts.setSpeechRate(0.95f) } }
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            @Deprecated("Deprecated in Java") override fun onError(id: String?) {}
            override fun onDone(id: String?) = runOnUiThread {
                status = "STANDBY"
                if (continuous && visible) listen()
            }
        })
        if (Build.VERSION.SDK_INT >= 33) notifyPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        setContent {
            MaterialTheme(darkColorScheme(primary = Red, background = Color.Black, surface = Color(0xFF12060A))) {
                Surface(Modifier.fillMaxSize(), color = Color.Black) { Screen() }
            }
        }
    }

    override fun onStart() { super.onStart(); visible = true }
    override fun onStop() { visible = false; recognizer?.cancel(); status = "STANDBY"; super.onStop() }
    override fun onDestroy() { recognizer?.destroy(); tts.shutdown(); super.onDestroy() }

    private fun stop() { continuous = false; recognizer?.cancel(); tts.stop(); status = "STANDBY" }

    private fun listen() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            micPermission.launch(Manifest.permission.RECORD_AUDIO); return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { status = "NO SPEECH SERVICE ON THIS PHONE"; return }
        if (busy) return
        tts.stop()
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onResults(r: Bundle) {
                    val said = r.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: return
                    if (said.equals("stop", true)) stop() else send(said)
                }
                override fun onError(e: Int) { status = "VOICE STOPPED (code $e)"; continuous = false }
                override fun onReadyForSpeech(p: Bundle?) { status = "LISTENING" }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(v: Float) {}
                override fun onBufferReceived(b: ByteArray?) {}
                override fun onEndOfSpeech() { status = "PROCESSING" }
                override fun onPartialResults(r: Bundle?) {}
                override fun onEvent(t: Int, p: Bundle?) {}
            })
            startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM))
        }
    }

    private fun add(role: String, text: String) { chat = chat + (role to text); store.history = chat }

    private fun send(text: String) {
        if (busy || text.isBlank()) return
        add("user", text)
        command(this, store, text)?.let { reply(it, "ONLINE"); return }
        busy = true
        status = "THINKING"
        val snapshot = chat
        thread {
            val r = runCatching { answer(store, snapshot) }
            runOnUiThread {
                busy = false
                r.onSuccess { reply(it, "ONLINE") }
                    .onFailure { continuous = false; reply("Connection failed, sir. ${it.message}", "OFFLINE") }
            }
        }
    }

    private fun reply(text: String, state: String) {
        add("assistant", text)
        status = state
        if (visible) tts.speak(text.take(3900), TextToSpeech.QUEUE_FLUSH, null, "u")
    }

    @Composable
    private fun Core(modifier: Modifier) {
        val spin = rememberInfiniteTransition(label = "core")
        val a by spin.animateFloat(0f, 360f, infiniteRepeatable(tween(if (status == "STANDBY") 8000 else 2000, easing = LinearEasing)), label = "a")
        val pulse by spin.animateFloat(0.8f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "p")
        Canvas(modifier) {
            val r = size.minDimension / 2
            drawCircle(Brush.radialGradient(listOf(Red, Color.Transparent), radius = r * pulse), r * pulse)
            drawCircle(Color.White, r * 0.12f * pulse)
            listOf(0.45f, 0.65f, 0.85f).forEachIndexed { i, f ->
                val d = r * f
                drawArc(Red, (if (i == 1) -a else a) + i * 120, 220f, false,
                    center - androidx.compose.ui.geometry.Offset(d, d),
                    androidx.compose.ui.geometry.Size(d * 2, d * 2), style = Stroke(3.dp.toPx()))
            }
        }
    }

    @Composable
    private fun Screen() {
        var tab by remember { mutableIntStateOf(0) }
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
            TabRow(tab, containerColor = Color.Black) {
                listOf("CORE", "CHAT", "SETTINGS").forEachIndexed { i, n -> Tab(tab == i, { tab = i }, text = { Text(n) }) }
            }
            Text("ULTRON  •  $status", color = Red, modifier = Modifier.padding(vertical = 8.dp))
            when (tab) {
                0 -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Core(Modifier.fillMaxWidth().weight(1f))
                    Text(chat.lastOrNull()?.second ?: "Say: open YouTube, weather in Kochi, remind me in 5 minutes to drink water", maxLines = 5)
                    Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button({ listen() }, enabled = !busy) { Text("🎙 LISTEN") }
                        OutlinedButton({ stop() }) { Text("STOP") }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Continuous conversation  ")
                        Switch(continuous, { continuous = it; if (it) listen() else stop() })
                    }
                }
                1 -> Column(Modifier.fillMaxSize()) {
                    var input by remember { mutableStateOf("") }
                    LazyColumn(Modifier.weight(1f), reverseLayout = true) {
                        items(chat.asReversed()) { (role, text) ->
                            Text((if (role == "user") "YOU: " else "ULTRON: ") + text,
                                color = if (role == "user") Color.White else Color(0xFFFF8A90), modifier = Modifier.padding(vertical = 6.dp))
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(input, { input = it }, Modifier.weight(1f))
                        TextButton({ send(input); input = "" }, enabled = !busy) { Text("SEND") }
                    }
                }
                else -> Column {
                    var url by remember { mutableStateOf(store.url) }
                    var model by remember { mutableStateOf(store.model) }
                    var key by remember { mutableStateOf(store.key) }
                    OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), label = { Text("API base URL (OpenAI compatible, https)") })
                    OutlinedTextField(model, { model = it }, Modifier.fillMaxWidth(), label = { Text("Model") })
                    OutlinedTextField(key, { key = it }, Modifier.fillMaxWidth(), label = { Text("API key") }, visualTransformation = PasswordVisualTransformation())
                    Button({ store.url = url.trim(); store.model = model.trim(); store.key = key.trim(); status = "SAVED" }) { Text("SAVE") }
                    TextButton({ chat = emptyList(); store.history = chat }) { Text("CLEAR HISTORY") }
                    TextButton({ store.memory = "" }) { Text("CLEAR MEMORY") }
                    Text("UPGRADE: version 1.1.0. Install a newer APK to update. Created by Safwan, built on OpenUltron / OpenJarvis (Apache 2.0).")
                }
            }
        }
    }
}
