package com.bqsqwad.ai.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class CodronTrashTest {
    private val at = "2026-12-01T00:00:00.000Z"
    private val t0 = Instant.parse(at).toEpochMilli()
    private val day = 86_400_000L

    @Test fun daysLeftMatchesWebsite() {
        assertEquals(30, CodronTrash.daysLeft(at, t0))
        assertEquals(2, CodronTrash.daysLeft(at, t0 + 28 * day))
        assertEquals(0, CodronTrash.daysLeft(at, t0 + 29 * day + 1))
        assertTrue(CodronTrash.isExpired(at, t0 + 30 * day))
        assertFalse(CodronTrash.isExpired(at, t0 + 29 * day))
        assertFalse(CodronTrash.isExpired("bad", t0))
    }

    @Test fun labels() {
        assertEquals("1 day left", CodronTrash.label(at, t0 + 29 * day))
        assertEquals("Removed for good today", CodronTrash.label(at, t0 + 29 * day + 1))
        assertEquals("Being removed", CodronTrash.label(at, t0 + 31 * day))
    }
}
