package com.bqsqwad.ai.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.UnknownHostException

class UserFacingErrorsTest {
    @Test
    fun unresolvedHostShowsOfflineMessageWithoutHostname() {
        val error = UnknownHostException("Unable to resolve host \"example-backend.workers.dev\": No address associated with hostname")
        val shown = UserFacingErrors.forThrowable(error)
        assertEquals(UserFacingErrors.OFFLINE, shown)
        assertFalse(shown.contains("workers.dev"))
    }

    @Test
    fun networkTextIsMappedToOffline() {
        assertEquals(UserFacingErrors.OFFLINE, UserFacingErrors.forText("failed to connect to api.example.dev/1.2.3.4 after 10000ms"))
    }

    @Test
    fun technicalDetailsAreNotConsideredSafe() {
        listOf(
            "https://example-backend.workers.dev/teams failed",
            "Request failed (502)",
            "{\"error\":\"internal\"}",
            "java.lang.IllegalStateException: boom",
            "HTTP 500 from upstream",
            "TEAM_NOT_FOUND"
        ).forEach { assertFalse(it, UserFacingErrors.isSafePlainText(it)) }
    }

    @Test
    fun plainActionableMessagesStayVisible() {
        listOf(
            "Team name is already taken.",
            "Only team moderators can buy team credits.",
            "Wrong PIN. Try again.",
            "Visit bqsqwadai.com for help."
        ).forEach { assertTrue(it, UserFacingErrors.isSafePlainText(it)) }
    }
}
