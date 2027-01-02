package com.raj.aimoviestudio

import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.media.MediaExtractor
import android.media.MediaMuxer
import android.media.MediaFormat
import android.util.Base64
import android.net.Uri
import android.os.Bundle
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Composition
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.Effects
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.audio.GainProcessor
import androidx.media3.common.audio.DefaultGainProvider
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
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

private val geminiHttpClient: OkHttpClient by lazy { OkHttpClient.Builder().connectTimeout(30, TimeUnit.SECONDS).writeTimeout(120, TimeUnit.SECONDS).readTimeout(120, TimeUnit.SECONDS).callTimeout(180, TimeUnit.SECONDS).build() }

@androidx.media3.common.util.UnstableApi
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

@androidx.media3.common.util.UnstableApi
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StudioScreen(prefs: android.content.SharedPreferences) {
    var apiKey by remember { mutableStateOf(prefs.getString("gemini_key", "") ?: "") }
    var showApiKey by remember { mutableStateOf(false) }
    var notes by remember { mutableStateOf("") }
    var recap by remember { mutableStateOf("") }
    var audioTranscript by remember { mutableStateOf("") }
    var subtitleDraft by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Ready. Import a video to begin.") }
    var videoUri by remember { mutableStateOf<Uri?>(null) }
    val timelineClips = remember { mutableStateListOf<Uri>() }
    var narrationTrackFile by remember { mutableStateOf<java.io.File?>(null) }
    var musicTrackUri by remember { mutableStateOf<Uri?>(null) }
    var sourceVolume by remember { mutableFloatStateOf(1.0f) }
    var narrationVolume by remember { mutableFloatStateOf(1.0f) }
    var musicVolume by remember { mutableFloatStateOf(0.25f) }
    var musicFadeInMs by remember { mutableIntStateOf(1000) }
    var musicFadeOutMs by remember { mutableIntStateOf(1500) }
    var busy by remember { mutableStateOf(false) }
    var trimStart by remember { mutableStateOf("0") }
    var trimEnd by remember { mutableStateOf("60") }
    var aspectRatio by remember { mutableStateOf("9:16") }
    var zoom by remember { mutableStateOf("100%") }
    var outputFps by remember { mutableStateOf("30") }
    var language by remember { mutableStateOf("မြန်မာ") }
    var languageMenu by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val musicPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            musicTrackUri = uri
            status = "Background music selected. It will be mixed into the next MP4 export."
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            uris.forEach { uri ->
                runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                if (!timelineClips.contains(uri)) timelineClips.add(uri)
            }
            videoUri = timelineClips.firstOrNull()
            videoUri?.let { first ->
                status = "Reading first clip duration…"
                scope.launch {
                    try {
                        val durationSeconds = withContext(Dispatchers.IO) { readVideoDurationSeconds(context, first) }
                        trimStart = "0"
                        trimEnd = durationSeconds.toString()
                        status = timelineClips.size.toString() + " clip(s) added to timeline."
                    } catch (e: Exception) {
                        status = "Video duration error: " + (e.message ?: "unknown error")
                    }
                }
            }
        }
    }
    val subtitleSaver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-subrip")) { uri ->
        if (uri != null) {
            runCatching {
                val content = subtitleDraft.ifBlank { SrtUtils.makeSrt(recap) }
                require(content.isNotBlank()) { "There are no subtitle cues to export." }
                if (subtitleDraft.isNotBlank()) {
                    val issue = SrtUtils.validate(content)
                    require(issue == null) { issue ?: "Invalid SRT." }
                }
                val output = context.contentResolver.openOutputStream(uri)
                    ?: throw IllegalStateException("Could not open destination file")
                output.use { it.write(content.toByteArray(Charsets.UTF_8)) }
            }.onSuccess { status = "Subtitle file saved." }.onFailure { status = "Subtitle save failed: ${it.message}" }
        }
    }
    val tts = remember { mutableStateOf<TextToSpeech?>(null) }
    val voiceSaver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/wav")) { destination ->
        if (destination != null && recap.isNotBlank()) {
            busy = true
            status = "Synthesising recap voice audio…"
            scope.launch {
                val temp = java.io.File(context.cacheDir, "raj-voice-" + System.currentTimeMillis() + ".wav")
                try {
                    val locale = if (language == "မြန်မာ") Locale("my", "MM") else Locale.US
                    val engine = tts.value ?: throw IllegalStateException("Text-to-speech engine is not ready.")
                    val result = engine.setLanguage(locale)
                    require(result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED) {
                        "Selected voice is not installed. Install it in Android Text-to-speech settings."
                    }
                    synthesizeSpeechToFile(engine, recap, temp)
                    val retainedTrack = withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(destination)?.use { output ->
                            temp.inputStream().use { input -> input.copyTo(output) }
                        } ?: throw IllegalStateException("Could not open destination file")
                        val cached = java.io.File(context.cacheDir, "raj-narration-track.wav")
                        temp.copyTo(cached, overwrite = true)
                        cached
                    }
                    narrationTrackFile = retainedTrack
                    status = "Recap voice exported and attached as the narration track for the next MP4 export."
                } catch (e: Exception) {
                    status = "Voice export failed: " + (e.message ?: "Unknown error")
                } finally {
                    temp.delete()
                    busy = false
                }
            }
        }
    }
    val videoSaver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("video/mp4")) { destination ->
        if (destination != null && videoUri != null) {
            busy = true
            status = "Rendering trimmed MP4…"
            scope.launch {
                try {
                    val startMs = (trimStart.toLongOrNull() ?: 0L) * 1000L
                    val endMs = (trimEnd.toLongOrNull() ?: 0L) * 1000L
                    require(endMs > startMs) { "End time must be greater than start time." }
                    val temp = exportTrimmedVideo(context, timelineClips.toList(), startMs, endMs, aspectRatio, outputFps.toIntOrNull() ?: 30, zoom, narrationTrackFile, musicTrackUri, sourceVolume, narrationVolume, musicVolume, musicFadeInMs.toLong(), musicFadeOutMs.toLong())
                    try {
                        withContext(Dispatchers.IO) {
                            context.contentResolver.openOutputStream(destination)?.use { output ->
                                temp.inputStream().use { input -> input.copyTo(output) }
                            } ?: throw IllegalStateException("Could not open destination file")
                        }
                    } finally {
                        temp.delete()
                    }
                    status = "MP4 export completed and saved."
                } catch (e: Exception) {
                    status = "MP4 export failed: ${e.message ?: "Unknown error"}"
                } finally { busy = false }
            }
        }
    }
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
                Text(if (timelineClips.isEmpty()) "No video selected" else "Timeline: " + timelineClips.size + " clip(s)")
                timelineClips.forEachIndexed { index, clip ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text((index + 1).toString() + ". " + (clip.lastPathSegment ?: "Video clip"), modifier = Modifier.weight(1f), maxLines = 1)
                        TextButton(enabled = index > 0 && !busy, onClick = {
                            val item = timelineClips.removeAt(index)
                            timelineClips.add(index - 1, item)
                            videoUri = timelineClips.firstOrNull()
                            videoUri?.let { first ->
                                scope.launch {
                                    runCatching { withContext(Dispatchers.IO) { readVideoDurationSeconds(context, first) } }
                                        .onSuccess { trimStart = "0"; trimEnd = it.toString() }
                                        .onFailure { status = "Could not refresh first clip duration: " + (it.message ?: "unknown error") }
                                }
                            }
                        }) { Text("↑") }
                        TextButton(enabled = index < timelineClips.lastIndex && !busy, onClick = {
                            val item = timelineClips.removeAt(index)
                            timelineClips.add(index + 1, item)
                            videoUri = timelineClips.firstOrNull()
                            videoUri?.let { first ->
                                scope.launch {
                                    runCatching { withContext(Dispatchers.IO) { readVideoDurationSeconds(context, first) } }
                                        .onSuccess { trimStart = "0"; trimEnd = it.toString() }
                                        .onFailure { status = "Could not refresh first clip duration: " + (it.message ?: "unknown error") }
                                }
                            }
                        }) { Text("↓") }
                        TextButton(enabled = !busy, onClick = {
                            timelineClips.removeAt(index)
                            videoUri = timelineClips.firstOrNull()
                            videoUri?.let { first ->
                                scope.launch {
                                    runCatching { withContext(Dispatchers.IO) { readVideoDurationSeconds(context, first) } }
                                        .onSuccess { trimStart = "0"; trimEnd = it.toString() }
                                        .onFailure { status = "Could not refresh first clip duration: " + (it.message ?: "unknown error") }
                                }
                            } ?: run {
                                trimStart = "0"
                                trimEnd = "60"
                            }
                        }) { Text("×") }
                    }
                }
                var selectedTimelineIndex by remember { mutableIntStateOf(0) }
                EditorTimelinePanel(
                    clipNames = timelineClips.map { it.lastPathSegment ?: "Video clip" },
                    selectedIndex = selectedTimelineIndex.coerceIn(0, (timelineClips.size - 1).coerceAtLeast(0)),
                    onSelect = { index ->
                        selectedTimelineIndex = index
                        videoUri = timelineClips.getOrNull(index)
                    },
                    onMove = { from, to ->
                        if (from in timelineClips.indices && to in timelineClips.indices && !busy) {
                            val moved = timelineClips.removeAt(from)
                            timelineClips.add(to, moved)
                            selectedTimelineIndex = to
                            videoUri = timelineClips.firstOrNull()
                            status = "Timeline clip order updated. Export will use this order."
                        }
                    },
                    onDelete = { index ->
                        if (index in timelineClips.indices && !busy) {
                            timelineClips.removeAt(index)
                            selectedTimelineIndex = (index - 1).coerceAtLeast(0)
                            videoUri = timelineClips.firstOrNull()
                            status = "Clip removed from timeline."
                        }
                    }
                )
                videoUri?.let { uri ->
                    val player = remember(uri) { ExoPlayer.Builder(context).build().apply { setMediaItem(MediaItem.fromUri(uri)); prepare() } }
                    DisposableEffect(player) { onDispose { player.release() } }
                    AndroidView(factory = { PlayerView(it).apply { this.player = player } }, modifier = Modifier.fillMaxWidth().height(220.dp))
                }
                OutlinedTextField(value = apiKey, onValueChange = { apiKey = it.trim(); prefs.edit().putString("gemini_key", it.trim()).apply() },
                    label = { Text("Gemini API key (encrypted on device)") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    visualTransformation = if (showApiKey) androidx.compose.ui.text.input.VisualTransformation.None else androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    trailingIcon = { TextButton(onClick = { showApiKey = !showApiKey }) { Text(if (showApiKey) "Hide" else "Show") } })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(enabled = !busy && apiKey.isNotBlank(), onClick = {
                        busy = true; status = "Testing Gemini API connection…"
                        scope.launch {
                            try {
                                status = withContext(Dispatchers.IO) { testGemini(apiKey) }
                            } catch (e: Exception) {
                                status = "Gemini connection failed: " + (e.message ?: "Unknown error")
                            }
                            busy = false
                        }
                    }, modifier = Modifier.weight(1f)) { Text("Test API") }
                    OutlinedButton(enabled = !busy && apiKey.isNotBlank(), onClick = {
                        apiKey = ""
                        prefs.edit().remove("gemini_key").apply()
                        status = "Gemini API key cleared from this device."
                    }, modifier = Modifier.weight(1f)) { Text("Delete key") }
                }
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
                Text("VIDEO TRIM • MP4 EXPORT", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text("Aspect ratio", style = MaterialTheme.typography.labelMedium)
                        listOf("9:16", "16:9").forEach { option ->
                            Row { RadioButton(selected = aspectRatio == option, onClick = { aspectRatio = option }); Text(option, modifier = Modifier.padding(top = 12.dp)) }
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Frame rate cap", style = MaterialTheme.typography.labelMedium)
                        listOf("30", "60").forEach { option ->
                            Row { RadioButton(selected = outputFps == option, onClick = { outputFps = option }); Text(option + " fps", modifier = Modifier.padding(top = 12.dp)) }
                        }
                    }
                }
                Text("Crop zoom", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf("100%", "125%", "150%").forEach { option ->
                        FilterChip(selected = zoom == option, onClick = { zoom = option }, label = { Text(option) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(value = trimStart, onValueChange = { trimStart = it.filter(Char::isDigit) },
                        label = { Text("Start (seconds)") }, modifier = Modifier.weight(1f), singleLine = true)
                    OutlinedTextField(value = trimEnd, onValueChange = { trimEnd = it.filter(Char::isDigit) },
                        label = { Text("End (seconds)") }, modifier = Modifier.weight(1f), singleLine = true)
                }
                OutlinedButton(enabled = !busy && videoUri != null, onClick = {
                    videoSaver.launch("Raj-Edited-Video.mp4")
                }, modifier = Modifier.fillMaxWidth()) { Text(if (narrationTrackFile != null) "Export MP4 + recap voice" else "Export trimmed MP4") }
                Text("AUDIO MIXER", style = MaterialTheme.typography.titleMedium)
                Text("Original video audio · ${(sourceVolume * 100).toInt()}%")
                Slider(value = sourceVolume, onValueChange = { sourceVolume = it }, valueRange = 0f..1.5f)
                Text("Recap narration · ${(narrationVolume * 100).toInt()}%")
                Slider(value = narrationVolume, onValueChange = { narrationVolume = it }, valueRange = 0f..1.5f)
                Text("BACKGROUND MUSIC", style = MaterialTheme.typography.titleMedium)
                OutlinedButton(enabled = !busy, onClick = { musicPicker.launch(arrayOf("audio/*")) }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (musicTrackUri == null) "Add background music" else "Change background music")
                }
                if (musicTrackUri != null) {
                    Text(musicTrackUri?.lastPathSegment ?: "Music track selected", style = MaterialTheme.typography.bodySmall)
                    Text("Music volume · ${(musicVolume * 100).toInt()}%")
                    Slider(value = musicVolume, onValueChange = { musicVolume = it }, valueRange = 0f..1.5f)
                    Text("Music fade in · ${musicFadeInMs / 1000f}s")
                    Slider(value = musicFadeInMs.toFloat(), onValueChange = { musicFadeInMs = it.toInt() }, valueRange = 0f..5000f)
                    Text("Music fade out · ${musicFadeOutMs / 1000f}s")
                    Slider(value = musicFadeOutMs.toFloat(), onValueChange = { musicFadeOutMs = it.toInt() }, valueRange = 0f..5000f)
                    TextButton(enabled = !busy, onClick = { musicTrackUri = null; status = "Background music removed." }) { Text("Remove music track") }
                }
                if (narrationTrackFile != null) {
                    Text("Recap voice track is ready and will be mixed with the video's original audio during export.", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = {
                        narrationTrackFile?.delete()
                        narrationTrackFile = null
                        status = "Recap voice track removed from this project."
                    }) { Text("Remove recap voice track") }
                }
                OutlinedButton(enabled = !busy && apiKey.isNotBlank() && videoUri != null, onClick = {
                    busy = true; status = "Extracting soundtrack and transcribing with Gemini…"
                    scope.launch {
                        try {
                            val result = withContext(Dispatchers.IO) { transcribeVideoAudio(context, videoUri!!, apiKey, language) }
                            audioTranscript = result.first
                            subtitleDraft = result.second
                            notes = if (notes.isBlank()) "Audio transcript:\n" + result.first else notes + "\n\nAudio transcript:\n" + result.first
                            status = "Audio transcription and timestamped subtitle draft complete. Check the SRT before export."
                        } catch (e: Exception) { status = "Audio transcription failed: " + (e.message ?: "Unknown error") }
                        finally { busy = false }
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("Transcribe soundtrack + timed subtitles") }
                Button(enabled = !busy && apiKey.isNotBlank() && videoUri != null, onClick = {
                    busy = true; status = "Analysing video frames with Gemini…"
                    scope.launch {
                        try {
                            val uri = videoUri!!
                            notes = withContext(Dispatchers.IO) { analyseVideo(context, uri, apiKey, language) }
                            status = "Video scene analysis complete. Review the scene notes, then generate the recap."
                        } catch (e: Exception) { status = "Video analysis failed: " + (e.message ?: "Unknown error") }
                        busy = false
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("AI analyse video scenes") }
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
                if (subtitleDraft.isNotBlank()) {
                    Text("EDIT TIMED SUBTITLES (SRT)", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(value = subtitleDraft, onValueChange = { subtitleDraft = it },
                        label = { Text("Review and correct subtitle timestamps and text") },
                        minLines = 6, modifier = Modifier.fillMaxWidth())
                    Text("You can correct the generated SRT here before exporting it.", style = MaterialTheme.typography.bodySmall)
                }
                if (audioTranscript.isNotBlank()) {
                    Text("AUDIO TRANSCRIPT", style = MaterialTheme.typography.titleMedium)
                    Text(audioTranscript)
                    Text(if (subtitleDraft.isNotBlank()) "Timestamped SRT draft ready for review and export." else "No SRT cues were returned; recap subtitles use estimated timings.", style = MaterialTheme.typography.bodySmall)
                }
                if (subtitleDraft.isNotBlank()) {
                    OutlinedButton(enabled = !busy, onClick = { subtitleSaver.launch("Raj-Timed-Subtitles.srt") },
                        modifier = Modifier.fillMaxWidth()) { Text("Export reviewed timed SRT") }
                }
                if (recap.isNotBlank()) {
                    Text("RECAP SCRIPT", style = MaterialTheme.typography.titleMedium)
                    Text(recap)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(onClick = {
                            val locale = if (language == "မြန်မာ") Locale("my", "MM") else Locale.US
                            val result = tts.value?.setLanguage(locale)
                            if (result != null && result >= TextToSpeech.LANG_AVAILABLE) tts.value?.speak(recap, TextToSpeech.QUEUE_FLUSH, null, "raj-recap")
                            else status = "Voice not available. Install this language in Android TTS settings."
                        }, modifier = Modifier.weight(1f)) { Text("Play voice") }
                        OutlinedButton(enabled = !busy, onClick = {
                            voiceSaver.launch("Raj-Recap-Voice.wav")
                        }, modifier = Modifier.weight(1f)) { Text("Export voice audio") }
                    }
                }
                Text("Current capabilities: multi-clip sequential timeline with reorder/remove, Gemini visual scene analysis and audio transcription, recap generation, Burmese/English Android TTS, editable SRT draft, and MP4 export with optional recap voice and background-music tracks. Export supports 9:16 or 16:9, 100/125/150% crop zoom, 30/60 fps maximum frame-rate setting, and independent source/narration/music volume controls. Subtitle timestamps are AI estimates and require review; recap narration is an overlay, not dialogue-aligned dubbing. Music fade-in and fade-out are supported. Video transitions and a full multi-track editing UI are not implemented yet.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}




private fun transcribeVideoAudio(context: android.content.Context, uri: Uri, key: String, language: String): Pair<String, String> {
    val extractor = MediaExtractor()
    val audioFile = java.io.File(context.cacheDir, "raj-audio-" + System.currentTimeMillis() + ".m4a")
    var muxer: MediaMuxer? = null
    try {
        extractor.setDataSource(context, uri, null)
        var sourceTrack = -1
        var format: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val candidate = extractor.getTrackFormat(i)
            val mime = candidate.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/")) { sourceTrack = i; format = candidate; break }
        }
        if (sourceTrack < 0 || format == null) throw IllegalStateException("No audio track found in this video")
        extractor.selectTrack(sourceTrack)
        muxer = MediaMuxer(audioFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val targetTrack = muxer.addTrack(format)
        muxer.start()
        val buffer = java.nio.ByteBuffer.allocate(1024 * 1024)
        val info = android.media.MediaCodec.BufferInfo()
        while (true) {
            buffer.clear()
            val size = extractor.readSampleData(buffer, 0)
            if (size < 0) break
            info.offset = 0
            info.size = size
            info.presentationTimeUs = extractor.sampleTime
            val sampleFlags = extractor.sampleFlags
            check((sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED) == 0) {
                "Encrypted audio tracks cannot be remuxed for transcription."
            }
            info.flags = 0
            if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                info.flags = info.flags or android.media.MediaCodec.BUFFER_FLAG_KEY_FRAME
            }
            if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0) {
                info.flags = info.flags or android.media.MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
            }
            muxer.writeSampleData(targetTrack, buffer, info)
            extractor.advance()
            if (audioFile.length() > 13L * 1024L * 1024L) throw IllegalStateException("Audio exceeds 13 MB. Choose a shorter video.")
        }
        muxer.stop()
        val languageName = if (language == "မြန်မာ") "Burmese (Myanmar)" else "English"
        val prompt = "Transcribe all audible speech in " + languageName + ". Return a TRANSCRIPT section and an SRT section only. The SRT must use valid SubRip cues with HH:MM:SS,mmm timestamps, short readable lines, non-overlapping cues, and estimated timing aligned to the audio. Do not invent speech."
        val parts = org.json.JSONArray()
            .put(JSONObject().put("text", prompt))
            .put(JSONObject().put("inline_data", JSONObject().put("mime_type", "audio/mp4").put("data", Base64.encodeToString(audioFile.readBytes(), Base64.NO_WRAP))))
        val payload = JSONObject().put("contents", org.json.JSONArray().put(JSONObject().put("parts", parts)))
        val request = Request.Builder().url("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.8-flash:generateContent")
            .addHeader("x-goog-api-key", key).post(payload.toString().toRequestBody("application/json".toMediaType())).build()
        geminiHttpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IllegalStateException("Gemini HTTP " + response.code + ": " + body.take(300))
            val answer = JSONObject(body).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
            val transcript = answer.substringAfter("TRANSCRIPT", answer).substringBefore("SRT").trim()
            val srt = answer.substringAfter("SRT", "").trim().replace(Regex("^```(?:srt)?\\s*"), "").replace(Regex("\\s*```$"), "")
            return Pair(transcript, srt)
        }
    } finally { runCatching { muxer?.release() }; extractor.release(); audioFile.delete() }
}
private fun readAudioDurationMs(context: android.content.Context, uri: Uri): Long {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            ?.takeIf { it > 0L } ?: throw IllegalStateException("Could not read background music duration")
    } finally {
        retriever.release()
    }
}

private fun readVideoDurationMs(context: android.content.Context, uri: Uri): Long {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            ?.takeIf { it > 0L } ?: throw IllegalStateException("Could not read video duration")
    } finally {
        retriever.release()
    }
}

private fun readVideoDurationSeconds(context: android.content.Context, uri: Uri): Long =
    (readVideoDurationMs(context, uri) / 1000L).coerceAtLeast(1L)

@UnstableApi
private suspend fun exportTrimmedVideo(context: android.content.Context, uris: List<Uri>, startMs: Long, endMs: Long, aspectRatio: String, fps: Int, zoom: String, narrationTrackFile: java.io.File?, musicTrackUri: Uri?, sourceVolume: Float, narrationVolume: Float, musicVolume: Float, musicFadeInMs: Long, musicFadeOutMs: Long): java.io.File =
    suspendCancellableCoroutine { continuation ->
        require(uris.isNotEmpty()) { "Add at least one clip to the timeline." }
        val durationMs = readVideoDurationMs(context, uris.first())
        require(startMs >= 0L) { "Start time cannot be negative." }
        require(endMs > startMs) { "End time must be greater than start time." }
        require(endMs <= durationMs) { "End time exceeds the first clip duration (" + (durationMs / 1000L) + "s)." }
        require(fps == 30 || fps == 60) { "Frame rate must be 30 or 60 fps." }
        val output = java.io.File(context.cacheDir, "raj-export-" + System.currentTimeMillis() + ".mp4")
        val timelineItems = uris.mapIndexed { index, clipUri ->
            val item = if (index == 0) MediaItem.Builder().setUri(clipUri).setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder().setStartPositionMs(startMs).setEndPositionMs(endMs).build()
            ).build() else MediaItem.fromUri(clipUri)
            val width = if (aspectRatio == "9:16") 1080 else 1920
            val height = if (aspectRatio == "9:16") 1920 else 1080
            val zoomFactor = when (zoom) { "125%" -> 1.25f; "150%" -> 1.5f; else -> 1.0f }
            val videoEffects = buildList {
                add(Presentation.createForWidthAndHeight(width, height, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP))
                if (zoomFactor > 1.0f) add(ScaleAndRotateTransformation.Builder().setScale(zoomFactor, zoomFactor).build())
            }
            EditedMediaItem.Builder(item).setEffects(Effects(createVolumeProcessors(sourceVolume), videoEffects)).setFrameRate(fps).build()
        }
        val transformer = Transformer.Builder(context).addListener(object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                if (continuation.isActive) continuation.resume(output)
            }
            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                output.delete()
                if (continuation.isActive) continuation.resumeWithException(exportException)
            }
        }).build()
        continuation.invokeOnCancellation { transformer.cancel(); output.delete() }
        try {
            val outputDurationMs = (endMs - startMs) + uris.drop(1).sumOf { readVideoDurationMs(context, it) }
            val voiceFile = narrationTrackFile?.takeIf { it.exists() && it.length() > 0L }
            val sequences = mutableListOf(EditedMediaItemSequence(timelineItems))
            if (voiceFile != null) {
                // Read the WAV duration before clipping: a clip end beyond the source duration
                // can make Transformer fail on some Android media implementations.
                val narrationDurationMs = readAudioDurationMs(context, Uri.fromFile(voiceFile))
                val narrationClipEndMs = minOf(narrationDurationMs, outputDurationMs)
                val narrationMediaItem = MediaItem.Builder().setUri(Uri.fromFile(voiceFile)).setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder().setStartPositionMs(0L).setEndPositionMs(narrationClipEndMs).build()
                ).build()
                val narrationItem = EditedMediaItem.Builder(narrationMediaItem).setEffects(Effects(createVolumeProcessors(narrationVolume), emptyList())).build()
                sequences.add(EditedMediaItemSequence(listOf(narrationItem)))
            }
            if (musicTrackUri != null) {
                // Only apply source clipping when metadata is readable. Never set an end time
                // beyond an unknown/short source duration.
                val detectedMusicDurationMs = runCatching { readAudioDurationMs(context, musicTrackUri) }.getOrNull()
                val musicDurationMs = detectedMusicDurationMs?.coerceAtMost(outputDurationMs) ?: outputDurationMs
                val musicMediaItem = if (detectedMusicDurationMs != null) {
                    MediaItem.Builder().setUri(musicTrackUri).setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder().setStartPositionMs(0L).setEndPositionMs(musicDurationMs).build()
                    ).build()
                } else {
                    MediaItem.fromUri(musicTrackUri)
                }
                val musicItem = EditedMediaItem.Builder(musicMediaItem)
                    .setEffects(Effects(createVolumeProcessors(musicVolume, musicDurationMs, musicFadeInMs, musicFadeOutMs), emptyList())).build()
                sequences.add(EditedMediaItemSequence(listOf(musicItem)))
            }
            require(sequences.isNotEmpty()) { "No media sequence to export." }
            val composition = Composition.Builder(sequences.first(), *sequences.drop(1).toTypedArray()).build()
            transformer.start(composition, output.absolutePath)
        } catch (e: Exception) { output.delete(); if (continuation.isActive) continuation.resumeWithException(e) }
    }

@androidx.media3.common.util.UnstableApi
private fun createVolumeProcessors(volume: Float, durationMs: Long = 0L, fadeInMs: Long = 0L, fadeOutMs: Long = 0L): List<androidx.media3.common.audio.AudioProcessor> {
    val processors = mutableListOf<androidx.media3.common.audio.AudioProcessor>()
    val gain = volume.coerceIn(0f, 1.5f)
    if (gain != 1f) {
        val mixer = ChannelMixingAudioProcessor()
        for (channels in 1..6) mixer.putChannelMixingMatrix(ChannelMixingMatrix.create(channels, channels).scaleBy(gain))
        processors.add(mixer)
    }
    val safeDurationMs = durationMs.coerceAtLeast(0L)
    val safeFadeInMs = fadeInMs.coerceAtLeast(0L).coerceAtMost(safeDurationMs / 2L)
    val safeFadeOutMs = fadeOutMs.coerceAtLeast(0L).coerceAtMost(safeDurationMs / 2L)
    if (safeDurationMs > 0L && (safeFadeInMs > 0L || safeFadeOutMs > 0L)) {
        val builder = DefaultGainProvider.Builder(1f)
        if (safeFadeInMs > 0L) builder.addFadeAt(0L, safeFadeInMs * 1000L, DefaultGainProvider.FADE_IN_LINEAR)
        if (safeFadeOutMs > 0L) builder.addFadeAt((safeDurationMs - safeFadeOutMs) * 1000L, safeFadeOutMs * 1000L, DefaultGainProvider.FADE_OUT_LINEAR)
        processors.add(GainProcessor(builder.build()))
    }
    return processors
}

private fun testGemini(key: String): String {
    val payload = JSONObject().put("contents", org.json.JSONArray().put(
        JSONObject().put("parts", org.json.JSONArray().put(
            JSONObject().put("text", "Reply with exactly: CONNECTION_OK")))))
    val request = Request.Builder()
        .url("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.8-flash:generateContent")
        .addHeader("x-goog-api-key", key)
        .post(payload.toString().toRequestBody("application/json".toMediaType())).build()
    geminiHttpClient.newCall(request).execute().use { response ->
        val body = response.body?.string().orEmpty()
        if (!response.isSuccessful) throw IllegalStateException("Gemini HTTP " + response.code + ": " + body.take(240))
        val text = JSONObject(body).getJSONArray("candidates").getJSONObject(0)
            .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
        return "Gemini API connected successfully: " + text.trim()
    }
}

private fun analyseVideo(context: android.content.Context, uri: Uri, key: String, language: String): String {
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(context, uri)
        val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            ?: throw IllegalStateException("Could not read video duration")
        if (durationMs <= 0L) throw IllegalStateException("Video has no readable duration")
        val parts = org.json.JSONArray()
        val outputLanguage = if (language == "မြန်မာ") "Burmese (Myanmar)" else "English"
        parts.put(JSONObject().put("text",
            "Analyse these sampled frames from one video in " + outputLanguage + ". Write in chronological order. Describe visible actions, locations, characters, objects, and scene changes. Label each frame with its approximate timestamp. Do not claim dialogue or audio content because only images are supplied. Be precise and do not invent details."))
        val count = 8
        for (i in 0 until count) {
            val timeMs = durationMs * i / (count - 1)
            val bitmap = retriever.getFrameAtTime(timeMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: continue
            val targetWidth = minOf(bitmap.width, 768)
            val scaled = Bitmap.createScaledBitmap(bitmap, targetWidth,
                (bitmap.height.toFloat() * targetWidth / bitmap.width).toInt().coerceAtLeast(1), true)
            val bytes = java.io.ByteArrayOutputStream().use { stream ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 72, stream)
                stream.toByteArray()
            }
            if (scaled !== bitmap) scaled.recycle()
            bitmap.recycle()
            parts.put(JSONObject().put("text", "Frame " + (i + 1) + ", approx " + (timeMs / 1000) + "s"))
            parts.put(JSONObject().put("inline_data", JSONObject()
                .put("mime_type", "image/jpeg")
                .put("data", Base64.encodeToString(bytes, Base64.NO_WRAP))))
        }
        if (parts.length() <= 1) throw IllegalStateException("Could not extract video frames")
        val payload = JSONObject().put("contents", org.json.JSONArray().put(JSONObject().put("parts", parts)))
        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.8-flash:generateContent")
            .addHeader("x-goog-api-key", key)
            .post(payload.toString().toRequestBody("application/json".toMediaType())).build()
        geminiHttpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IllegalStateException("Gemini HTTP " + response.code + ": " + body.take(300))
            return JSONObject(body).getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
        }
    } finally { retriever.release() }
}

private fun generateRecap(key: String, notes: String, language: String): String {
    val outputLanguage = if (language == "မြန်မာ") "Burmese (Myanmar)" else "English"
    val prompt = "Create an engaging movie recap script in $outputLanguage from the supplied scene notes. Preserve the order, do not invent scenes or facts, and write natural narration. Notes:\n$notes"
    val json = JSONObject().put("contents", org.json.JSONArray().put(JSONObject().put("parts",
        org.json.JSONArray().put(JSONObject().put("text", prompt)))))
    val request = Request.Builder()
        .url("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.8-flash:generateContent")
        .addHeader("x-goog-api-key", key)
        .post(json.toString().toRequestBody("application/json".toMediaType())).build()
    geminiHttpClient.newCall(request).execute().use { response ->
        val body = response.body?.string().orEmpty()
        if (!response.isSuccessful) throw IllegalStateException("Gemini HTTP ${response.code}: ${body.take(300)}")
        val root = JSONObject(body)
        return root.getJSONArray("candidates").getJSONObject(0).getJSONObject("content")
            .getJSONArray("parts").getJSONObject(0).getString("text")
    }
}

private suspend fun synthesizeSpeechToFile(
    engine: TextToSpeech,
    text: String,
    output: java.io.File
): java.io.File = suspendCancellableCoroutine { continuation ->
    val utteranceId = "raj-file-" + System.currentTimeMillis()
    engine.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {}
        override fun onDone(id: String?) {
            if (id == utteranceId && continuation.isActive) continuation.resume(output)
        }
        @Deprecated("Deprecated in Android API")
        override fun onError(id: String?) {
            if (id == utteranceId && continuation.isActive) {
                continuation.resumeWithException(IllegalStateException("Text-to-speech synthesis failed."))
            }
        }
        override fun onError(id: String?, errorCode: Int) {
            if (id == utteranceId && continuation.isActive) {
                continuation.resumeWithException(IllegalStateException("Text-to-speech synthesis failed (code " + errorCode + ")."))
            }
        }
    })
    val result = engine.synthesizeToFile(text, android.os.Bundle(), output, utteranceId)
    if (result == TextToSpeech.ERROR && continuation.isActive) {
        continuation.resumeWithException(IllegalStateException("Text-to-speech engine rejected the synthesis request."))
    }
    continuation.invokeOnCancellation { output.delete() }
}

