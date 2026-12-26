package com.bqsqwad.ai.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CodronDiagnosticsTest {
    @Test fun changedFilesMatchWebsite() {
        val f = CodronDiagnostics.changedFiles(" M src/a.ts\n?? new.ts\n D old.ts\nR  a.ts -> b.ts\nA  added.ts")
        assertEquals(listOf("modified", "added", "deleted", "renamed", "added"), f.map { it.kind })
        assertEquals("b.ts", f[3].path)
    }

    @Test fun diffSplitsPerFile() {
        val d = CodronDiagnostics.diffByFile("diff --git a/x.ts b/x.ts\nindex 1..2\n+1\ndiff --git a/y.ts b/y.ts\n-2\n")
        assertEquals(listOf("x.ts", "y.ts"), d.keys.toList())
        assertEquals(listOf("+1"), d["x.ts"])
    }

    @Test fun problemsSummaryAndGrouping() {
        val arr = JSONArray()
            .put(JSONObject().put("file", "b.ts").put("line", 2).put("severity", "warning").put("message", "w"))
            .put(JSONObject().put("file", "a.ts").put("line", 1).put("severity", "error").put("message", "e"))
            .put(JSONObject().put("file", "").put("line", 1))
        val p = CodronDiagnostics.problems(arr)
        assertEquals(2, p.size)
        assertEquals("1 error and 1 warning in 2 files.", CodronDiagnostics.summary(p))
        assertEquals("a.ts", CodronDiagnostics.grouped(p).first().first)
        assertEquals("No problems found.", CodronDiagnostics.summary(emptyList()))
    }

    @Test fun consoleLineLinksToProblem() {
        val p = CodronDiagnostics.problems(JSONArray().put(JSONObject().put("file", "src/main.tsx").put("line", 4).put("message", "Bad")))
        assertEquals(4, CodronDiagnostics.problemForLine("src/main.tsx:4:12: ERROR: Bad", p)?.line)
        assertNull(CodronDiagnostics.problemForLine("VITE ready", p))
    }
}
