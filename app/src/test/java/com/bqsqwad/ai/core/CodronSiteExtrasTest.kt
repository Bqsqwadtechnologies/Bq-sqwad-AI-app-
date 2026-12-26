package com.bqsqwad.ai.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodronSiteExtrasTest {
    @Test fun seoIsCleanedLikeTheWebsite() {
        val s = CodronSiteExtras.normalize(CodronSiteExtras.Seo(title = "  My\nShop ", description = "x".repeat(400), imageUrl = "javascript:alert(1)"))
        assertEquals("My Shop", s.title)
        assertEquals(160, s.description.length)
        assertEquals("", s.imageUrl)
        assertEquals("img/og.png", CodronSiteExtras.normalize(CodronSiteExtras.Seo(imageUrl = "img/og.png")).imageUrl)
        assertEquals("", CodronSiteExtras.normalize(CodronSiteExtras.Seo(imageUrl = "../x.png")).imageUrl)
        assertTrue(CodronSiteExtras.seoProblem(CodronSiteExtras.Seo(title = "ab"))!!.contains("3 characters"))
        assertNull(CodronSiteExtras.seoProblem(CodronSiteExtras.Seo()))
    }

    @Test fun shareTargetsAndFixPrompt() {
        val t = CodronSiteExtras.shareTargets("https://bqsqwadai.com/sites/a-b/", "My site")
        assertEquals(listOf("whatsapp", "x", "facebook", "telegram", "email"), t.map { it.id })
        assertTrue(t[0].url.contains("https%3A%2F%2Fbqsqwadai.com%2Fsites%2Fa-b%2F"))
        val p = CodronSiteExtras.errorFixPrompt(listOf(CodronSiteExtras.ErrorReport("x is not defined", "assets/app.js", 12, "/about", 2, "")))
        assertTrue(p.contains("assets/app.js:12"))
        assertTrue(p.contains("Don't publish yet"))
    }
}
