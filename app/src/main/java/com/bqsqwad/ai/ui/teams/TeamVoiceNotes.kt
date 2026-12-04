package com.bqsqwad.ai.ui.teams

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** One attachment on a Team Chat message (voice note, photo, video or file). */
data class TeamAttachment(
    val id: String,
    val name: String,
    val mimeType: String,
    val url: String,
    val durationSec: Double? = null,
    val size: Long? = null,
) {
    val isAudio: Boolean get() = mimeType.lowercase().startsWith("audio/")
}

internal fun parseTeamAttachments(arr: JSONArray?): List<TeamAttachment> {
    if (arr == null) return emptyList()
    return buildList {
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("url")
            if (!url.startsWith("https://")) continue
            add(
                TeamAttachment(
                    id = o.optString("id"),
                    name = o.optString("name").ifBlank { "Attachment" },
                    mimeType = o.optString("mimeType"),
                    url = url,
                    durationSec = if (o.has("durationSec")) o.optDouble("durationSec").takeIf { !it.isNaN() } else null,
                    size = if (o.has("size")) o.optLong("size") else null,
                )
            )
        }
    }
}

/** Team Chat rates (credits), mirrored from the server for the price preview. */
internal object TeamMessagePricing {
    const val TEXT_LINE = 0.00003
    const val AUDIO_PER_30S = 0.00001

    fun textPrice(text: String): Double {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return 0.0
        return maxOf(1, trimmed.split(Regex("\\r\\n|\\r|\\n")).size) * TEXT_LINE
    }

    fun voicePrice(durationSec: Double): Double =
        maxOf(1, kotlin.math.ceil(maxOf(durationSec, 0.1) / 30.0).toInt()) * AUDIO_PER_30S
}

internal fun formatVoiceDuration(seconds: Double): String {
    val total = seconds.toInt().coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}

/** Records an AAC (.m4a) voice note into the app cache. */
internal class TeamVoiceRecorder(context: Context) {
    companion object { const val MAX_SECONDS = 5 * 60 }

    private val appContext = context.applicationContext
    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var startedAtMs = 0L

    val isRecording: Boolean get() = recorder != null

    fun start() {
        if (recorder != null) return
        val out = File(appContext.cacheDir, "team-voice-${UUID.randomUUID()}.m4a")
        val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(appContext) else @Suppress("DEPRECATION") MediaRecorder()
        try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioEncodingBitRate(64_000)
            r.setAudioSamplingRate(44_100)
            r.setMaxDuration(MAX_SECONDS * 1000)
            r.setOutputFile(out.absolutePath)
            r.prepare()
            r.start()
        } catch (t: Throwable) {
            runCatching { r.release() }
            out.delete()
            throw IllegalStateException("The microphone could not start. Check microphone access and try again.", t)
        }
        recorder = r
        file = out
        startedAtMs = System.currentTimeMillis()
    }

    fun elapsedSeconds(): Double =
        if (recorder == null) 0.0 else (System.currentTimeMillis() - startedAtMs) / 1000.0

    /** Stops recording and returns the file with its duration, or null if it was too short. */
    fun stop(): Pair<File, Double>? {
        val r = recorder ?: return null
        val out = file
        val duration = elapsedSeconds().coerceAtMost(MAX_SECONDS.toDouble())
        recorder = null
        file = null
        val ok = runCatching { r.stop() }.isSuccess
        runCatching { r.release() }
        if (!ok || out == null || !out.exists() || out.length() == 0L || duration < 0.5) {
            out?.delete()
            return null
        }
        return out to duration
    }

    fun cancel() {
        val r = recorder
        recorder = null
        if (r != null) {
            runCatching { r.stop() }
            runCatching { r.release() }
        }
        file?.delete()
        file = null
    }
}

/**
 * Uploads a voice note to the sender's own upload folder (the only path the
 * storage rules let a client write) and returns the attachment JSON the
 * Worker accepts. Teammates play it back from the tokenized download URL.
 */
internal suspend fun uploadTeamVoiceNote(file: File, teamId: String, durationSec: Double): JSONObject =
    withContext(Dispatchers.IO) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: error("Sign in required")
        val id = UUID.randomUUID().toString().replace("-", "").take(16)
        val safeTeam = teamId.replace(Regex("[^A-Za-z0-9_-]"), "").take(64).ifBlank { "team" }
        val ref = FirebaseStorage.getInstance().reference
            .child("users/$uid/uploads/team-audio/$safeTeam/$id.m4a")
        val metadata = StorageMetadata.Builder().setContentType("audio/mp4").build()
        com.google.android.gms.tasks.Tasks.await(ref.putFile(android.net.Uri.fromFile(file), metadata))
        val url = com.google.android.gms.tasks.Tasks.await(ref.downloadUrl).toString()
        JSONObject()
            .put("id", id)
            .put("name", "Voice Note")
            .put("mimeType", "audio/mp4")
            .put("url", url)
            .put("size", file.length())
            .put("durationSec", Math.round(durationSec * 10) / 10.0)
    }

/** Playable voice-note bubble with Play/Pause, a scrubber and the duration. */
@Composable
internal fun VoiceNoteBubble(attachment: TeamAttachment, modifier: Modifier = Modifier) {
    var player by remember(attachment.url) { mutableStateOf<MediaPlayer?>(null) }
    var preparing by remember(attachment.url) { mutableStateOf(false) }
    var playing by remember(attachment.url) { mutableStateOf(false) }
    var positionMs by remember(attachment.url) { mutableIntStateOf(0) }
    var durationMs by remember(attachment.url) {
        mutableIntStateOf(((attachment.durationSec ?: 0.0) * 1000).toInt())
    }
    var failed by remember(attachment.url) { mutableStateOf(false) }

    DisposableEffect(attachment.url) {
        onDispose {
            player?.let { runCatching { it.stop() }; it.release() }
            player = null
        }
    }
    LaunchedEffect(playing) {
        while (playing) {
            player?.let { p -> runCatching { positionMs = p.currentPosition } }
            delay(200)
        }
    }

    fun togglePlay() {
        val existing = player
        if (existing != null) {
            if (existing.isPlaying) { existing.pause(); playing = false } else { existing.start(); playing = true }
            return
        }
        preparing = true
        failed = false
        val p = MediaPlayer()
        p.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
        p.setOnPreparedListener {
            preparing = false
            if (it.duration > 0) durationMs = it.duration
            it.start()
            playing = true
        }
        p.setOnCompletionListener {
            playing = false
            positionMs = 0
            runCatching { it.seekTo(0) }
        }
        p.setOnErrorListener { mp, _, _ ->
            preparing = false
            playing = false
            failed = true
            mp.release()
            player = null
            true
        }
        try {
            p.setDataSource(attachment.url)
            p.prepareAsync()
            player = p
        } catch (_: Throwable) {
            p.release()
            preparing = false
            failed = true
        }
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
        modifier = modifier.widthIn(min = 200.dp, max = 300.dp),
    ) {
        Row(
            Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { togglePlay() }, enabled = !preparing) {
                if (preparing) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(
                        if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (playing) "Pause voice note" else "Play voice note",
                    )
                }
            }
            Column(Modifier.weight(1f)) {
                Slider(
                    value = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f,
                    onValueChange = { fraction ->
                        val target = (fraction * durationMs).toInt()
                        positionMs = target
                        player?.let { runCatching { it.seekTo(target) } }
                    },
                    enabled = player != null && durationMs > 0,
                    modifier = Modifier.height(24.dp),
                )
                Text(
                    if (failed) "Voice note could not be played"
                    else "${formatVoiceDuration(positionMs / 1000.0)} / ${formatVoiceDuration(durationMs / 1000.0)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
