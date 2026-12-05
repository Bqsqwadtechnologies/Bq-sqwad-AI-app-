package com.bqsqwad.ai.ui

import com.bqsqwad.ai.core.BrandCopy
import com.bqsqwad.ai.core.WorkspaceRedirectException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import kotlinx.coroutines.CancellationException

/**
 * Privacy-safe error text for anything shown to users.
 *
 * Raw exception and backend messages can contain service hostnames, URLs,
 * HTTP codes, JSON bodies or class names. Users only ever see one of:
 *  - a short, plain backend message that contains nothing technical,
 *  - an "offline" message for connection problems, or
 *  - a generic "the team has been notified" message (and the issue is reported).
 */
internal object UserFacingErrors {
    const val OFFLINE = "You're offline. Check your Wi-Fi or mobile data and try again."
    const val GENERIC = "Something went wrong. The BQ Sqwad AI team has been notified and we're resolving the issue."

    private val networkHints = listOf(
        "unable to resolve host", "no address associated", "failed to connect", "connection refused",
        "connection reset", "connection abort", "network is unreachable", "no internet", "timed out",
        "timeout", "software caused connection abort", "broken pipe", "unexpected end of stream",
        "econnrefused", "no internet connection", "could not connect", "couldn't connect", "check your internet", "enetunreach", "ehostunreach", "handshake failed"
    )

    private val unsafePatterns = listOf(
        Regex("(?i)https?://"),
        Regex("(?i)\\bwww\\."),
        Regex("(?i)workers\\.dev|isaacoshiomole|cloudfunctions|googleapis|appspot|run\\.app|\\.internal\\b|localhost"),
        Regex("(?i)\\b[a-z0-9-]+(\\.[a-z0-9-]+)*\\.(dev|net|io|app|org|cloud|xyz|site|co|ai|com)\\b"),
        Regex("\\b\\d{1,3}(\\.\\d{1,3}){3}\\b"),
        Regex("[{}<>\\[\\]\\\\]"),
        Regex("(?i)exception|stack ?trace|traceback|\\bat [a-z_]+\\.[a-z_]+|caused by"),
        Regex("(?i)\\b(kotlin|java|javax|android|androidx|org\\.json|okhttp3?|com\\.google)\\.[a-z]"),
        Regex("(?i)\\bhttp[_ ]?[1-5]\\d\\d\\b|\\b(status|code)\\s*[:=]?\\s*[1-5]\\d\\d\\b|^\\s*[45]\\d\\d\\b|\\([45]\\d\\d\\)"),
        Regex("(?i)\\b(null|undefined|nan)\\b|syntaxerror|typeerror|referenceerror|unexpected token|json"),
        Regex("(?i)\\b(api[_ -]?key|bearer|token=|password=|sql|bucket|endpoint)\\b"),
        Regex("\\b[a-z0-9]+(_[a-z0-9]+){1,}\\b"),
        Regex("(?i)\\b[A-Z0-9]{2,}(_[A-Z0-9]{2,})+\\b")
    )

    private val allowedDomains = Regex("(?i)\\b(www\\.)?bqsqwadai\\.com\\b")

    @Volatile private var lastReportAt = 0L

    fun isNetwork(t: Throwable?): Boolean {
        if (t == null) return false
        val chain = generateSequence(t) { it.cause }.take(8).toList()
        if (chain.any {
                it is UnknownHostException || it is ConnectException || it is SocketTimeoutException ||
                    it is NoRouteToHostException || it is java.net.SocketException ||
                    it is javax.net.ssl.SSLException || it is java.io.InterruptedIOException
            }) return true
        val text = chain.joinToString(" ") { it.message.orEmpty() }.lowercase(Locale.ROOT)
        return looksLikeNetwork(text)
    }

    fun looksLikeNetwork(text: String): Boolean {
        val l = text.lowercase(Locale.ROOT)
        return networkHints.any { l.contains(it) }
    }

    fun isSafePlainText(raw: String): Boolean {
        val text = allowedDomains.replace(raw, "")
        if (raw.length > 240) return false
        return unsafePatterns.none { it.containsMatchIn(text) }
    }

    fun forText(raw: String?, fallback: String = GENERIC): String {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return fallback
        if (looksLikeNetwork(text)) return OFFLINE
        if (isSafePlainText(text)) return BrandCopy.scrub(text)
        report("unsafe_text")
        return GENERIC
    }

    fun forThrowable(t: Throwable?, fallback: String = GENERIC): String {
        if (t == null) return fallback
        if (t is WorkspaceRedirectException) return ""
        if (t is CancellationException) return fallback
        if (isNetwork(t)) return OFFLINE
        val issue = runCatching { issueFrom(t) }.getOrNull()
        if (issue != null && issue.kind != BqIssueKind.UNKNOWN && issue.kind != BqIssueKind.CANCELLED && issue.kind != BqIssueKind.OFFLINE && issue.message.isNotBlank()) {
            return issue.message
        }
        val raw = t.message?.trim().orEmpty()
        if (raw.isEmpty()) return fallback
        if (isSafePlainText(raw)) return BrandCopy.scrub(raw)
        report(t.javaClass.simpleName)
        return GENERIC
    }

    private fun report(code: String) {
        val now = System.currentTimeMillis()
        if (now - lastReportAt < 30_000L) return
        lastReportAt = now
        runCatching {
            val issue = BqIssue(BqIssueKind.UNKNOWN, "Something went wrong", GENERIC, BqIssueAction.RETRY)
            BqIssueReporter.report(issue, "/app", "user_facing_error", safeCode = code.take(60))
        }
    }
}

/** Privacy-safe message for a failure. Never exposes hosts, URLs or technical details. */
internal fun Throwable?.userMessage(fallback: String = UserFacingErrors.GENERIC): String =
    runCatching { UserFacingErrors.forThrowable(this, fallback) }.getOrDefault(UserFacingErrors.GENERIC)

/** Privacy-safe version of a status/error string that may have come from a backend or SDK. */
internal fun safeUserText(raw: String?, fallback: String = UserFacingErrors.GENERIC): String =
    runCatching { UserFacingErrors.forText(raw, fallback) }.getOrDefault(UserFacingErrors.GENERIC)
