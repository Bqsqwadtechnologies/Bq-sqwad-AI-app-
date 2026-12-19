package com.bqsqwad.ai.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first

/**
 * Whether the app is on screen. Background refresh loops wait here so a phone
 * with the app in the background makes no server (and no Firebase) calls.
 */
object AppForeground {
    private val visible = MutableStateFlow(true)
    val isVisible: StateFlow<Boolean> = visible

    fun set(value: Boolean) {
        visible.value = value
    }

    /** Suspends until the app is on screen again. */
    suspend fun await() {
        if (!visible.value) visible.first { it }
    }
}
