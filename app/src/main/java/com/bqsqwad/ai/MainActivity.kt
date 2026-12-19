package com.bqsqwad.ai

import android.content.Intent
import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.bqsqwad.ai.core.AppForeground
import com.bqsqwad.ai.core.PresenceClient
import com.bqsqwad.ai.seasonal.AppUpdateNotifier
import com.bqsqwad.ai.seasonal.SeasonalLayer
import com.bqsqwad.ai.seasonal.SeasonalNotifications
import com.bqsqwad.ai.ui.BQSqwadApp
import com.bqsqwad.ai.ui.theme.BQSqwadTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {
    private var sharedText by mutableStateOf<String?>(null)
    private var openConnectorsNonce by mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Draw behind system bars; Compose screens apply their own safe insets.
        enableEdgeToEdge()
        // One-time: users without an explicit theme choice start in White,
        // regardless of the device's system appearance.
        run {
            val device = getSharedPreferences("bq_device_prefs", MODE_PRIVATE)
            if (!device.getBoolean("dark_default_v2", false)) {
                if (!device.getBoolean("theme_chosen", false)) {
                    getSharedPreferences("bq_sqwad_ui", MODE_PRIVATE)
                        .edit().putString("theme_mode", "amoled").apply()
                }
                device.edit().putBoolean("dark_default_v2", true).apply()
            }
        }
        captureSharedText(intent)
        startPresenceHeartbeat()
        // Christmas / New Year greetings and "new update is out" reminders.
        runCatching { SeasonalNotifications.scheduleAll(this) }
        AppUpdateNotifier.promptIfAvailable(this)
        setContent {
            BQSqwadTheme {
                Box(Modifier.fillMaxSize()) {
                    BQSqwadApp(
                        modifier = Modifier,
                        sharedText = sharedText,
                        onSharedTextConsumed = { sharedText = null },
                        openConnectorsNonce = openConnectorsNonce
                    )
                    // Seasonal snow, countdown and letters; never blocks taps on the app.
                    SeasonalLayer()
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        AppForeground.set(true)
    }

    override fun onStop() {
        AppForeground.set(false)
        super.onStop()
    }

    /** POST /presence/ping while the activity is started (every 10 minutes, to save Firebase quota). */
    private fun startPresenceHeartbeat() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                val client = PresenceClient()
                while (isActive) {
                    runCatching { client.ping() }
                    delay(10 * 60_000L)
                }
            }
        }
    }

    // Keep the root chat visible when Android Back is pressed.
    @Deprecated("Deprecated in Android API; retained for the platform Back dispatcher contract.")
    override fun onBackPressed() {
        if (!isTaskRoot) super.onBackPressed()
        // Nested Compose destinations continue to handle Back themselves.
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureSharedText(intent)
    }

    private fun captureSharedText(source: Intent?) {
        if (source == null) return

        // Intents from external apps and automated crawlers are untrusted. Accessing
        // malformed URI or Parcelable extras can throw before Compose is displayed.
        val uri = runCatching { source.data }.getOrNull()
        val isConnectorsLink = runCatching {
            uri?.scheme == "https" &&
                uri.host == "bqsqwadai.com" &&
                uri.path.orEmpty().startsWith("/connectors")
        }.getOrDefault(false)
        if (isConnectorsLink) openConnectorsNonce += 1

        val action = runCatching { source.action }.getOrNull()
        val text = runCatching {
            when (action) {
                Intent.ACTION_SEND -> source.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
                Intent.ACTION_PROCESS_TEXT -> source.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
                else -> null
            }?.trim()?.takeIf { it.isNotEmpty() }
        }.getOrNull()
        if (text != null) sharedText = text
    }
}
