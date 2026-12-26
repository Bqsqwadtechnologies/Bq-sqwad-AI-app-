package com.bqsqwad.ai.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodronNotifyTest {
    @Test
    fun defaultsToEverythingOn() {
        val p = CodronNotify.Prefs()
        assertFalse(p.muted)
        CodronNotify.TOPICS.forEach { assertTrue(it, p.wants(it)) }
    }

    @Test
    fun normalizeKeepsSwitchedOffTopicsAndDropsUnknownOnes() {
        val p = CodronNotify.normalize(null, mapOf("activity" to false, "nope" to false, "tasks" to 0))
        assertFalse(p.wants("activity"))
        assertTrue(p.wants("tasks"))
        assertEquals(CodronNotify.TOPICS.toSet(), p.topics.keys)
    }

    @Test
    fun muteWinsOverEveryTopic() {
        val p = CodronNotify.normalize(true, null)
        CodronNotify.TOPICS.forEach { assertFalse(it, p.wants(it)) }
    }

    @Test
    fun withTopicIgnoresUnknownTopics() {
        val p = CodronNotify.Prefs().withTopic("billing", false)
        assertEquals(CodronNotify.Prefs(), p)
        assertFalse(CodronNotify.Prefs().withTopic("tasks", false).wants("tasks"))
    }

    @Test
    fun linksOpenTheRightWorkspaceAndTab() {
        val link = "/codron?ws=abc123XYZ&tab=notifications"
        assertEquals("abc123XYZ", CodronNotify.workspaceIdFromLink(link))
        assertEquals("notifications", CodronNotify.tabFromLink(link))
        assertEquals("abc123XYZ", CodronNotify.workspaceIdFromLink("/codron?ws=abc123XYZ"))
        assertNull(CodronNotify.workspaceIdFromLink("/chat"))
        assertNull(CodronNotify.tabFromLink("/codron?ws=abc123XYZ&tab=admin"))
    }

    @Test
    fun everyTopicHasWordsForPeople() {
        CodronNotify.TOPICS.forEach {
            assertTrue(it, CodronNotify.TOPIC_LABEL[it].orEmpty().isNotBlank())
            assertTrue(it, CodronNotify.TOPIC_DESCRIPTION[it].orEmpty().isNotBlank())
        }
    }
}
