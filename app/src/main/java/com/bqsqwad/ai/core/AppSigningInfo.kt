package com.bqsqwad.ai.core

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest

/**
 * Reads the signing certificate of the copy of the app that is actually
 * running. Copies installed from Google Play are signed with Google's
 * app-signing key, not the upload key used by CI, so this is the exact SHA-1
 * that must be registered for Google sign-in. Certificate fingerprints are
 * public (anyone can read them from the installed package); nothing secret is
 * exposed.
 */
object AppSigningInfo {
    data class Info(val packageName: String, val sha1: String)

    fun current(context: Context?): Info {
        if (context == null) return Info("com.bqsqwad.ai.app", "unknown")
        val pkg = context.packageName
        val sha1 = runCatching {
            val pm = context.packageManager
            val certs: List<ByteArray> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
                val signing = info.signingInfo
                val sigs: Array<android.content.pm.Signature> = when {
                    signing == null -> emptyArray()
                    signing.hasMultipleSigners() -> signing.apkContentsSigners ?: emptyArray()
                    // The last entry in the rotation history is the current certificate.
                    else -> (signing.signingCertificateHistory ?: emptyArray()).takeLast(1).toTypedArray()
                }
                sigs.map { it.toByteArray() }
            } else {
                @Suppress("DEPRECATION")
                val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES)
                @Suppress("DEPRECATION")
                (info.signatures ?: emptyArray()).map { it.toByteArray() }
            }
            certs.firstOrNull()?.let(::fingerprint) ?: "unknown"
        }.getOrDefault("unknown")
        return Info(pkg, sha1)
    }

    fun fingerprint(cert: ByteArray): String =
        MessageDigest.getInstance("SHA-1").digest(cert).joinToString(":") { "%02X".format(it) }
}
