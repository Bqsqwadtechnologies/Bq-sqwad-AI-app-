package com.bqsqwad.ai.core

import org.junit.Assert.assertEquals
import org.junit.Test

class CodronIdleTest {
    private val min = 60_000L

    @Test fun phasesMatchWebsite() {
        assertEquals(CodronIdle.Phase.Active, CodronIdle.state(0, 1 * min, 10).phase)
        assertEquals(CodronIdle.State(CodronIdle.Phase.Warning, 120), CodronIdle.state(0, 8 * min, 10))
        assertEquals(CodronIdle.State(CodronIdle.Phase.Idle, 0), CodronIdle.state(0, 10 * min, 10))
        assertEquals(CodronIdle.Phase.Warning, CodronIdle.state(0, 90_000, 2).phase)
        assertEquals(CodronIdle.Phase.Active, CodronIdle.state(5 * min, 0, 10).phase)
    }

    @Test fun countdownText() {
        assertEquals("1:05", CodronIdle.countdown(65))
        assertEquals("0:00", CodronIdle.countdown(-3))
    }
}
