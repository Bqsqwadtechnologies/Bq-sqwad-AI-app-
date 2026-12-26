package com.bqsqwad.ai.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodronCommentsTest {
    @Test fun cleansText() {
        assertEquals("Fix this\n\nplease", CodronComments.cleanText("  Fix this\n\n\n\nplease "))
        assertEquals(1000, CodronComments.cleanText("x".repeat(2000)).length)
    }

    @Test fun sortsAndChecksRights() {
        val a = JSONArray()
            .put(JSONObject().put("id", "1").put("path", "a").put("line", 9).put("text", "x").put("at", "2").put("resolved", true).put("authorUid", "u1"))
            .put(JSONObject().put("id", "2").put("path", "a").put("line", 3).put("text", "y").put("at", "1").put("authorUid", "u2"))
            .put(JSONObject().put("id", "3").put("path", "b").put("text", "z"))
            .put(JSONObject().put("nope", 1))
        val list = CodronComments.parse(a)
        assertEquals(3, list.size)
        assertEquals(listOf("2", "1"), CodronComments.forFile(list, "a").map { it.id })
        val c = list.first { it.id == "2" }
        assertTrue(CodronComments.canResolve(c, "u2", "viewer"))
        assertFalse(CodronComments.canResolve(c, "u1", "viewer"))
        assertTrue(CodronComments.canResolve(c, "u1", "editor"))
        assertFalse(CodronComments.canDelete(c, "u1", "editor"))
        assertTrue(CodronComments.canDelete(c, "u1", "admin"))
    }
}
