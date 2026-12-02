package com.bqsqwad.ai.core

import org.json.JSONArray
import org.json.JSONObject

/** Native adapter for the SSE UI-message stream consumed by the BQ Sqwad AI website. */
internal object WebsiteChatProtocol {
    fun request(
        message: String,
        modelKey: String?,
        requestId: String,
        mode: String? = null,
        persona: String? = null,
        personality: String? = null
    ): JSONObject {
        require(message.isNotBlank()) { "Enter a message before sending." }

        val textPart = JSONObject()
            .put("type", "text")
            .put("text", message)

        val userMessage = JSONObject()
            .put("id", requestId)
            .put("role", "user")
            .put("parts", JSONArray().put(textPart))

        val resolvedModel = when {
            !modelKey.isNullOrBlank() && modelKey != "gpt-6-luna" -> modelKey
            mode == "code" || mode == "coding" || mode == "tools" || mode == "tool_dispatch" -> "bq-codron"
            mode == "email" -> "bq-7-star"
            else -> "bq-7-star"
        }

        return JSONObject()
            .put("modelKey", resolvedModel)
            .put("idempotencyKey", requestId)
            .put("requestId", requestId)
            .put("chatId", "native-$requestId")
            .put("messages", JSONArray().put(userMessage)).apply {
                if (!mode.isNullOrBlank()) {
                    put("mode", mode)
                }
                if (!persona.isNullOrBlank()) {
                    put("persona", persona)
                }
                if (!personality.isNullOrBlank()) {
                    put("personality", personality)
                }
            }
    }
}

internal class WebsiteChatStream {
    val text = StringBuilder()
    var imageUrl: String? = null
        private set
    var creditsCharged = 0.0
        private set
    var balanceAfter: Double? = null
        private set
    var billingStatus: String? = null
        private set
    var finished = false
        private set

    private val tools = mutableMapOf<String, String>()
    private val seenImages = mutableSetOf<String>()

    fun accept(
        event: JSONObject,
        onDelta: (String) -> Unit,
        onImage: (String, String?) -> Unit,
        onTaskStarted: (Long) -> Unit,
        onPhase: (String) -> Unit,
        onTaskEnded: () -> Unit
    ) {
        when (event.optString("type")) {
            "text-delta" -> {
                val delta = event.optString("delta")
                text.append(delta)
                onDelta(delta)
            }
            "data-taskStarted" -> {
                val startedAt = event.optJSONObject("data")?.optLong("startedAt") ?: System.currentTimeMillis()
                onTaskStarted(startedAt)
            }
            "data-phase" -> {
                val phaseLabel = event.optJSONObject("data")?.optString("label").orEmpty()
                onPhase(phaseLabel)
            }
            "data-taskEnded" -> onTaskEnded()
            "data-creditSettled" -> {
                event.optJSONObject("data")?.let {
                    creditsCharged = it.optDouble("creditsCharged", 0.0)
                    if (it.has("balanceAfter") && !it.isNull("balanceAfter")) {
                        balanceAfter = it.optDouble("balanceAfter")
                    }
                    billingStatus = it.optString("status").takeIf { s -> s.isNotBlank() }
                }
            }
            "tool-input-start", "tool-input-available" -> {
                val toolCallId = event.optString("toolCallId")
                val toolName = event.optString("toolName")
                if (toolCallId.isNotBlank()) tools[toolCallId] = toolName
            }
            "tool-output-available" -> {
                val toolCallId = event.optString("toolCallId")
                val toolName = tools[toolCallId].orEmpty()
                val output = event.optJSONObject("output")
                if (output != null) {
                    val type = output.optString("type")
                    val rawUrl = output.optString("url").ifBlank { output.optString("fileUrl") }
                    if (toolName == "generate_image" || type == "image" || rawUrl.endsWith(".png") || rawUrl.endsWith(".jpg") || rawUrl.endsWith(".jpeg") || rawUrl.endsWith(".webp")) {
                        if (output.optBoolean("ok", true) && rawUrl.isNotBlank()) {
                            recordImage(rawUrl, onImage)
                        }
                    }
                }
            }
            "file" -> {
                if (event.optString("mediaType").startsWith("image/")) {
                    recordImage(event.optString("url"), onImage)
                }
            }
            "finish" -> finished = true
            "error" -> {
                val err = event.optString("errorText").ifBlank { "Request failed. Please try again." }
                throw IllegalStateException(err)
            }
        }
    }

    private fun recordImage(rawUrl: String, callback: (String, String?) -> Unit) {
        val resolved = when {
            rawUrl.startsWith("/api/file/") -> "https://bqsqwadai.com$rawUrl"
            rawUrl.startsWith("https://") -> rawUrl
            else -> return
        }
        if (seenImages.add(resolved)) {
            imageUrl = resolved
            callback(resolved, null)
        }
    }
}
