package com.bqsqwad.ai.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodronUploadsTest {
    @Test fun classifies() {
        assertEquals("pdf", CodronUploads.kind("Spec.PDF", null))
        assertEquals("zip", CodronUploads.kind("x", "application/x-zip-compressed"))
        assertEquals("text", CodronUploads.kind("notes.md", "application/octet-stream"))
        assertNull(CodronUploads.kind("data.bin", "application/octet-stream"))
    }

    @Test fun describesLikeWebsite() {
        val text = CodronUploads.describe(listOf(
            JSONObject().put("name", "a.zip").put("kind", "zip").put("path", "uploads/a.zip").put("extracted", "uploads/a").put("entries", JSONArray().put("index.html")),
            JSONObject().put("name", "b.pdf").put("kind", "pdf").put("path", "uploads/b.pdf").put("extracted", "uploads/b.pdf.txt"),
        ))
        assertTrue(text.contains("unpacked into uploads/a (1 files, e.g. index.html)"))
        assertTrue(text.contains("its text is in uploads/b.pdf.txt"))
        assertEquals("", CodronUploads.describe(emptyList()))
    }
}
