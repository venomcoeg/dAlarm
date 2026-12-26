package com.venomcoeg.dalarm.util

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.venomcoeg.dalarm.BuildConfig
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight anti-tamper / anti-clone guard.
 *
 * Debug builds only log warnings so local development (for example installing a
 * cloned debug build in a dual-app sandbox) is never blocked. Release builds are
 * fail-closed: a clone path, a different package name, or an APK signing
 * certificate outside [RELEASE_CERT_SHA256] closes the app.
 */
object SecurityGuard {
    private const val TAG = "SecurityGuard"
    private const val EXPECTED_PACKAGE = "com.venomcoeg.dalarm"

    /**
     * Lower-case SHA-256 fingerprints (64 hex chars, without colons) of the
     * production release signing certificate(s). Computed from the APK with
     * `apksigner verify --print-certs app-release.apk` and cross-checked with
     * `keytool -list -v -keystore /home/vios/keystores/dalarm-release.jks -alias dalarm_key`.
     * The runtime comparison lowercases the certificate digest and expects no colons.
     */
    private val RELEASE_CERT_SHA256: Set<String> = setOf(
        "02f95ca4fb0ee94c03c58ce8e4b5cce6d8c319355f8dcf7bf40e11c54ed49d1e"
    )

    private val warningShowing = AtomicBoolean(false)

    fun verifyAppIntegrity(context: Context): Boolean {
        val issues = collectIntegrityIssues(context)
        if (issues.isEmpty()) return true

        val detail = issues.joinToString(separator = " ")
        if (BuildConfig.DEBUG) {
            Log.w(TAG, "Debug build integrity warning (allowed): $detail")
            return true
        }

        Log.e(TAG, "Release integrity check failed: $detail")
        showTamperDialog(context)
        return false
    }

    /** Stable, non-reversible device identifier: SHA-256(ANDROID_ID). */
    fun getDeviceIdHash(context: Context): String {
        val androidId = try {
            Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ANDROID_ID
            ).orEmpty()
        } catch (_: Exception) {
            ""
        }
        return sha256Hex(androidId)
    }

    private fun collectIntegrityIssues(context: Context): List<String> {
        val issues = mutableListOf<String>()

        if (context.packageName != EXPECTED_PACKAGE) {
            issues += "Package name tidak sesuai (${context.packageName})."
        }

        if (looksLikeCloneEnvironment(context)) {
            issues += "Lingkungan data aplikasi terdeteksi sebagai clone/dual-space."
        }

        val signerHashes = currentSignerSha256(context)
        if (signerHashes.isEmpty()) {
            issues += "Sertifikat APK tidak dapat dibaca."
        } else if (RELEASE_CERT_SHA256.isEmpty() || signerHashes.any { it !in RELEASE_CERT_SHA256 }) {
            issues += "Sertifikat APK tidak dikenali."
        }

        return issues
    }

    private fun looksLikeCloneEnvironment(context: Context): Boolean {
        val path = try {
            context.filesDir.absolutePath.replace('\\', '/').lowercase(Locale.ROOT)
        } catch (_: Exception) {
            return false
        }
        if (Regex("/data/user/(?!0/)\\d+/").containsMatchIn(path)) return true
        if (path.contains("/data/user_de/")) return true
        val cloneMarkers = listOf(
            "/parallel/",
            "/parallel_int/",
            "/dual/",
            "/dualapps/",
            "/clone/",
            "/virtual/",
            "/sandbox/",
            "/multiuser/",
            "/999/",
            "/pkg_sandbox/"
        )
        return cloneMarkers.any { path.contains(it) }
    }

    private fun currentSignerSha256(context: Context): List<String> {
        return try {
            val packageManager = context.packageManager
            val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.GET_SIGNING_CERTIFICATES
                )
                info.signingInfo?.apkContentsSigners
            } else {
                @Suppress("DEPRECATION")
                val info = packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.GET_SIGNATURES
                )
                @Suppress("DEPRECATION")
                info.signatures
            }
            signatures?.map { signature ->
                sha256Hex(signature.toByteArray()).lowercase(Locale.ROOT)
            }.orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun showTamperDialog(context: Context) {
        val activity = context as? Activity
        if (activity == null || activity.isFinishing || activity.isDestroyed) {
            activity?.finishAffinity()
            return
        }
        if (!warningShowing.compareAndSet(false, true)) return

        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle("Peringatan Keamanan")
            .setMessage(
                "dAlarm mendeteksi aplikasi ini telah dimodifikasi atau dijalankan " +
                    "dari ruang clone/dual-app yang tidak aman. Demi melindungi data " +
                    "warga dan laporan darurat, aplikasi akan ditutup. Unduh versi resmi " +
                    "dari halaman rilis dAlarm."
            )
            .setCancelable(false)
            .setPositiveButton("Tutup Aplikasi") { _, _ -> activity.finishAffinity() }
            .create()
        dialog.setOnDismissListener {
            warningShowing.set(false)
            activity.finishAffinity()
        }
        dialog.show()
    }

    private fun sha256Hex(value: String): String = sha256Hex(value.toByteArray(Charsets.UTF_8))

    private fun sha256Hex(value: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value)
            .joinToString("") { byte -> "%02x".format(byte) }
}
