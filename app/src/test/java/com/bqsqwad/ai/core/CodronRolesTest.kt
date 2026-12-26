package com.bqsqwad.ai.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodronRolesTest {
    @Test
    fun viewersCanOnlyLook() {
        assertTrue(CodronRoles.can("viewer", "view"))
        listOf("chat", "edit", "run", "publish", "secrets", "settings", "manage_people", "delete").forEach {
            assertFalse(it, CodronRoles.can("viewer", it))
        }
    }

    @Test
    fun editorsBuildAndPublishButDoNotManage() {
        assertTrue(CodronRoles.can("editor", "chat"))
        assertTrue(CodronRoles.can("editor", "publish"))
        assertFalse(CodronRoles.can("editor", "settings"))
        assertFalse(CodronRoles.can("editor", "manage_people"))
    }

    @Test
    fun onlyOwnersDelete() {
        assertTrue(CodronRoles.can("admin", "manage_people"))
        assertFalse(CodronRoles.can("admin", "delete"))
        assertTrue(CodronRoles.can("owner", "delete"))
        assertFalse(CodronRoles.can(null, "view"))
        assertFalse(CodronRoles.can("owner", "unknown_permission_needs_nobody"))
    }

    @Test
    fun missingRoleMeansOwnWorkspace() {
        assertEquals("owner", CodronRoles.normalize(""))
        assertEquals("owner", CodronRoles.normalize(null))
        assertEquals("editor", CodronRoles.normalize("Editor"))
    }

    @Test
    fun adminsGrantOnlyBelowTheirRole() {
        assertEquals(listOf("admin", "editor", "viewer"), CodronRoles.grantable("owner"))
        assertEquals(listOf("editor", "viewer"), CodronRoles.grantable("admin"))
    }

    @Test
    fun validatesEmailsAndLimits() {
        assertEquals("jo@example.com", CodronRoles.normalizeEmail("  Jo@Example.com "))
        assertNull(CodronRoles.normalizeEmail("not-an-email"))
        assertNull(CodronRoles.parseLimit("").getOrThrow())
        assertEquals(25.0, CodronRoles.parseLimit("25").getOrThrow()!!, 0.0)
        assertTrue(CodronRoles.parseLimit("-1").isFailure)
        assertTrue(CodronRoles.parseLimit("abc").isFailure)
    }
}
