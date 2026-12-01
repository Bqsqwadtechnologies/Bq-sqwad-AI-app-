package com.bqsqwad.ai.core

import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * Client for native MCP and external tool connectors.
 * Calls POST {websiteBaseUrl}/api/native/connectors/call
 */
class ConnectorsClient {
    private fun authToken(): String {
        val user = FirebaseAuth.getInstance().currentUser ?: error("Sign in is required")
        return Tasks.await(user.getIdToken(false)).token ?: error("Authentication token unavailable")
    }

    suspend fun callConnector(
        connectorId: String,
        action: String,
        params: JSONObject = JSONObject()
    ): JSONObject = withContext(Dispatchers.IO) {
        val token = authToken()
        val idempotencyKey = UUID.randomUUID().toString()
        val url = URL("${ApiConfig.websiteBaseUrl.trimEnd('/')}/api/native/connectors/call")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 45000
            doInput = true
            doOutput = true
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("X-BQ-Client", "android")
            setRequestProperty("Idempotency-Key", idempotencyKey)
        }
        val payload = JSONObject().apply {
            put("connectorId", connectorId)
            put("action", action)
            put("params", params)
        }
        connection.outputStream.use {
            it.write(payload.toString().toByteArray())
        }
        try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                val err = runCatching { JSONObject(raw).optString("error") }.getOrNull()
                throw IllegalStateException(err?.ifBlank { null } ?: "Connector call failed ($status).")
            }
            JSONObject(raw.ifBlank { "{"ok":true}" })
        } finally {
            connection.disconnect()
        }
    }
}
