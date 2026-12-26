package com.bqsqwad.ai.core

import org.junit.Assert.assertEquals
import org.junit.Test

class CodronEditorTextTest {
    private val text = "one\ntwo\nthree"

    @Test
    fun findsEachLine() {
        assertEquals(0 until 3, CodronEditorText.lineRange(text, 1))
        assertEquals(4 until 7, CodronEditorText.lineRange(text, 2))
        assertEquals(8 until 13, CodronEditorText.lineRange(text, 3))
    }

    @Test
    fun clampsOutOfRangeLines() {
        assertEquals(8 until 13, CodronEditorText.lineRange(text, 99))
        assertEquals(0 until 3, CodronEditorText.lineRange(text, 0))
        assertEquals(0 until 0, CodronEditorText.lineRange("", 5))
    }
}
