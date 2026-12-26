package com.bqsqwad.ai.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodronGitSyncTest {
    @Test fun repositories() {
        assertTrue(CodronGitSync.looksValid("github", "https://github.com/me/app.git"))
        assertTrue(CodronGitSync.looksValid("gitlab", "group/sub/app"))
        assertFalse(CodronGitSync.looksValid("github", "a/b/c"))
        assertTrue(CodronGitSync.looksValid("git", "https://codeberg.org/me/app.git"))
        assertFalse(CodronGitSync.looksValid("git", "https://u:p@x.org/a/b"))
        assertFalse(CodronGitSync.looksValid("github", "me/app; rm -rf /"))
    }

    @Test fun branches() {
        assertEquals("main", CodronGitSync.cleanBranch(null))
        assertEquals("feature/x", CodronGitSync.cleanBranch("feature/x"))
        assertNull(CodronGitSync.cleanBranch("-x"))
        assertNull(CodronGitSync.cleanBranch("a..b"))
    }
}
