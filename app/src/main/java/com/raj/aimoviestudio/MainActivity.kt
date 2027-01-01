package com.raj.aimoviestudio

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val masterKey = MasterKey.Builder(this).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        val prefs = EncryptedSharedPreferences.create(this, "raj_secure_settings", masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
        setContent { StudioScreen(prefs) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StudioScreen(prefs: android.content.SharedPreferences) {
    var apiKey by remember { mutableStateOf(prefs.getString("gemini_key", "") ?: "") }
    var notes by remember { mutableStateOf("") }
    var recap by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Ready. Import a video to begin.") }
    var videoUri by remember { mutableStateOf<Uri?>(null) }
    var busy by remember { mutableStateOf(false) }
    var language by remember { mutableStateOf("မြန်မာ") }
    var languageMenu by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            videoUri = uri
            status = "Video selected. Add a transcript or scene notes to create a recap."
        }
    }
    val subtitleSaver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-subrip")) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(makeSrt(recap).toByteArray(Charsets.UTF_8)) }
            }.onSuccess { status = "Subtitle file saved." }.onFailure { status = "Subtitle save failed: ${it.message}" }
        }
    }
    val tts = remember { mutableStateOf<TextToSpeech?>(null) }
    DisposableEffect(Unit) {
        val engine = TextToSpeech(context) { result ->
            if (result == TextToSpeech.SUCCESS) {
                val locale = if (language == "မြန်မာ") Locale("my", "MM") else Locale.US
                tts.value?.language = locale
            }
        }
        tts.value = engine
        onDispose { engine.stop(); engine.shutdown(); tts.value = null }
    }
    LaunchedEffect(language) {
        val locale = if (language == "မြန်မာ") Locale("my", "MM") else Locale.US
        val result = tts.value?.setLanguage(locale)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            status = "Selected TTS voice is not installed on this phone. Install the language voice in Android Text-to-speech settings."
        }
    }
    MaterialTheme {
        Scaffold(topBar = { TopAppBar(title = { Text("Raj AI Movie Studio") }) }) { padding ->
            Column(Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("MOVIE RECAP • MULTILINGUAL VOICE", style = MaterialTheme.typography.labelLarge)
                Button(onClick = { picker.launch(arrayOf("video/*")) }, modifier = Modifier.fillMaxWidth()) { Text("Import MP4 / MKV / MOV") }
                Text(videoUri?.lastPathSegment ?: "No video selected")
                videoUri?.let { uri ->
                    val player = remember(uri) { ExoPlayer.Builder(context).build().apply { setMediaItem(MediaItem.fromUri(uri)); prepare() } }
                    DisposableEffect(player) { onDispose { player.release() } }
                    AndroidView(factory = { PlayerView(it).apply { player = player } }, modifier = Modifier.fillMaxWidth().height(220.dp))
                }
                OutlinedTextField(value = apiKey, onValueChange = { apiKey = it; prefs.edit().putString("gemini_key", it).apply() },
                    label = { Text("Gemini API key (encrypted on device)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                ExposedDropdownMenuBox(expanded = languageMenu, onExpandedChange = { languageMenu = !languageMenu }) {
                    OutlinedTextField(value = language, onValueChange = {}, readOnly = true, label = { Text("Recap / voice language") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = languageMenu) },
                        modifier = Modifier.menuAnchor().fillMaxWidth())
                    ExposedDropdownMenu(expanded = languageMenu, onDismissRequest = { languageMenu = false }) {
                        listOf("မြန်မာ", "English").forEach { item ->
                            DropdownMenuItem(text = { Text(item) }, onClick = { language = item; languageMenu = false })
                        }
                    }
                }
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Scene notes / transcript") },
                    minLines = 4, modifier = Modifier.fillMaxWidth())
                Button(enabled = !busy && apiKey.isNotBlank() && notes.isNotBlank(), onClick = {
                    busy = true; status = "Generating recap…"
                    scope.launch {
                        try {
                            recap = withContext(Dispatchers.IO) { generateRecap(apiKey, notes, language) }
                            status = "Recap generated."
                        } catch (e: Exception) { status = "Error: ${e.message ?: "Request failed"}" }
                        busy = false
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text(if (busy) "Working…" else "Generate AI recap") }
                Text(status, style = MaterialTheme.typography.bodySmall)
                if (recap.isNotBlank()) {
                    Text("RECAP SCRIPT", style = MaterialTheme.typography.titleMedium)
                    Text(recap)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            val locale = if (language == "မြန်မာ") Locale("my", "MM") else Locale.US
                            val result = tts.value?.setLanguage(locale)
                            if (result != null && result >= TextToSpeech.LANG_AVAILABLE) tts.value?.speak(recap, TextToSpeech.QUEUE_FLUSH, null, "raj-recap")
                            else status = "Voice not available. Install this language in Android TTS settings."
                        }) { Text("Play voice") }
                        OutlinedButton(onClick = { subtitleSaver.launch("Raj-Recap.srt") }) { Text("Export SRT") }
                    }
                }
                Text("Prototype scope: video import/playback, encrypted Gemini key, recap from supplied notes/transcript, Android TTS and basic SRT export. It does not yet analyse the video automatically or create timed subtitles from its soundtrack, and it does not yet dub/render the full movie.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private fun generateRecap(key: String, notes: String, language: String): String {
    val outputLanguage = if (language == "မြန်မာ") "Burmese (Myanmar)" else "English"
    val prompt = "Create an engaging movie recap script in $outputLanguage from the supplied scene notes. Preserve the order, do not invent scenes or facts, and write natural narration. Notes:\n$notes"
    val json = JSONObject().put("contents", org.json.JSONArray().put(JSONObject().put("parts",
        org.json.JSONArray().put(JSONObject().put("text", prompt)))))
    val request = Request.Builder()
        .url("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent")
        .addHeader("x-goog-api-key", key)
        .post(json.toString().toRequestBody("application/json".toMediaType())).build()
    OkHttpClient().newCall(request).execute().use { response ->
        val body = response.body?.string().orEmpty()
        if (!response.isSuccessful) throw IllegalStateException("Gemini HTTP ${response.code}: ${body.take(300)}")
        val root = JSONObject(body)
        return root.getJSONArray("candidates").getJSONObject(0).getJSONObject("content")
            .getJSONArray("parts").getJSONObject(0).getString("text")
    }
}

private fun makeSrt(script: String): String {
    val lines = script.lines().map { it.trim() }.filter { it.isNotBlank() }
    var seconds = 0
    return lines.mapIndexed { index, line ->
        val start = seconds
        seconds += (line.length / 12).coerceIn(3, 8)
        "${index + 1}\n${srtTime(start)} --> ${srtTime(seconds)}\n$line\n"
    }.joinToString("\n")
}

private fun srtTime(totalSeconds: Int): String {
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val s = totalSeconds % 60
    return "%02d:%02d:%02d,000".format(h, m, s)
}
