package com.bqsqwad.ai.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebsiteChatProtocolTest {
    @Test
    fun testRequestSerialization() {
        val req = WebsiteChatProtocol.request("Hello BQ", "gpt-6-luna", "req-123")
        assertEquals("gpt-6-luna", req.getString("modelKey"))
        assertEquals("req-123", req.getString("requestId"))
        val messages = req.getJSONArray("messages")
        assertEquals(1, messages.length())
        val userMsg = messages.getJSONObject(0)
        assertEquals("user", userMsg.getString("role"))
        val parts = userMsg.getJSONArray("parts")
        assertEquals("Hello BQ", parts.getJSONObject(0).getString("text"))
    }

    @Test
    fun testTextDeltaAndCreditSettlement() {
        val stream = WebsiteChatStream()
        var streamed = ""
        stream.accept(
            JSONObject().put("type", "text-delta").put("delta", "Hello world"),
            onDelta = { streamed += it },
            onImage = { _, _ -> },
            onTaskStarted = {},
            onPhase = {},
            onTaskEnded = {}
        )
        assertEquals("Hello world", streamed)
        stream.accept(
            JSONObject().put("type", "data-creditSettled").put("data", JSONObject().put("creditsCharged", 0.5).put("balanceAfter", 99.5)),
            onDelta = {},
            onImage = { _, _ -> },
            onTaskStarted = {},
            onPhase = {},
            onTaskEnded = {}
        )
        assertEquals(0.5, stream.creditsCharged, 0.001)
        assertEquals(99.5, stream.balanceAfter ?: 0.0, 0.001)
    }
}
