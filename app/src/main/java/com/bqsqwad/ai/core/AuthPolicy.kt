package com.bqsqwad.ai.core

/**
 * Account password rules and sign-in error wording.
 *
 * The rules mirror the password policy enforced by the account service for
 * BQ Sqwad AI (8+ characters, upper case, lower case and a number), so users
 * see the exact requirement before submitting instead of a generic failure.
 * Pure Kotlin so it can be unit tested without a device.
 */
object AuthPolicy {
    const val MIN_PASSWORD_LENGTH = 8

    const val PASSWORD_REQUIREMENTS =
        "Password must be at least 8 characters and include an uppercase letter, a lowercase letter and a number."

    data class Rule(val label: String, val met: Boolean)

    /** Live checklist for the sign-up form. */
    fun passwordRules(password: String): List<Rule> = listOf(
        Rule("At least $MIN_PASSWORD_LENGTH characters", password.length >= MIN_PASSWORD_LENGTH),
        Rule("One uppercase letter (A-Z)", password.any { it.isUpperCase() }),
        Rule("One lowercase letter (a-z)", password.any { it.isLowerCase() }),
        Rule("One number (0-9)", password.any { it.isDigit() })
    )

    /** First unmet requirement, or null when the password is acceptable. */
    fun validatePassword(password: String): String? {
        if (password.length < MIN_PASSWORD_LENGTH) return "Password must be at least $MIN_PASSWORD_LENGTH characters."
        if (!password.any { it.isUpperCase() }) return "Password must contain at least one uppercase letter (A-Z)."
        if (!password.any { it.isLowerCase() }) return "Password must contain at least one lowercase letter (a-z)."
        if (!password.any { it.isDigit() }) return "Password must contain at least one number (0-9)."
        return null
    }

    /**
     * True when Google/Credential Manager reports that this installed app's
     * package + signing certificate is not registered for the project
     * (DEVELOPER_ERROR, status 10, 28444, reauth failures caused by an
     * unregistered signing key).
     */
    fun isGoogleConfigError(types: String, details: String): Boolean {
        val t = types.lowercase()
        val d = details.lowercase()
        return d.contains("28444") || d.contains("developer console") || d.contains("developer_error") ||
            d.contains("error code 10") || d.contains("status code 10") || Regex("""(^|\D)10: """).containsMatchIn(d) ||
            d.contains("[16] account reauth failed") || d.contains("account reauth failed") ||
            d.contains("not configured for this app") || d.contains("api key not valid") ||
            d.contains("android client application") ||
            t.contains("providerconfigurationexception")
    }

    /**
     * Maps an account-service error code / message to clear user copy.
     * [errorCode] is the SDK error code such as ERROR_WEAK_PASSWORD.
     */
    fun authErrorMessage(errorCode: String?, message: String?, isNetwork: Boolean = false): String {
        val code = errorCode.orEmpty().uppercase()
        val text = message.orEmpty()
        val lower = text.lowercase()
        if (isNetwork || code == "ERROR_NETWORK_REQUEST_FAILED" || lower.contains("network error") || lower.contains("network-request-failed")) {
            return "No internet connection detected. Check your Wi-Fi or mobile data and try again."
        }
        if (code.contains("PASSWORD_DOES_NOT_MEET_REQUIREMENTS") || text.contains("PASSWORD_DOES_NOT_MEET_REQUIREMENTS") ||
            code == "ERROR_WEAK_PASSWORD" || lower.contains("weak-password") || lower.contains("password should be at least") ||
            lower.contains("missing password requirements")
        ) {
            return PASSWORD_REQUIREMENTS
        }
        return when (code) {
            "ERROR_EMAIL_ALREADY_IN_USE" -> "An account already exists with this email. Try signing in instead."
            "ERROR_INVALID_EMAIL" -> "That email address doesn't look valid."
            "ERROR_WRONG_PASSWORD", "ERROR_INVALID_CREDENTIAL", "ERROR_INVALID_LOGIN_CREDENTIALS" -> "Incorrect email or password."
            "ERROR_USER_NOT_FOUND" -> "No account was found for that email. Create an account first."
            "ERROR_USER_DISABLED" -> "This account has been disabled. Contact support for help."
            "ERROR_TOO_MANY_REQUESTS" -> "Too many attempts. Please wait a moment and try again."
            "ERROR_OPERATION_NOT_ALLOWED" -> "This sign-in method is not available right now. Try another method or contact support."
            "ERROR_ACCOUNT_EXISTS_WITH_DIFFERENT_CREDENTIAL" -> "This email is already registered with a different sign-in method. Use the method you signed up with."
            "ERROR_CREDENTIAL_ALREADY_IN_USE" -> "This sign-in method is already linked to another account."
            "ERROR_REQUIRES_RECENT_LOGIN" -> "For your security, please sign out and sign in again, then retry."
            "ERROR_USER_TOKEN_EXPIRED", "ERROR_INVALID_USER_TOKEN" -> "Your session expired. Please sign in again."
            else -> when {
                lower.contains("email-already-in-use") || lower.contains("email address is already in use") -> "An account already exists with this email. Try signing in instead."
                lower.contains("invalid-credential") || lower.contains("wrong-password") || lower.contains("password is invalid") ||
                    lower.contains("credential is incorrect") -> "Incorrect email or password."
                lower.contains("user-not-found") || lower.contains("no user record") -> "No account was found for that email. Create an account first."
                lower.contains("too-many-requests") || lower.contains("blocked all requests") -> "Too many attempts. Please wait a moment and try again."
                lower.contains("api key not valid") || lower.contains("android client application") -> "Sign-in isn't set up for this installed copy of the app yet. Please update the app or contact support."
                else -> "Sign-in could not be completed. Please try again."
            }
        }
    }
}
