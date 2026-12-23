package com.bqsqwad.ai.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthPolicyTest {
    @Test
    fun rejectsPasswordsThatMissPolicyRequirements() {
        assertEquals("Password must be at least 8 characters.", AuthPolicy.validatePassword("Ab1"))
        assertTrue(AuthPolicy.validatePassword("password123")!!.contains("uppercase"))
        assertTrue(AuthPolicy.validatePassword("tester2026")!!.contains("uppercase"))
        assertTrue(AuthPolicy.validatePassword("TESTER2026")!!.contains("lowercase"))
        assertTrue(AuthPolicy.validatePassword("TesterABCD")!!.contains("number"))
        assertNull(AuthPolicy.validatePassword("Tester2026"))
        assertTrue(AuthPolicy.passwordRules("Tester2026").all { it.met })
    }

    @Test
    fun mapsPolicyRejectionInsteadOfGenericFailure() {
        val msg = AuthPolicy.authErrorMessage(
            "ERROR_INTERNAL_ERROR",
            "PASSWORD_DOES_NOT_MEET_REQUIREMENTS : Missing password requirements: [Password must contain an upper case character]"
        )
        assertEquals(AuthPolicy.PASSWORD_REQUIREMENTS, msg)
        assertEquals(AuthPolicy.PASSWORD_REQUIREMENTS, AuthPolicy.authErrorMessage("ERROR_WEAK_PASSWORD", null))
    }

    @Test
    fun mapsCommonAccountErrors() {
        assertTrue(AuthPolicy.authErrorMessage("ERROR_EMAIL_ALREADY_IN_USE", null).contains("already exists"))
        assertEquals("Incorrect email or password.", AuthPolicy.authErrorMessage("ERROR_INVALID_CREDENTIAL", null))
        assertTrue(AuthPolicy.authErrorMessage(null, null, isNetwork = true).contains("internet"))
    }

    @Test
    fun detectsGoogleSigningKeyConfigurationErrors() {
        assertTrue(AuthPolicy.isGoogleConfigError("getcredentialunknownexception", "[28444] developer console is not set up correctly."))
        assertTrue(AuthPolicy.isGoogleConfigError("apiexception", "10: "))
        assertTrue(AuthPolicy.isGoogleConfigError("getcredentialunknownexception", "[16] account reauth failed."))
        assertTrue(AuthPolicy.isGoogleConfigError("getcredentialproviderconfigurationexception", ""))
        assertTrue(!AuthPolicy.isGoogleConfigError("getcredentialcancellationexception", "user cancelled the selector"))
        assertTrue(AuthPolicy.authErrorMessage(null, "Requests from this Android client application com.bqsqwad.ai.app are blocked.").contains("isn't set up"))
    }
}
