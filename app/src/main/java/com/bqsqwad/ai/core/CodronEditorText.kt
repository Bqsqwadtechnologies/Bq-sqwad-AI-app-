package com.bqsqwad.ai.core

/** Pure text helpers for the BQ-Codron code editor (jump to line, autosave timing). */
object CodronEditorText {
    /** Milliseconds after the last keystroke before the editor saves on its own. */
    const val AUTOSAVE_DELAY_MS = 1500L

    /** Character range [start, end) of a 1-based line, clamped to the text. */
    fun lineRange(text: String, line: Int): IntRange {
        if (text.isEmpty()) return 0 until 0
        var current = 1
        var start = 0
        val target = line.coerceAtLeast(1)
        while (current < target) {
            val next = text.indexOf('\n', start)
            if (next < 0) break
            start = next + 1
            current++
        }
        val end = text.indexOf('\n', start).let { if (it < 0) text.length else it }
        return start until end
    }
}
