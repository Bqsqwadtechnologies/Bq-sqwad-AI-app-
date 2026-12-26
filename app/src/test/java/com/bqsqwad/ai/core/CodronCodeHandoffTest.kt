package com.bqsqwad.ai.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodronCodeHandoffTest {
    private val answer = listOf(
        "Here is your page.", "**index.html**", "```html", "<html>", "<body>Hi</body>", "</html>", "```",
        "And the script:", "```js app.js", "const a = 1;", "const b = 2;", "console.log(a + b);", "```",
        "Run `npm i`:", "```bash", "npm i", "```",
    ).joinToString("\n")

    @Test fun findsProjectCode() {
        val b = CodronHandoff.codeBlocks(answer)
        assertEquals(listOf("index.html", "app.js"), b.map { it.file })
        assertEquals("html", b[0].lang)
        assertFalse(CodronHandoff.hasProjectCode("Use `x` here."))
        assertTrue(CodronHandoff.hasProjectCode(answer))
    }

    @Test fun buildsRequest() {
        val p = CodronHandoff.codeHandoffPrompt(answer, publish = true, question = "Make a page")
        assertTrue(p.contains("publish it as a website"))
        assertTrue(p.contains("File index.html:"))
        assertTrue(p.contains("What I originally asked: Make a page"))
        assertTrue(p.length <= 8000)
    }
}
