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
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            videoUri = uri
            status = "Video selected. Add scene notes or a transcript, then generate a recap."
        }
    }
    val tts = remember { mutableStateOf<TextToSpeech?>(null) }
    DisposableEffect(Unit) {
        val engine = TextToSpeech(context) { code -> if (code == TextToSpeech.SUCCESS) tts.value?.language = Locale("my", "MM") }
        tts.value = engine
        onDispose { engine.stop(); engine.shutdown() }
    }
    MaterialTheme {
        Scaffold(topBar = { TopAppBar(title = { Text("Raj AI Movie Studio") }) }) { padding ->
            Column(Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("MOVIE RECAP • MULTILINGUAL DUBBING", style = MaterialTheme.typography.labelLarge)
                Button(onClick = { picker.launch(arrayOf("video/*")) }, modifier = Modifier.fillMaxWidth()) { Text("Import MP4 / MKV / MOV") }
                Text(videoUri?.lastPathSegment ?: "No video selected")
                videoUri?.let { uri ->
                    val player = remember(uri) { ExoPlayer.Builder(context).build().apply { setMediaItem(MediaItem.fromUri(uri)); prepare() } }
                    DisposableEffect(player) { onDispose { player.release() } }
                    AndroidView(factory = { PlayerView(it).apply { this.player = player } }, modifier = Modifier.fillMaxWidth().height(220.dp))
                }
                OutlinedTextField(value = apiKey, onValueChange = { apiKey = it; prefs.edit().putString("gemini_key", it).apply() }, label = { Text("Gemini API key (encrypted on device)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Scene notes / transcript") }, minLines = 4, modifier = Modifier.fillMaxWidth())
                Button(enabled = !busy && apiKey.isNotBlank() && notes.isNotBlank(), onClick = {
                    busy = true; status = "Generating recap…"
                    scope.launch {
                        try {
                            recap = withContext(Dispatchers.IO) { generateRecap(apiKey, notes) }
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
                        Button(onClick = { tts.value?.speak(recap, TextToSpeech.QUEUE_FLUSH, null, "raj-recap") }) { Text("Play voice") }
                        OutlinedButton(onClick = { recap = ""; status = "Recap cleared." }) { Text("Clear") }
                    }
                }
                Text("Current build: video import/playback, encrypted API-key setting, Gemini recap from supplied notes, and Android TTS. Automatic video understanding, voice cloning/dubbing, subtitle timing, timeline editing and final MP4 rendering are not included yet.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private fun generateRecap(key: String, notes: String): String {
    val json = JSONObject().put("contents", org.json.JSONArray().put(JSONObject().put("parts",
        org.json.JSONArray().put(JSONObject().put("text", "Create a clear, engaging movie recap script from these scene notes. Do not invent scenes. Use natural narration. Notes:\n$notes")))))
    val request = Request.Builder()
        .url("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent?key=$key")
        .post(json.toString().toRequestBody("application/json".toMediaType())).build()
    OkHttpClient().newCall(request).execute().use { response ->
        val body = response.body?.string().orEmpty()
        if (!response.isSuccessful) throw IllegalStateException("Gemini HTTP ${response.code}: ${body.take(300)}")
        val root = JSONObject(body)
        return root.getJSONArray("candidates").getJSONObject(0).getJSONObject("content")
            .getJSONArray("parts").getJSONObject(0).getString("text")
    }
}
