package com.bqsqwad.ai.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodronFilePolicyTest {
    @Test fun filesAreAiOnly() {
        assertFalse(CodronFilePolicy.USERS_CAN_EDIT_FILES)
        listOf("write", "run", "background").forEach { assertFalse(CodronFilePolicy.personMayCallAction(it)) }
        listOf("read", "tree", "preview", "publish", "restore").forEach { assertTrue(CodronFilePolicy.personMayCallAction(it)) }
        assertTrue(CodronFilePolicy.AI_ONLY_MESSAGE.contains("BQ-Codron"))
    }
}
