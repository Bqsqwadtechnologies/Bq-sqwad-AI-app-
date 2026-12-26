package com.bqsqwad.ai.core

/**
 * Owner rule (26 Dec 2026), same as the website's `codron-access.ts`:
 * people never change project files by hand. Only BQ-Codron edits files,
 * so the editor is read-only and the terminal only shows logs. The server
 * refuses these actions too, so this is display only.
 */
object CodronFilePolicy {
    const val USERS_CAN_EDIT_FILES = false
    val AI_ONLY_ACTIONS = setOf("write", "run", "background")
    const val AI_ONLY_MESSAGE = "Only BQ-Codron changes files in a workspace. Ask in Chat and it will make the change for you."

    fun personMayCallAction(action: String): Boolean = USERS_CAN_EDIT_FILES || action !in AI_ONLY_ACTIONS
}
