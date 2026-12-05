package com.bqsqwad.ai

import android.app.Application
import android.app.Activity
import android.os.Bundle
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Process-wide visibility signal used to suppress background-style notifications while visible. */
object AppVisibility {
    @Volatile var isForeground: Boolean = false
        private set
    private val startedActivities = AtomicInteger(0)

    internal fun activityStarted() {
        isForeground = startedActivities.incrementAndGet() > 0
    }

    internal fun activityStopped() {
        isForeground = startedActivities.updateAndGet { (it - 1).coerceAtLeast(0) } > 0
    }
}

class BqApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) { AppVisibility.activityStarted() }
            override fun onActivityStopped(activity: Activity) { AppVisibility.activityStopped() }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
        // Report any recorded crash from previous session safely on startup
        runCatching {
            val crashFile = File(filesDir, "last_crash.txt")
            if (crashFile.exists()) {
                val lines = crashFile.readLines()
                if (lines.isNotEmpty()) {
                    val timestamp = lines.firstOrNull() ?: ""
                    val rawTrace = lines.drop(1).joinToString("\n")
                    val sanitizedTrace = rawTrace
                        .replace(Regex("[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,6}"), "[REDACTED_EMAIL]")
                        .replace(Regex("(?i)bearer\\s+[a-zA-Z0-9_.-]+"), "Bearer [REDACTED]")
                        .replace(Regex("(?i)apiKey=[a-zA-Z0-9_.-]+"), "apiKey=[REDACTED]")
                        .take(4000)
                    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                        runCatching {
                            val payload = org.json.JSONObject()
                                .put("type", "crash")
                                .put("timestamp", timestamp)
                                .put("trace", sanitizedTrace)
                                .put("appVersion", BuildConfig.VERSION_NAME)
                            com.bqsqwad.ai.core.WorkspaceApiClient().reportClientDiagnostic(payload)
                        }
                    }
                }
                crashFile.delete()
            }
        }

        CrashGuard.install(this)
    }
}

/**
 * App-wide crash protection.
 *
 * - Background-thread and coroutine failures are reported and contained instead of
 *   closing the app.
 * - Failures on the main thread (a screen that throws while drawing or handling a tap)
 *   are caught, reported, and the app reopens on a fresh screen with a friendly notice.
 * - If the app keeps failing repeatedly in a short window, or memory runs out, it falls
 *   back to the normal Android behaviour so it can never get stuck in a loop.
 * Users never see technical details.
 */
internal object CrashGuard {
    private const val RECOVERY_NOTICE =
        "Something went wrong on that screen. The BQ Sqwad AI team has been notified and we're resolving the issue."
    private const val MAX_UI_RECOVERIES = 3
    private const val RECOVERY_WINDOW_MS = 60_000L

    @Volatile private var installed = false
    private val uiRecoveries = ArrayDeque<Long>()
    private var currentActivity: java.lang.ref.WeakReference<Activity>? = null
    @Volatile private var lastNoticeAt = 0L
    private val reportsThisSession = AtomicInteger(0)
    private lateinit var app: Application
    private var previous: Thread.UncaughtExceptionHandler? = null

    fun install(application: Application) {
        if (installed) return
        installed = true
        app = application
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) { currentActivity = java.lang.ref.WeakReference(activity) }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) { currentActivity = java.lang.ref.WeakReference(activity) }
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) {
                if (currentActivity?.get() === activity) currentActivity = null
            }
        })

        previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            handleUncaught(thread, error)
        }

        // Keep the main thread alive after a screen-level failure.
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            while (true) {
                try {
                    android.os.Looper.loop()
                    return@post
                } catch (error: Throwable) {
                    if (isFatal(error) || !allowUiRecovery()) {
                        crashForReal(android.os.Looper.getMainLooper().thread, error)
                        return@post
                    }
                    report(error, "main_thread_recovered")
                    recoverUi()
                }
            }
        }
    }

    private fun handleUncaught(thread: Thread, error: Throwable) {
        if (isFatal(error)) {
            crashForReal(thread, error)
            return
        }
        // Coroutine and background failures: contain them and keep the app running.
        report(error, if (thread === android.os.Looper.getMainLooper().thread) "main_coroutine_contained" else "background_contained")
        showNotice()
    }

    private fun isFatal(error: Throwable): Boolean =
        generateSequence(error) { it.cause }.take(8).any { it is OutOfMemoryError }

    @Synchronized
    private fun allowUiRecovery(): Boolean {
        val now = System.currentTimeMillis()
        while (uiRecoveries.isNotEmpty() && now - uiRecoveries.first() > RECOVERY_WINDOW_MS) uiRecoveries.removeFirst()
        if (uiRecoveries.size >= MAX_UI_RECOVERIES) return false
        uiRecoveries.addLast(now)
        return true
    }

    private fun recoverUi() {
        showNotice(force = true)
        runCatching {
            val intent = android.content.Intent(app, MainActivity::class.java).addFlags(
                android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK
            )
            app.startActivity(intent)
        }
        runCatching { currentActivity?.get()?.takeIf { it !is MainActivity }?.finish() }
    }

    private fun showNotice(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastNoticeAt < 60_000L) return
        lastNoticeAt = now
        runCatching { InAppNotificationBus.show(RECOVERY_NOTICE) }
    }

    private fun sanitize(trace: String): String = trace
        .replace(Regex("[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,6}"), "[REDACTED_EMAIL]")
        .replace(Regex("(?i)bearer\\s+[a-zA-Z0-9_.-]+"), "Bearer [REDACTED]")
        .replace(Regex("(?i)(api[_-]?key|token|key)=[a-zA-Z0-9_.-]+"), "$1=[REDACTED]")
        .take(4000)

    private fun report(error: Throwable, kind: String) {
        if (reportsThisSession.incrementAndGet() > 20) return
        val trace = runCatching { sanitize(error.stackTraceToString()) }.getOrDefault("")
        runCatching {
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                runCatching {
                    val payload = org.json.JSONObject()
                        .put("type", "crash")
                        .put("kind", kind)
                        .put("timestamp", System.currentTimeMillis().toString())
                        .put("trace", trace)
                        .put("appVersion", BuildConfig.VERSION_NAME)
                    com.bqsqwad.ai.core.WorkspaceApiClient().reportClientDiagnostic(payload)
                }
            }
        }
    }

    private fun crashForReal(thread: Thread, error: Throwable) {
        runCatching {
            File(app.filesDir, "last_crash.txt").writeText(
                "${System.currentTimeMillis()}\n${error.stackTraceToString()}"
            )
        }
        val handler = previous
        if (handler != null) {
            handler.uncaughtException(thread, error)
        } else {
            android.os.Process.killProcess(android.os.Process.myPid())
            kotlin.system.exitProcess(10)
        }
    }
}

object InAppNotificationBus {
    private val _banner = MutableStateFlow<String?>(null)
    val banner: StateFlow<String?> = _banner

    fun show(message: String) {
        _banner.value = message.take(240)
    }

    fun clear() {
        _banner.value = null
    }
}
