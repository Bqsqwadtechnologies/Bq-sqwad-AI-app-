package com.bqsqwad.ai.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodronTourTest {
    @Test fun showsOnceAndNotForViewers() {
        assertTrue(CodronTour.shouldShow(null, true))
        assertFalse(CodronTour.shouldShow("done", true))
        assertFalse(CodronTour.shouldShow(null, false))
    }

    @Test fun stepsMatchWebsite() {
        assertEquals(listOf("agent", "code", "preview", "changes", "publish"), CodronTour.STEPS.map { it.tab })
        assertEquals(0, CodronTour.clamp(-3))
        assertEquals(CodronTour.STEPS.size - 1, CodronTour.clamp(99))
    }
}
