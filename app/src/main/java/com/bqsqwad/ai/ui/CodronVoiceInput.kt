package com.bqsqwad.ai.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.bqsqwad.ai.core.DictationRecorder
import com.bqsqwad.ai.core.WorkspaceApiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * A12 — voice input in the BQ-Codron composer, reusing Main Chat dictation
 * (DictationRecorder + the same transcription call). Like Main Chat, a
 * recording is only transcribed when the person taps Transcribe.
 */
class CodronVoice internal constructor() {
    enum class Phase { Idle, Recording, Ready, Transcribing }
    var phase by mutableStateOf(Phase.Idle)
        internal set
    var seconds by mutableIntStateOf(0)
        internal set
    var level by mutableFloatStateOf(0f)
        internal set
    var error by mutableStateOf<String?>(null)
        internal set
    internal var start: () -> Unit = {}
    internal var stop: () -> Unit = {}
    internal var transcribe: () -> Unit = {}
    internal var cancel: () -> Unit = {}
}

@Composable
fun rememberCodronVoice(onText: (String) -> Unit): CodronVoice {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val voice = remember { CodronVoice() }
    var recorder by remember { mutableStateOf<DictationRecorder?>(null) }
    var wav by remember { mutableStateOf<ByteArray?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val latestOnText by rememberUpdatedState(onText)

    fun begin() {
        voice.error = null
        try {
            val r = DictationRecorder(context)
            recorder = r
            voice.seconds = 0
            voice.phase = CodronVoice.Phase.Recording
            r.start(onLevel = { voice.level = it }, onLimitReached = { voice.stop() })
            job = scope.launch {
                while (voice.phase == CodronVoice.Phase.Recording) { delay(1000); voice.seconds++ }
            }
        } catch (t: Throwable) {
            recorder = null
            voice.phase = CodronVoice.Phase.Idle
            voice.error = "The microphone could not start. Check microphone access and try again."
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) begin() else voice.error = "Allow microphone access to speak your request."
    }
    voice.start = {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) begin()
        else runCatching { permission.launch(Manifest.permission.RECORD_AUDIO) }
    }
    voice.stop = {
        val r = recorder
        recorder = null
        voice.level = 0f
        scope.launch {
            val bytes = runCatching { withContext(Dispatchers.IO) { r?.stop() ?: ByteArray(0) } }.getOrDefault(ByteArray(0))
            if (bytes.size <= 44) {
                voice.phase = CodronVoice.Phase.Idle
                voice.error = "No speech was recorded. Try again."
            } else {
                wav = bytes
                voice.seconds = ((bytes.size - 44 + 31_999) / 32_000).coerceIn(1, DictationRecorder.MAX_SECONDS)
                voice.phase = CodronVoice.Phase.Ready
            }
        }
    }
    voice.transcribe = {
        val audio = wav
        if (audio != null) {
            voice.phase = CodronVoice.Phase.Transcribing
            voice.error = null
            job = scope.launch {
                try {
                    val text = withTimeout(55_000L) { WorkspaceApiClient().transcribeAudioWav(audio, voice.seconds.coerceIn(1, 25)) }
                    wav = null
                    voice.phase = CodronVoice.Phase.Idle
                    if (text.isNotBlank()) latestOnText(text.trim()) else voice.error = "No words were heard. Try again."
                } catch (t: TimeoutCancellationException) {
                    voice.phase = CodronVoice.Phase.Ready
                    voice.error = "Transcription took too long. Try again or cancel."
                } catch (t: Throwable) {
                    voice.phase = CodronVoice.Phase.Ready
                    voice.error = safeUserFacingIssue(t, "Transcription could not be completed. Please retry.")
                }
            }
        }
    }
    voice.cancel = {
        job?.cancel()
        runCatching { recorder?.cancel() }
        recorder = null
        wav = null
        voice.level = 0f
        voice.phase = CodronVoice.Phase.Idle
    }
    DisposableEffect(Unit) { onDispose { runCatching { recorder?.cancel() } } }
    return voice
}

/** Microphone button for the composer row. */
@Composable
fun CodronVoiceButton(voice: CodronVoice, enabled: Boolean) {
    IconButton(
        onClick = { if (voice.phase == CodronVoice.Phase.Recording) voice.stop() else voice.start() },
        enabled = enabled && (voice.phase == CodronVoice.Phase.Idle || voice.phase == CodronVoice.Phase.Recording),
        modifier = Modifier.size(32.dp),
    ) {
        Icon(
            if (voice.phase == CodronVoice.Phase.Recording) Icons.Default.Stop else Icons.Default.Mic,
            if (voice.phase == CodronVoice.Phase.Recording) "Stop recording" else "Speak your request",
            tint = if (voice.phase == CodronVoice.Phase.Recording) Color(0xFFE5484D) else MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp),
        )
    }
}

/** Status strip shown above the text box while recording or transcribing. */
@Composable
fun CodronVoiceStatus(voice: CodronVoice) {
    val err = voice.error
    if (voice.phase == CodronVoice.Phase.Idle && err == null) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val t = "${voice.seconds / 60}:${(voice.seconds % 60).toString().padStart(2, '0')}"
            when (voice.phase) {
                CodronVoice.Phase.Recording -> {
                    LinearProgressIndicator(progress = { voice.level.coerceIn(0f, 1f) }, modifier = Modifier.weight(1f).height(4.dp), color = Color(0xFFE5484D))
                    Text("Listening… $t", style = MaterialTheme.typography.labelSmall, color = Color.Black)
                    TextButton(onClick = voice.stop) { Text("Stop") }
                }
                CodronVoice.Phase.Ready -> {
                    Text("Voice note ready · $t", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = Color.Black)
                    TextButton(onClick = voice.cancel) { Icon(Icons.Default.Close, null, Modifier.size(14.dp)); Text("Cancel") }
                    TextButton(onClick = voice.transcribe) { Icon(Icons.Default.Check, null, Modifier.size(14.dp)); Text("Transcribe") }
                }
                CodronVoice.Phase.Transcribing -> {
                    CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                    Text("Transcribing…", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = Color.Black)
                    TextButton(onClick = voice.cancel) { Text("Cancel") }
                }
                CodronVoice.Phase.Idle -> Spacer(Modifier.weight(1f))
            }
        }
        if (err != null) Text(err, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
    }
}
