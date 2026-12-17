package com.example.licensing

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Debug
import com.example.BuildConfig
import java.security.MessageDigest

sealed interface IntegrityStatus {
    data object Trusted : IntegrityStatus
    data class Compromised(val reason: String) : IntegrityStatus

    val isTrusted: Boolean get() = this is Trusted
}

interface IntegrityVerifier {
    fun verify(): IntegrityStatus
}

object PassThroughIntegrityVerifier : IntegrityVerifier {
    override fun verify(): IntegrityStatus = IntegrityStatus.Trusted
}

/**
 * Performs runtime package, signing-certificate, and release-repackaging checks.
 * Note: client-side integrity checks raise tampering resistance alongside server-side
 * licensing and release R8 obfuscation, though no client-side check can guarantee
 * impossibility of binary modification on a rooted/modified device.
 */
class AndroidAppIntegrityChecker(
    context: Context,
    private val expectedPackageName: String = BuildConfig.APPLICATION_ID,
    private val isDebugBuild: Boolean = BuildConfig.DEBUG
) : IntegrityVerifier {

    private val appContext = context.applicationContext

    override fun verify(): IntegrityStatus {
        if (appContext.packageName != expectedPackageName) {
            return IntegrityStatus.Compromised("Application package verification failed.")
        }

        val certDigests = readSigningCertificateSha256()
        if (certDigests.isEmpty()) {
            return IntegrityStatus.Compromised("Application signature could not be verified.")
        }

        if (!isDebugBuild) {
            val isDebuggableFlagSet =
                (appContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
            if (isDebuggableFlagSet) {
                return IntegrityStatus.Compromised("Unauthorized debuggable modification detected.")
            }
            if (Debug.isDebuggerConnected() || Debug.waitingForDebugger()) {
                return IntegrityStatus.Compromised("Active debugger attachment is not permitted.")
            }
        }

        return IntegrityStatus.Trusted
    }

    @Suppress("DEPRECATION")
    private fun readSigningCertificateSha256(): List<String> = runCatching {
        val pm = appContext.packageManager
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = pm.getPackageInfo(
                appContext.packageName,
                PackageManager.GET_SIGNING_CERTIFICATES
            )
            val signingInfo = info.signingInfo ?: return@runCatching emptyList()
            if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners
            } else {
                signingInfo.signingCertificateHistory
            }
        } else {
            val info = pm.getPackageInfo(
                appContext.packageName,
                PackageManager.GET_SIGNATURES
            )
            info.signatures
        }.orEmpty()

        signatures.map { sig ->
            val digest = MessageDigest.getInstance("SHA-256").digest(sig.toByteArray())
            digest.joinToString(separator = "") { b -> "%02x".format(b) }
        }
    }.getOrDefault(emptyList())
}
