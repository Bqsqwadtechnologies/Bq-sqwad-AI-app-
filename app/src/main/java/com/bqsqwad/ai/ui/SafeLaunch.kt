package com.bqsqwad.ai.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher

private fun showNoAppNotice(context: Context) {
    runCatching {
        val appContext = context.applicationContext ?: context
        Handler(Looper.getMainLooper()).post {
            runCatching {
                Toast.makeText(appContext, "No app on this device can open this right now.", Toast.LENGTH_SHORT).show()
            }
        }
    }
}

/**
 * Opens another screen or app without ever crashing BQ Sqwad AI.
 * Missing apps, blank links or restricted system screens show a short notice instead.
 */
internal fun Context.safeStartActivity(intent: Intent) {
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        showNoAppNotice(this)
    } catch (_: SecurityException) {
        showNoAppNotice(this)
    } catch (_: RuntimeException) {
        showNoAppNotice(this)
    }
}

/** Launches a picker, permission prompt or system screen without crashing if the device can't handle it. */
internal fun <I> ActivityResultLauncher<I>.safeLaunch(input: I, context: Context? = null) {
    try {
        launch(input)
    } catch (_: ActivityNotFoundException) {
        context?.let { showNoAppNotice(it) }
    } catch (_: IllegalStateException) {
        // Launcher not registered yet or already unregistered: ignore safely.
    } catch (_: RuntimeException) {
        context?.let { showNoAppNotice(it) }
    }
}
