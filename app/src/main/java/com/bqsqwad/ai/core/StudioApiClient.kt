package com.bqsqwad.ai.core

import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Client for Organization AI Live Studio & PAYG wallet operations.
 * Communicates with {websiteBaseUrl}/api/native/studio-payg
 */
class StudioApiClient {
    private fun authToken(): String {
        val user = FirebaseAuth.getInstance().currentUser ?: error("Sign in is required")
        return Tasks.await(user.getIdToken(false)).token ?: error("Authentication token unavailable")
    }

    suspend fun getWallet(orgId: String): JSONObject = withContext(Dispatchers.IO) {
        val token = authToken()
        val encodedOrg = java.net.URLEncoder.encode(orgId, "UTF-8")
        val url = URL("${ApiConfig.websiteBaseUrl.trimEnd('/')}/api/native/studio-payg?orgId=$encodedOrg")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 12000
            doInput = true
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/json")
        }
        try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                val err = runCatching { JSONObject(raw).optString("error") }.getOrNull()
                throw IllegalStateException(err?.ifBlank { null } ?: "Failed to load studio wallet ($status).")
            }
            JSONObject(raw.ifBlank { "{}" })
        } finally {
            connection.disconnect()
        }
    }

    suspend fun reserveSession(orgId: String, estimatedMinutes: Int = 60): JSONObject = withContext(Dispatchers.IO) {
        val token = authToken()
        val url = URL("${ApiConfig.websiteBaseUrl.trimEnd('/')}/api/native/studio-payg")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10000
            readTimeout = 15000
            doInput = true
            doOutput = true
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", "application/json")
        }
        val body = JSONObject().apply {
            put("action", "reserve_session")
            put("orgId", orgId)
            put("estimatedMinutes", estimatedMinutes)
        }
        connection.outputStream.use { it.write(body.toString().toByteArray()) }
        try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                val err = runCatching { JSONObject(raw).optString("error") }.getOrNull()
                throw IllegalStateException(err?.ifBlank { null } ?: "Session reservation failed ($status).")
            }
            JSONObject(raw.ifBlank { "{}" })
        } finally {
            connection.disconnect()
        }
    }

    suspend fun heartbeat(orgId: String): JSONObject = withContext(Dispatchers.IO) {
        val token = authToken()
        val url = URL("${ApiConfig.websiteBaseUrl.trimEnd('/')}/api/native/studio-payg")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 8000
            readTimeout = 12000
            doInput = true
            doOutput = true
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", "application/json")
        }
        val body = JSONObject().apply {
            put("action", "heartbeat")
            put("orgId", orgId)
        }
        connection.outputStream.use { it.write(body.toString().toByteArray()) }
        try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                val err = runCatching { JSONObject(raw).optString("error") }.getOrNull()
                throw IllegalStateException(err?.ifBlank { null } ?: "Heartbeat failed ($status).")
            }
            JSONObject(raw.ifBlank { "{}" })
        } finally {
            connection.disconnect()
        }
    }

    suspend fun endSession(orgId: String, durationSeconds: Long): JSONObject = withContext(Dispatchers.IO) {
        val token = authToken()
        val url = URL("${ApiConfig.websiteBaseUrl.trimEnd('/')}/api/native/studio-payg")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10000
            readTimeout = 15000
            doInput = true
            doOutput = true
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", "application/json")
        }
        val body = JSONObject().apply {
            put("action", "end_session")
            put("orgId", orgId)
            put("durationSeconds", durationSeconds)
        }
        connection.outputStream.use { it.write(body.toString().toByteArray()) }
        try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                val err = runCatching { JSONObject(raw).optString("error") }.getOrNull()
                throw IllegalStateException(err?.ifBlank { null } ?: "End session failed ($status).")
            }
            JSONObject(raw.ifBlank { "{}" })
        } finally {
            connection.disconnect()
        }
    }
}
