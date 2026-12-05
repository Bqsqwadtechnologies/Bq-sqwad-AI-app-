package com.bqsqwad.ai.core

import com.bqsqwad.ai.ui.userMessage
import android.app.*
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Base64
import android.graphics.BitmapFactory
import androidx.core.app.NotificationCompat
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.atomic.AtomicBoolean

data class LiveMediaUiState(
    val active: Boolean = false,
    val mode: String = "",
    val status: String = "stopped",
    val answer: String = "",
    val smartMode: Boolean = false,
    val audioLevel: Float = 0f,
    val microphoneLevel: Float = 0f,
    val microphoneMuted: Boolean = false,
    val outputAudioLevel: Float = 0f,
    val onlineBroadcast: Boolean = false,
    val log: List<String> = emptyList()
)

class LiveMediaForegroundService : Service() {
    companion object {
        const val EXTRA_MODE = "mode"
        const val EXTRA_PROMPT = "prompt"
        const val EXTRA_LENS = "lens"
        const val EXTRA_PROJECTION_DATA = "projection_data"
        const val EXTRA_WIDTH = "width"
        const val EXTRA_HEIGHT = "height"
        const val EXTRA_DENSITY = "density"
        const val EXTRA_LIVE_SESSION_ID = "live_session_id"
        const val EXTRA_RIGHTS_ID = "rights_id"
        const val EXTRA_LIVE_ENDPOINT = "live_endpoint"
        const val EXTRA_VOICE = "voice"
        const val EXTRA_SMART_MODE = "smart_mode"
        const val EXTRA_MODEL_REGISTRY_ID = "model_registry_id"
        const val EXTRA_YOUTUBE_ACCOUNT_ID = "youtube_account_id"
        const val EXTRA_YOUTUBE_BROADCAST_ID = "youtube_broadcast_id"
        const val EXTRA_ORGANIZATION_MODE = "organization_mode"
        const val ACTION_STOP = "stop"
        const val MODE_CAMERA = "camera"
        const val MODE_VOICE = "voice"
        const val MODE_SCREEN = "screen"
                private const val CHANNEL_ID = "bq_live_media"
        private const val NOTIFICATION_ID = 4101
        private const val PREFS = "bq_live_media"
        private val _uiState = MutableStateFlow(LiveMediaUiState())
        val uiState: StateFlow<LiveMediaUiState> = _uiState
        @Volatile private var instance: LiveMediaForegroundService? = null
        fun submitVisualFrame(bytes: ByteArray) { instance?.visualVoice?.sendVisualFrame(bytes) }
        fun setMicrophoneMuted(muted: Boolean) { instance?.setLiveMicrophoneMuted(muted) }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val analyzing = AtomicBoolean(false)
    private var screenSession: ScreenCaptureSession? = null
    private var mode = ""
    private var prompt = "Describe what is visible."
    private var lens = android.hardware.camera2.CameraCharacteristics.LENS_FACING_BACK
    private var realtimeVoice: RealtimeVoiceSession? = null
    private var visualVoice: RealtimeVoiceSession? = null
    private var liveSessionId: String? = null
    private var liveSessionMode = "voice"
    @Volatile private var liveSessionStartedAt = 0L
    @Volatile private var liveSessionFailureReported = false
    private var rightsId: String? = null
    private var liveEndpoint: String? = null
    private var organizationStreamer: OrganizationLiveStreamer? = null
    private var youtubeAccountId: String? = null
    private var youtubeBroadcastId: String? = null
    private var organizationMode = false
    private var organizationLiveMode = "host_only"
    private var lastVisualFrameAt = 0L
    private var voice = "marin"
    private var smartMode = false

    private fun setLiveMicrophoneMuted(muted: Boolean) {
        realtimeVoice?.setMicrophoneMuted(muted)
        visualVoice?.setMicrophoneMuted(muted)
        _uiState.value = _uiState.value.copy(microphoneMuted = muted, microphoneLevel = if (muted) 0f else _uiState.value.microphoneLevel)
        appendLog(if (muted) "Microphone muted by user." else "Microphone unmuted by user.")
    }
    private fun webSearchEnabledForAccount(): Boolean = getSharedPreferences("bq_sqwad_user_" + (com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid ?: "guest"), Context.MODE_PRIVATE).getBoolean("web_search_enabled", true)

    private fun switchSmartMode(enabled: Boolean) {
        if (smartMode == enabled) return
        smartMode = enabled
        serviceScope.launch {
            if (mode == MODE_VOICE) {
                val previous = realtimeVoice
                realtimeVoice = null
                previous?.stop()
                delay(250L)
                startVoice()
            } else {
                val previous = visualVoice
                visualVoice = null
                visualVoiceReady.set(false)
                previous?.stop()
                delay(250L)
                runCatching { startVisualVoice() }
                    .onFailure { writeError("Smart Practice could not switch modes. Please restart the live session."); stopSelf() }
            }
        }
    }
    private var modelRegistryId: String? = null
    private var organizationBillingJob: Job? = null
    private var realtimeBillingJob: Job? = null
    private var voiceConnectionWatchdog: Job? = null
    private var visualVoiceConnectionWatchdog: Job? = null
    private val visualVoiceReady = AtomicBoolean(false)

    override fun onCreate() {
        super.onCreate()
        instance = this
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            createNotificationChannel()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val requestedMode = intent?.getStringExtra(EXTRA_MODE).orEmpty()
        if (requestedMode.isNotBlank()) setLiveMicrophoneMuted(false)
        if (requestedMode.isNotBlank()) mode = requestedMode
        prompt = intent?.getStringExtra(EXTRA_PROMPT)?.takeIf { it.isNotBlank() } ?: prompt
        lens = intent?.getIntExtra(EXTRA_LENS, lens) ?: lens
        liveSessionId = intent?.getStringExtra(EXTRA_LIVE_SESSION_ID)?.trim()?.takeIf { it.isNotBlank() } ?: liveSessionId
        rightsId = intent?.getStringExtra(EXTRA_RIGHTS_ID)?.trim()?.takeIf { it.isNotBlank() } ?: rightsId
        liveEndpoint = intent?.getStringExtra(EXTRA_LIVE_ENDPOINT)?.trim()?.takeIf { it.isNotBlank() } ?: liveEndpoint
        voice = intent?.getStringExtra(EXTRA_VOICE)?.trim()?.takeIf { it.isNotBlank() } ?: voice
        smartMode = intent?.getBooleanExtra(EXTRA_SMART_MODE, smartMode) ?: smartMode
        modelRegistryId = intent?.getStringExtra(EXTRA_MODEL_REGISTRY_ID)?.trim()?.takeIf { it.isNotBlank() }
        youtubeAccountId = intent?.getStringExtra(EXTRA_YOUTUBE_ACCOUNT_ID)?.trim()?.takeIf { it.isNotBlank() } ?: youtubeAccountId
        youtubeBroadcastId = intent?.getStringExtra(EXTRA_YOUTUBE_BROADCAST_ID)?.trim()?.takeIf { it.isNotBlank() } ?: youtubeBroadcastId
        organizationMode = intent?.getBooleanExtra(EXTRA_ORGANIZATION_MODE, organizationMode) ?: organizationMode
        organizationLiveMode = intent?.getStringExtra("organization_live_mode")?.trim()?.takeIf { it.isNotBlank() } ?: organizationLiveMode

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(com.bqsqwad.ai.R.drawable.bq_notification_mark)
            .setLargeIcon(BitmapFactory.decodeResource(resources, com.bqsqwad.ai.R.drawable.bq_notification_white_logo))
            .setContentTitle("BQ Sqwad AI")
            .setContentText(when (mode) {
                MODE_CAMERA -> "Live camera is active"
                MODE_SCREEN -> "Screen viewer is active"
                else -> "Live voice is active"
            })
            .setCategory(Notification.CATEGORY_SERVICE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(
                NotificationCompat.Action.Builder(
                    android.R.drawable.ic_menu_close_clear_cancel,
                    "Stop",
                    PendingIntent.getService(this, 4102, Intent(this, LiveMediaForegroundService::class.java).setAction(ACTION_STOP),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                ).build()
            )
            .build()

        val type = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && mode == MODE_CAMERA ->
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && mode == MODE_SCREEN ->
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            else -> 0
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, type)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (error: SecurityException) {
            // A revoked camera/microphone permission or platform FGS restriction
            // must end this optional live feature, not terminate the app process.
            reportTimelineFailure(mode, "foreground_service_permission_denied")
            stopSelf(startId)
            return START_NOT_STICKY
        } catch (error: RuntimeException) {
            // Covers invalid/missing FGS type declarations on newer Android releases.
            reportTimelineFailure(mode, "foreground_service_start_rejected")
            stopSelf(startId)
            return START_NOT_STICKY
        }

        when (mode) {
            MODE_CAMERA -> startCamera()
            MODE_SCREEN -> startScreen(intent)
            MODE_VOICE -> startVoice()
        }
        return START_NOT_STICKY
    }

    private fun reportTimelineFailure(sessionMode: String, code: String, status: String = "failed") {
        if (status == "failed" || status == "error") liveSessionFailureReported = true
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                WorkspaceApiClient().reportLiveSessionTimeline(
                    mode = sessionMode,
                    status = status,
                    code = code.filter { it.isLetterOrDigit() || it == '.' || it == '_' || it == '-' }.take(80)
                )
            }
        }
    }

    private fun shouldEndLiveSessionCommand(speaker: String, text: String): Boolean {
        val normalized = text.lowercase().replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()
        if (speaker.equals("You", ignoreCase = true)) {
            return normalized in setOf("stop", "stop now", "stop talking", "end it", "end this", "end session", "end the session", "stop session", "stop the session", "disconnect", "close live", "close the live session") ||
                listOf("end live voice", "stop live voice", "end live camera", "stop live camera", "end live session", "stop live session", "turn off live voice", "turn off live camera", "end this live session", "stop this live session", "stop the live session", "end the live session").any(normalized::contains)
        }
        if (speaker.equals("BQ Sqwad AI", ignoreCase = true)) {
            return listOf("i am ending this live session now", "i'm ending this live session now", "i will end this live session now", "i'll end this live session now", "i am stopping the live camera now", "i'm stopping the live camera now", "i am ending the live voice session now", "i'm ending the live voice session now").any(normalized::contains)
        }
        return false
    }

    private fun startVoice() {
        if (realtimeVoice != null) return
        liveSessionMode = "voice"
        liveSessionStartedAt = 0L
        liveSessionFailureReported = false
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            reportTimelineFailure("voice", "microphone_permission_missing")
            writeError("Microphone permission is required.")
            stopSelf()
            return
        }
        serviceScope.launch {
            try {
                val config = WorkspaceApiClient().realtimeSession(voice, mode = "voice", modelRegistryId = modelRegistryId)
                val secret = config.optString("clientSecret").takeIf { it.isNotBlank() }
                    ?: throw IllegalStateException(config.optString("error", "Realtime voice session could not be created."))
                val model = config.optString("model").takeIf { it.isNotBlank() }
                    ?: throw IllegalStateException("The server did not return the realtime model for this session.")
                val sessionVoice = config.optString("voice").takeIf { it.isNotBlank() }
                    ?: throw IllegalStateException("The server did not return the realtime voice for this session.")
                withContext(Dispatchers.Main) {
                    realtimeVoice = RealtimeVoiceSession(
                        context = this@LiveMediaForegroundService,
                        clientSecret = secret,
                        model = model,
                        voice = sessionVoice,
                        allowWebSearch = webSearchEnabledForAccount(),
                        silentTextMode = smartMode,
                        onEndSessionCommand = { stopSelf() },
                        onSmartModeCommand = { enabled -> switchSmartMode(enabled) },
                        onState = { state ->
                            writeState(true, state)
                            if (state.lowercase() in setOf("connected", "listening", "speaking")) {
                                if (liveSessionStartedAt == 0L) liveSessionStartedAt = System.currentTimeMillis()
                                voiceConnectionWatchdog?.cancel()
                                voiceConnectionWatchdog = null
                            }
                        },
                        onError = { error -> reportTimelineFailure("voice", "live_voice_runtime_error"); writeError(error); stopSelf() },
                        onAudioLevel = { level -> updateAudioLevel(level) },
                        onOutputAudioLevel = { level -> updateOutputAudioLevel(level) },
                        onTranscript = { speaker, text ->
                            appendLog("$speaker: $text")
                            if (shouldEndLiveSessionCommand(speaker, text)) {
                                appendLog("Ending live session by voice command.")
                                stopSelf()
                            }
                        },
                        onDiagnostic = { detail -> appendLog(detail) }
                    ).also { it.start() }
                    startRealtimeBillingHeartbeat(MODE_VOICE)
                }
            } catch (t: Throwable) {
                reportTimelineFailure("voice", "realtime_session_create_failed")
                writeError(t.userMessage("Realtime voice could not start."))
                stopSelf()
            }
        }
        writeState(true, "connecting")
        voiceConnectionWatchdog?.cancel()
        voiceConnectionWatchdog = serviceScope.launch {
            delay(25_000L)
            val current = _uiState.value
            if (current.active &&
                current.mode == MODE_VOICE &&
                current.status.lowercase() in setOf("connecting", "configuring")
            ) {
                writeError("The live voice connection timed out. Check your connection and try again.")
                stopSelf()
            }
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "BQ Sqwad AI live sessions", NotificationManager.IMPORTANCE_LOW)
        channel.description = "Visible status for active BQ Sqwad AI live sessions."
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private suspend fun startVisualVoice() {
        if (visualVoice != null) return
        visualVoiceReady.set(false)
        visualVoiceConnectionWatchdog?.cancel()
        val sessionMode = when (mode) { MODE_CAMERA -> "camera"; MODE_SCREEN -> "screen"; else -> "voice" }
        liveSessionMode = sessionMode
        liveSessionStartedAt = 0L
        liveSessionFailureReported = false
        val config = WorkspaceApiClient().realtimeSession(voice, organization = organizationMode, mode = sessionMode, modelRegistryId = modelRegistryId)
        val secret = config.optString("clientSecret").takeIf { it.isNotBlank() }
            ?: throw IllegalStateException(config.optString("error", "AI voice session could not be created."))
        val model = config.optString("model").takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("The server did not return the realtime model for this session.")
        val sessionVoice = config.optString("voice").takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("The server did not return the realtime voice for this session.")
        withContext(Dispatchers.Main) {
            visualVoice = RealtimeVoiceSession(
                context = this@LiveMediaForegroundService,
                clientSecret = secret,
                model = model,
                voice = sessionVoice,
                allowWebSearch = webSearchEnabledForAccount(),
                silentTextMode = smartMode,
                onEndSessionCommand = { stopSelf() },
                onSmartModeCommand = { enabled -> switchSmartMode(enabled) },
                onState = { state ->
                    writeState(true, state)
                    if (state.lowercase() in setOf("connected", "listening", "speaking")) {
                        if (liveSessionStartedAt == 0L) liveSessionStartedAt = System.currentTimeMillis()
                        visualVoiceReady.set(true)
                        visualVoiceConnectionWatchdog?.cancel()
                        visualVoiceConnectionWatchdog = null
                    }
                },
                onError = { error -> reportTimelineFailure(sessionMode, if (sessionMode == "camera") "live_camera_runtime_error" else "screen_share_runtime_error"); writeError(error); stopSelf() },
                onAudioLevel = { level -> updateAudioLevel(level) },
                onOutputAudioLevel = { level -> updateOutputAudioLevel(level) },
                // Keep voice replies visible as well as audible so camera/screen sessions
                // have clear feedback when the user cannot hear the speaker.
                onTranscript = { speaker, text ->
                    appendLog("$speaker: $text")
                    if (speaker == "BQ Sqwad AI" && text.isNotBlank()) {
                        writeState(true, text)
                    }
                    if (shouldEndLiveSessionCommand(speaker, text)) {
                        appendLog("Ending live session by voice command.")
                        stopSelf()
                    }
                }
            ).also { it.start() }
            visualVoiceConnectionWatchdog = serviceScope.launch {
                delay(25_000L)
                if (visualVoice != null && !visualVoiceReady.get()) {
                    reportTimelineFailure(sessionMode, "live_session_timeout")
                    writeError("The live camera AI connection timed out. Check your connection and try again.")
                    stopSelf()
                }
            }
            startRealtimeBillingHeartbeat(sessionMode)
        }
    }

    private fun startRealtimeBillingHeartbeat(sessionMode: String) {
        if (organizationMode || realtimeBillingJob?.isActive == true) return
        realtimeBillingJob = serviceScope.launch {
            while (isActive && (realtimeVoice != null || visualVoice != null)) {
                delay(30_000L)
                if (!isActive || (realtimeVoice == null && visualVoice == null)) break
                var heartbeat = runCatching { WorkspaceApiClient().realtimeHeartbeat(sessionMode, modelRegistryId, smartMode) }
                if (heartbeat.isFailure) {
                    delay(1_500L)
                    if (!isActive || (realtimeVoice == null && visualVoice == null)) break
                    heartbeat = runCatching { WorkspaceApiClient().realtimeHeartbeat(sessionMode, modelRegistryId, smartMode) }
                }
                val result = heartbeat.getOrNull()
                if (result == null) {
                    writeError("BQ Sqwad AI could not verify the live session status after retry. Please retry the session.")
                    stopSelf()
                    return@launch
                }
                if (!result.optBoolean("ok", false)) {
                    // A server-authoritative zero-charge/free session must not be stopped
                    // merely because the balance gate reports no debit to perform.
                    val explicitlyFree = result.optBoolean("free", false) ||
                        result.optBoolean("noCharge", false) ||
                        (result.has("chargeAmount") && result.optDouble("chargeAmount", -1.0) == 0.0) ||
                        (result.has("creditsPerMinute") && result.optDouble("creditsPerMinute", -1.0) == 0.0 &&
                            result.optDouble("chargedCredits", 0.0) == 0.0)
                    if (explicitlyFree) continue
                    val code = result.optString("code").lowercase()
                    val message = result.optString("error").lowercase()
                    val insufficient = code.contains("insufficient") || code.contains("out_of_credits") ||
                        message.contains("insufficient credits") || message.contains("out of credits")
                    writeError(
                        if (insufficient) "Your current usage allowance is unavailable. Open Plans & Billing to continue."
                        else "BQ Sqwad AI could not verify the live session status. Please retry the session."
                    )
                    stopSelf()
                    return@launch
                }
            }
        }
    }

    private fun startCamera() {
        if (organizationStreamer != null) return
        if (checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            reportTimelineFailure("camera", "camera_permission_missing")
            writeError("Camera permission is required.")
            stopSelf()
            return
        }
        val endpoint = liveEndpoint
        if (!endpoint.isNullOrBlank()) {
            val broadcaster = OrganizationLiveStreamer(
                this,
                onState = { state -> writeState(state == "live" || state == "connecting", state) },
                onError = { writeError(it) }
            )
            organizationStreamer = broadcaster
            serviceScope.launch {
                try {
                    startVisualVoice()
                    broadcaster.startCamera(endpoint, lens)
                    val accountId = youtubeAccountId
                    val broadcastId = youtubeBroadcastId
                    if (organizationMode && !liveSessionId.isNullOrBlank()) {
                        val billing = WorkspaceApiClient().organizationLiveBillingStart(
                            org.json.JSONObject()
                                .put("sessionId", liveSessionId)
                                .put("accountId", accountId.orEmpty())
                                .put("broadcastId", broadcastId.orEmpty())
                                .put("mode", organizationLiveMode)
                        )
                        if (!billing.optString("status").equals("active", ignoreCase = true)) {
                            throw IllegalStateException("Organization live billing could not start.")
                        }
                    }
                    if (!accountId.isNullOrBlank() && !broadcastId.isNullOrBlank()) {
                        runCatching { WorkspaceApiClient().transitionYouTubeLive(accountId, broadcastId, "live") }
                            .onFailure { throw IllegalStateException("YouTube could not transition to live: " + (it.userMessage("transition failed"))) }
                    }
                    if (organizationMode) startOrganizationBillingHeartbeat()
                    writeState(true, "live")
                } catch (t: Throwable) {
                    organizationStreamer = null
                    reportTimelineFailure("camera", "live_camera_runtime_error")
                    writeError(t.userMessage("Live broadcaster could not start."))
                    stopSelf()
                }
            }
            return
        }

        // Camera preview stays in Compose; this foreground service owns the audio-only AI session.
        serviceScope.launch {
            runCatching { startVisualVoice() }
                .onFailure { writeError(it.userMessage("AI camera voice could not start.")); stopSelf() }
        }
        writeState(true, "active")
    }

    private fun startOrganizationBillingHeartbeat() {
        if (organizationBillingJob?.isActive == true) return
        val sessionId = liveSessionId ?: return
        organizationBillingJob = serviceScope.launch {
            var failures = 0
            while (isActive && liveSessionId == sessionId) {
                try {
                    val result = WorkspaceApiClient().organizationLiveBillingHeartbeat(
                        sessionId,
                        youtubeAccountId.orEmpty(),
                        youtubeBroadcastId.orEmpty()
                    )
                    failures = 0
                    val action = result.optString("action", "continue")
                    if (action == "stop") {
                        writeError(result.optString("message", "Organization live billing stopped the stream."))
                        stopSelf()
                        break
                    }
                    val interval = result.optInt("billingIntervalSeconds", 10).coerceIn(5, 60)
                    delay(interval * 1000L)
                } catch (t: Throwable) {
                    failures += 1
                    if (failures >= 2) {
                        writeError("Organization billing connection was lost. The live stream was stopped to prevent unbilled usage.")
                        stopSelf()
                        break
                    }
                    delay(5000L)
                }
            }
        }
    }

    private fun startScreen(intent: Intent?) {
        if (screenSession != null) return
        val data = if (Build.VERSION.SDK_INT >= 33) intent?.getParcelableExtra(EXTRA_PROJECTION_DATA, Intent::class.java)
            else @Suppress("DEPRECATION") intent?.getParcelableExtra(EXTRA_PROJECTION_DATA)
        if (data == null) {
            reportTimelineFailure("screen", "screen_capture_permission_missing")
            writeError("Android screen-capture permission data is missing.")
            stopSelf()
            return
        }
        val metrics = resources.displayMetrics
        val width = intent?.getIntExtra(EXTRA_WIDTH, metrics.widthPixels) ?: metrics.widthPixels
        val height = intent?.getIntExtra(EXTRA_HEIGHT, metrics.heightPixels) ?: metrics.heightPixels
        val density = intent?.getIntExtra(EXTRA_DENSITY, metrics.densityDpi) ?: metrics.densityDpi
        screenSession = runCatching {
            ScreenCaptureSession(this, onFrame = { bytes ->
                val now = System.currentTimeMillis()
                if (now - lastVisualFrameAt >= 1800L) {
                    lastVisualFrameAt = now
                    visualVoice?.sendVisualFrame(bytes)
                }
            }, onStopped = {
                writeState(false, "Screen sharing was stopped by Android or the user.")
                stopSelf()
            }).also { it.start(data, width, height, density) }
        }.onFailure {
            reportTimelineFailure("screen", "screen_share_runtime_error")
            writeError(it.userMessage("Screen sharing could not start."))
            stopSelf()
        }.getOrNull()
        if (screenSession != null) {
            serviceScope.launch {
                runCatching { startVisualVoice() }
                    .onFailure { reportTimelineFailure("screen", "screen_share_runtime_error"); writeError(it.userMessage("Screen voice could not start.")); stopSelf() }
            }
            writeState(true, "listening")
        }
    }

    private fun analyzeFrame(bytes: ByteArray, mimeType: String) {
        if (!analyzing.compareAndSet(false, true)) return
        val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
        serviceScope.launch {
            try {
                val policyPrompt = if (liveSessionId != null) {
                    "Analyze this live frame for protected broadcast content. Return ONLY JSON with protectedBroadcastDetected, confidence, and reason. Mark true only when the frame appears to show television, sports, movie, news, or other third-party protected programming being captured from a screen or TV."
                } else prompt
                val result = ChatApiClient().analyzeCameraFrame(policyPrompt, encoded, mimeType)
                if (liveSessionId == null) {
                    appendLog("Asked: $prompt")
                }
                appendLog("BQ Sqwad AI: ${result.text}")
                writeState(true, result.text)
                val sessionId = liveSessionId
                if (sessionId != null) {
                    val decision = runCatching {
                        val raw = result.text.substringAfter("{").substringBeforeLast("}")
                        org.json.JSONObject("{$raw}")
                    }.getOrNull()
                    if (decision?.optBoolean("protectedBroadcastDetected", false) == true) {
                        val confidence = decision.optDouble("confidence", 0.0).coerceIn(0.0, 1.0)
                        if (confidence >= 0.85) {
                            val response = WorkspaceApiClient().enforceLiveContentPolicy(
                                org.json.JSONObject()
                                    .put("sessionId", sessionId)
                                    .put("rightsId", rightsId)
                                    .put("protectedBroadcastDetected", true)
                                    .put("confidence", confidence)
                                    .put("detectionSource", "android_live_vision")
                            )
                            if (!response.optBoolean("allowed", true)) {
                                writeError(response.optString("message", "Live stream stopped by protected-content policy."))
                                stopSelf()
                                return@launch
                            }
                        }
                    }
                }
            } catch (t: Throwable) {
                writeError(t.userMessage("AI live analysis failed."))
            } finally {
                analyzing.set(false)
            }
        }
    }

    private fun writeState(active: Boolean, answer: String) {
        val previous = _uiState.value
        val previousStatus = previous.status
        val nextStatus = answer.ifBlank { if (active) "active" else "stopped" }
        val statusOnlyUpdate = smartMode && answer.trim().lowercase() in setOf(
            "active", "connecting", "configuring", "connected", "listening", "thinking",
            "speaking", "stopping", "stopped", "live"
        )
        // Keep the latest text answer visible while the transport status changes.
        val displayAnswer = if (statusOnlyUpdate && previous.answer.isNotBlank() &&
            previous.answer.trim().lowercase() !in setOf("active", "connecting", "configuring", "connected", "listening", "thinking", "speaking", "stopping", "stopped", "live")
        ) previous.answer else answer
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putBoolean("active", active)
            .putString("mode", mode)
            .putString("answer", displayAnswer)
            .apply()
        _uiState.value = previous.copy(
            active = active,
            mode = mode,
            status = nextStatus,
            answer = displayAnswer,
            smartMode = smartMode,
            onlineBroadcast = !liveEndpoint.isNullOrBlank()
        )
        if (nextStatus != previousStatus && nextStatus.lowercase() in setOf(
                "connecting", "configuring", "connected", "listening", "speaking", "stopping", "stopped"
            )
        ) appendLog("Session state: $nextStatus")
    }

    private fun updateAudioLevel(level: Float) {
        val input = level.coerceIn(0f, 1f)
        _uiState.value = _uiState.value.copy(
            microphoneLevel = input,
            audioLevel = maxOf(input, _uiState.value.outputAudioLevel)
        )
    }

    private fun updateOutputAudioLevel(level: Float) {
        val output = level.coerceIn(0f, 1f)
        _uiState.value = _uiState.value.copy(
            outputAudioLevel = output,
            audioLevel = maxOf(output, _uiState.value.microphoneLevel)
        )
    }

    private fun appendLog(entry: String) {
        val clean = entry.trim().take(600)
        if (clean.isBlank()) return
        val timestamp = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        _uiState.value = _uiState.value.copy(log = (_uiState.value.log + "$timestamp • $clean").takeLast(80))
    }

    private fun writeError(message: String) {
        val raw = message.trim()
        val lower = raw.lowercase()
        val creditProblem = lower.contains("insufficient credit") ||
            lower.contains("credit balance") || lower.contains("out of credits") ||
            lower.contains("organization_insufficient_balance")
        val permissionProblem = lower.contains("permission")
        val providerSetupProblem = lower.contains("provider is not configured") ||
            lower.contains("ai provider is not configured") ||
            lower.contains("provider_not_configured") ||
            lower.contains("openai_provider_not_configured") ||
            lower.contains("provider_key_missing") ||
            lower.contains("currently disabled") ||
            lower.contains("review and accept the required") ||
            lower.contains("please sign in again")
        val providerBillingProblem = lower.contains("provider_billing") ||
            lower.contains("billing") && (lower.contains("provider") || lower.contains("realtime") || lower.contains("openai"))
        val realtimeRequestProblem = lower.contains("realtime_request_rejected") ||
            lower.contains("realtime_model_rejected") ||
            lower.contains("realtime_session_failed") ||
            lower.contains("realtime_client_secret_missing") ||
            lower.contains("client_secret_missing")
        val technicalProblem = providerSetupProblem || providerBillingProblem || realtimeRequestProblem ||
            Regex("https?://|\\bhttp\\s*\\d{3}\\b|exception|websocket|not_configured|temporarily unavailable|could not start|failed|internal server|\\b[45]\\d{2}\\b", RegexOption.IGNORE_CASE).containsMatchIn(raw)
        val actionableProviderError = providerSetupProblem
        val friendly = when {
            creditProblem -> "You need more credits to continue. Choose Buy credits to add credits."
            providerBillingProblem -> "The live AI service is temporarily unavailable. Please try again later."
            realtimeRequestProblem -> "BQ Sqwad AI could not start the live session. Please try again shortly."
            actionableProviderError -> if (mode == MODE_CAMERA) "Live Camera is getting ready. Please try again in a moment."
                else if (mode == MODE_SCREEN) "Screen sharing is getting ready. Please try again in a moment."
                else "Live Voice is getting ready. Please try again in a moment."
            technicalProblem -> "BQ Sqwad AI is temporarily unavailable. The BQ Sqwad AI team is working on it. Please try again shortly."
            else -> raw.take(180).ifBlank { "BQ Sqwad AI could not start this session. Please try again." }
        }
        if (!creditProblem && (mode == MODE_CAMERA || mode == MODE_SCREEN || technicalProblem || permissionProblem)) {
            val issueRoute = when (mode) {
                MODE_CAMERA -> "/live-camera"
                MODE_SCREEN -> "/screen-share"
                else -> "/live-voice"
            }
            val diagnosticCode = when {
                permissionProblem && mode == MODE_CAMERA -> "camera_permission_missing"
                permissionProblem && mode == MODE_SCREEN -> "screen_capture_permission_missing"
                permissionProblem -> "microphone_permission_missing"
                lower.contains("busy") || lower.contains("in use") -> "camera_busy"
                lower.contains("no camera") || lower.contains("camera unavailable") -> "camera_unavailable"
                lower.contains("timeout") -> if (mode == MODE_CAMERA) "live_camera_timeout" else "live_session_timeout"
                lower.contains("provider_billing") -> "provider_billing"
                lower.contains("provider_key_missing") -> "provider_key_missing"
                lower.contains("provider is not configured") || lower.contains("not_configured") -> "provider_not_configured"
                lower.contains("realtime_model_rejected") -> "realtime_model_rejected"
                lower.contains("provider status 400") || lower.contains("realtime_request_rejected") -> "realtime_request_rejected"
                lower.contains("realtime_session_failed") || lower.contains("realtime_client_secret_missing") -> "realtime_session_failed"
                mode == MODE_CAMERA -> "live_camera_runtime_error"
                mode == MODE_SCREEN -> "screen_share_runtime_error"
                else -> "live_voice_runtime_error"
            }
            appendLog("Diagnostic code: $diagnosticCode")
            serviceScope.launch {
                runCatching { WorkspaceApiClient().reportIssue(issueRoute, diagnosticCode) }
            }
        }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putBoolean("active", false)
            .putString("mode", mode)
            .putString("answer", friendly)
            .apply()
        _uiState.value = _uiState.value.copy(active = false, mode = mode, status = "error", answer = friendly, smartMode = smartMode, audioLevel = 0f, microphoneLevel = 0f, outputAudioLevel = 0f, onlineBroadcast = false)
        appendLog("BQ Sqwad AI status: $friendly")
    }

    override fun onDestroy() {
        val startedAt = liveSessionStartedAt
        if (startedAt > 0L && System.currentTimeMillis() - startedAt < 15_000L && !liveSessionFailureReported) {
            reportTimelineFailure(liveSessionMode, "short_live_session", "short")
        }
        realtimeVoice?.stop()
        realtimeVoice = null
        visualVoice?.stop()
        visualVoice = null
        // Always release MediaProjection/VirtualDisplay/ImageReader when the foreground
        // service stops, including notification Stop, permission revocation, and errors.
        screenSession?.stop()
        screenSession = null
        runBlocking {
            realtimeBillingJob?.cancelAndJoin()
            realtimeBillingJob = null
            // Settle the remaining server-measured seconds when a connected live session stops.
            // This closes the unpaid tail shorter than the periodic 30-second heartbeat.
            if (!organizationMode && startedAt > 0L) {
                runCatching {
                    WorkspaceApiClient().realtimeHeartbeat(liveSessionMode, modelRegistryId, smartMode)
                }
            }
            organizationBillingJob?.cancelAndJoin()
            organizationBillingJob = null
            runCatching {
                val session = liveSessionId
                if (!session.isNullOrBlank()) {
                    WorkspaceApiClient().organizationLiveBillingStop(
                        session,
                        youtubeAccountId.orEmpty(),
                        youtubeBroadcastId.orEmpty(),
                        "service_stop"
                    )
                }
            }
            runCatching { organizationStreamer?.stop() }
            val accountId = youtubeAccountId
            val broadcastId = youtubeBroadcastId
            if (!accountId.isNullOrBlank() && !broadcastId.isNullOrBlank()) {
                runCatching {
                    WorkspaceApiClient().transitionYouTubeLive(accountId, broadcastId, "complete")
                }
            }
        }
        organizationStreamer = null
        screenSession?.stop()
        screenSession = null
        serviceScope.cancel()
        voiceConnectionWatchdog?.cancel()
        voiceConnectionWatchdog = null
        visualVoiceConnectionWatchdog?.cancel()
        visualVoiceConnectionWatchdog = null
        val previousState = _uiState.value
        val preserveError = previousState.status == "error" && previousState.answer.isNotBlank()
        val finalAnswer = if (preserveError) previousState.answer else ""
        val finalStatus = if (preserveError) "error" else "stopped"
        val finalMode = mode.ifBlank { previousState.mode }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putBoolean("active", false)
            .putString("mode", finalMode)
            .putString("answer", finalAnswer)
            .apply()
        _uiState.value = previousState.copy(
            active = false,
            mode = finalMode,
            status = finalStatus,
            answer = finalAnswer,
            audioLevel = 0f,
            microphoneLevel = 0f,
            outputAudioLevel = 0f,
            onlineBroadcast = false,
            microphoneMuted = false
        )
        stopForeground(STOP_FOREGROUND_REMOVE)
        instance = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
