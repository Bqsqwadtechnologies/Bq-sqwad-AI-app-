package com.bqsqwad.ai.core

import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.io.IOException
import java.net.UnknownHostException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.util.UUID

data class ChatReply(
    val text: String,
    val providerId: String?,
    val modelId: String?,
    val creditsCharged: Double,
    val billingStatus: String? = null,
    val balanceAfter: Double? = null,
    val imageUrl: String? = null,
    val imageBase64: String? = null
)

class ChatApiClient(
    private val baseUrl: String = "${ApiConfig.baseUrl}"
) {
    private fun authToken(): String {
        val user = FirebaseAuth.getInstance().currentUser ?: error("Sign in is required")
        return Tasks.await(user.getIdToken(false)).token ?: error("Authentication token unavailable")
    }

    private suspend fun <T> withFriendlyNetworkErrors(block: suspend () -> T): T = try {
        block()
    } catch (e: UnknownHostException) {
        throw IllegalStateException("You're offline or your connection is unstable. Check your internet connection and try again.", e)
    } catch (e: ConnectException) {
        throw IllegalStateException("You're offline or your connection is unstable. Check your internet connection and try again.", e)
    } catch (e: SocketTimeoutException) {
        throw IllegalStateException("The request took too long. Check your connection and try again.", e)
    } catch (e: IOException) {
        throw IllegalStateException("BQ Sqwad AI couldn't connect. Check your internet connection and try again.", e)
    }

    /** Public model catalog projection — never includes provider IDs or prices. */
    suspend fun getPublicModels(idToken: String? = null): JSONObject = withFriendlyNetworkErrors {
        withContext(Dispatchers.IO) {
            val token = idToken ?: runCatching { authToken() }.getOrNull()
            // Prefer the public website endpoint; use the configured service endpoint when both share a base.
            val url = URL("${ApiConfig.websiteBaseUrl.trimEnd('/')}/api/public/models")
            val connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 12000
                readTimeout = 15000
                doInput = true
                if (!token.isNullOrBlank()) setRequestProperty("Authorization", "Bearer $token")
            }
            try {
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (status !in 200..299) {
                    throw IllegalStateException("Could not load models.")
                }
                JSONObject(raw.ifBlank { "{\"models\":[]}" })
            } finally {
                connection.disconnect()
            }
        }
    }

    suspend fun sendMessage(
        message: String,
        capability: String = "chat",
        system: String? = null,
        modelRegistryId: String? = null,
        modelKey: String? = null,
        onTaskStarted: (Long) -> Unit = {},
        onPhase: (String) -> Unit = {},
        onTaskEnded: () -> Unit = {}
    ): ChatReply = streamMessage(
        message = message,
        capability = capability,
        onDelta = {},
        system = system,
        modelRegistryId = modelRegistryId,
        modelKey = modelKey,
        onTaskStarted = onTaskStarted,
        onPhase = onPhase,
        onTaskEnded = onTaskEnded
    )

    @OptIn(InternalCoroutinesApi::class)
    suspend fun streamMessage(
        message: String,
        capability: String = "chat",
        onDelta: (String) -> Unit,
        system: String? = null,
        modelRegistryId: String? = null,
        modelKey: String? = null,
        persona: String? = null,
        personality: String? = null,
        onTaskStarted: (Long) -> Unit = {},
        onPhase: (String) -> Unit = {},
        onReplace: (String) -> Unit = {},
        onImage: (String, String?) -> Unit = { _, _ -> },
        onTaskEnded: () -> Unit = {}
    ): ChatReply = withFriendlyNetworkErrors {
        withTimeout(120000) {
        withContext(Dispatchers.IO) {
            val token = authToken()
            val idempotencyKey = UUID.randomUUID().toString()
            val chatEndpoint = "${ApiConfig.websiteBaseUrl.trimEnd('/')}/api/chat"
            val connection = (URL(chatEndpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15000
                readTimeout = 120000
                doInput = true
                doOutput = true
                setRequestProperty("Accept", "text/event-stream")
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("X-BQ-Client", "android")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Idempotency-Key", idempotencyKey)
            }

            val requestJob = currentCoroutineContext()[Job]
            val cancellationHandle = requestJob?.invokeOnCompletion(
                onCancelling = true,
                invokeImmediately = true
            ) { cause ->
                if (cause != null) connection.disconnect()
            }

            val defaultModel = when {
                capability == "coding" || capability == "tools" || capability == "tool_dispatch" -> "bq-codron"
                capability == "email" -> "bq-7-star"
                else -> "bq-7-star"
            }
            try {
                val requestPayload = WebsiteChatProtocol.request(
                    message = message,
                    modelKey = modelKey ?: defaultModel,
                    requestId = idempotencyKey,
                    mode = if (capability != "chat") capability else null,
                    persona = persona,
                    personality = personality
                )

                connection.outputStream.use {
                    it.write(requestPayload.toString().toByteArray())
                }

                val status = connection.responseCode
                if (status !in 200..299) {
                    val raw = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                    val body = runCatching { JSONObject(raw) }.getOrNull()
                    val detail = body?.optString("error").orEmpty().lowercase()
                    val serverRef = body?.optString("refCode").orEmpty().takeIf { it.matches(Regex("[A-Fa-f0-9]{8}")) }
                    val friendly = when {
                        status >= 500 || detail == "route_not_migrated" || detail == "service_temporarily_unavailable" ->
                            "BQ Sqwad AI is experiencing a temporary issue. The BQ Sqwad AI team is working on it. Please try again shortly."
                        detail.contains("consent_required") -> "Please accept the required BQ Sqwad AI consent before sending messages."
                        detail.contains("auth") -> "Please sign in to use this AI feature."
                        status == 402 || detail.contains("insufficient credits") || detail.contains("credit_balance") -> "Your current usage allowance is unavailable for this request. Review plans and billing to continue."
                        detail.contains("message_required") -> "Enter a message before sending."
                        detail.contains("capability_disabled") -> "This AI capability is currently unavailable."
                        status == 429 || detail.contains("rate_limited") -> "BQ Sqwad AI is busy right now. Please wait a moment and try again."
                        detail.contains("purchased_credits_required") -> "This model is available with purchased credits."
                        detail.contains("model_unavailable") -> "That model is not available right now."
                        else -> "BQ Sqwad AI couldn't complete that request. Please try again."
                    }
                    throw IllegalStateException(friendly + (serverRef?.let { " refCode=$it" } ?: "") + " errorCode=$detail")
                }

                val contentType = connection.contentType.orEmpty()
                if (!contentType.contains("text/event-stream", ignoreCase = true)) {
                    val raw = connection.inputStream.bufferedReader().use { it.readText() }
                    val body = runCatching { JSONObject(raw) }.getOrNull()
                    val redirect = body?.optJSONObject("redirect")
                    if (redirect != null) {
                        WorkspaceRedirectStore.publish(redirect)
                        throw WorkspaceRedirectException()
                    }
                    throw IllegalStateException("BQ Sqwad AI received an unexpected response. Please retry.")
                }

                                val stream = WebsiteChatStream()
                val reader = connection.inputStream.bufferedReader()
                var eventData = StringBuilder()

                val deltaBuffer = StringBuilder()
                var lastFlushMs = 0L

                fun flushDelta() {
                    if (deltaBuffer.isNotEmpty()) {
                        val chunk = deltaBuffer.toString()
                        deltaBuffer.clear()
                        lastFlushMs = System.currentTimeMillis()
                        onDelta(chunk)
                    }
                }

                try {
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) {
                            val trimmed = eventData.toString().trim()
                            if (trimmed.isNotEmpty() && trimmed != "[DONE]") {
                                val json = runCatching { JSONObject(trimmed) }.getOrNull()
                                if (json != null) {
                                    val eventType = json.optString("type")
                                    if (eventType == "text-delta") {
                                        stream.accept(
                                            event = json,
                                            onDelta = { d ->
                                                deltaBuffer.append(d)
                                                val now = System.currentTimeMillis()
                                                if (now - lastFlushMs >= 24L) {
                                                    flushDelta()
                                                }
                                            },
                                            onImage = onImage,
                                            onTaskStarted = onTaskStarted,
                                            onPhase = onPhase,
                                            onTaskEnded = onTaskEnded
                                        )
                                    } else {
                                        flushDelta()
                                        stream.accept(
                                            event = json,
                                            onDelta = onDelta,
                                            onImage = onImage,
                                            onTaskStarted = onTaskStarted,
                                            onPhase = onPhase,
                                            onTaskEnded = onTaskEnded
                                        )
                                    }
                                }
                            }
                            eventData = StringBuilder()
                        } else if (line.startsWith("data:")) {
                            if (eventData.isNotEmpty()) eventData.append('\n')
                            eventData.append(line.removePrefix("data:").trimStart())
                        }
                    }
                    flushDelta()
                    val remaining = eventData.toString().trim()
                    if (remaining.isNotEmpty() && remaining != "[DONE]") {
                        val json = runCatching { JSONObject(remaining) }.getOrNull()
                        if (json != null) {
                            stream.accept(
                                event = json,
                                onDelta = onDelta,
                                onImage = onImage,
                                onTaskStarted = onTaskStarted,
                                onPhase = onPhase,
                                onTaskEnded = onTaskEnded
                            )
                        }
                    }
                    flushDelta()
                } catch (e: IOException) {
                    flushDelta()
                    currentCoroutineContext().ensureActive()
                    if (stream.text.isBlank() && stream.imageUrl == null) throw e
                } finally {
                    flushDelta()
                }

                val finalText = stream.text.toString().trim()
                if (finalText.isBlank() && stream.imageUrl == null) {
                    throw IllegalStateException("AI service returned no text.")
                }

                ChatReply(
                    text = if (finalText.isBlank() && stream.imageUrl != null) "Image generated." else finalText,
                    providerId = null,
                    modelId = modelKey ?: defaultModel,
                    creditsCharged = stream.creditsCharged,
                    billingStatus = stream.billingStatus,
                    balanceAfter = stream.balanceAfter,
                    imageUrl = stream.imageUrl,
                    imageBase64 = null
                )
            } finally {
                cancellationHandle?.dispose()
                connection.disconnect()
            }
        }
        }
    }

    suspend fun analyzeCameraFrame(
        message: String,
        imageBase64: String?,
        mimeType: String = "image/jpeg",
        capability: String = "live_camera",
        system: String? = null,
        additionalImages: List<Pair<String, String>> = emptyList(),
        additionalFiles: List<Triple<String, String, String>> = emptyList()
    ): ChatReply = withFriendlyNetworkErrors { withTimeout(120000) { withContext(Dispatchers.IO) {
        val token = authToken()
        val connection = (URL("$baseUrl/ai/vision").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 120000
            doInput = true
            doOutput = true
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", "application/json")
        }
        try {
            connection.outputStream.use {
                it.write(JSONObject().apply {
                    put("message", message)
                    val images = (if (imageBase64.isNullOrBlank()) emptyList() else listOf(mimeType to imageBase64.orEmpty())) + additionalImages
                    if (images.isNotEmpty()) put("images", JSONArray().apply {
                        images.take(8).forEach { (type, encoded) ->
                            put(JSONObject().put("mimeType", type).put("imageBase64", encoded))
                        }
                    })
                    if (additionalFiles.isNotEmpty()) put("files", JSONArray().apply {
                        additionalFiles.take(4).forEach { (name, type, encoded) ->
                            put(JSONObject().put("name", name).put("mimeType", type).put("fileBase64", encoded))
                        }
                    })
                    put("capability", capability)
                    if (!system.isNullOrBlank()) put("system", system)
                }.toString().toByteArray())
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val body = runCatching { JSONObject(raw) }.getOrNull()
            if (status !in 200..299) {
                val serverError = body?.optString("error").orEmpty()
                val code = serverError.lowercase()
                val friendly = when {
                    status == 401 || code.contains("auth") -> "Please sign in again to continue."
                    status == 402 || code.contains("credit") -> "You don't have enough credits for this request."
                    status == 403 || code.contains("consent") -> "Please review the required permissions to continue."
                    status == 429 -> "BQ Sqwad AI is busy right now. Please wait a moment and try again."
                    status >= 500 -> "BQ Sqwad AI is temporarily unavailable. Please try again shortly."
                    else -> "BQ Sqwad AI couldn't complete that request. Please try again."
                }
                throw IllegalStateException(friendly)
            }
            if (body == null) {
                throw IllegalStateException("BQ Sqwad AI received an unexpected response. Please try again.")
            }
            val responseText = body.optString("text").trim()
            if (responseText.isBlank()) throw IllegalStateException("AI service returned an empty response.")
            ChatReply(
                text = responseText,
                providerId = body.optString("providerId").takeIf { it.isNotBlank() },
                modelId = body.optString("modelId").takeIf { it.isNotBlank() },
                creditsCharged = body.optDouble("creditsCharged", 0.0)
            )
        } finally {
            connection.disconnect()
        }
    } } }
}
