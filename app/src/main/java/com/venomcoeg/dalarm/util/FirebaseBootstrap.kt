package com.venomcoeg.dalarm.util

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore

/**
 * Titik tunggal inisialisasi Firebase agar kegagalan konfigurasi tidak
 * tertutup sebagai "Firebase tidak tersedia" tanpa jejak log.
 */
object FirebaseBootstrap {
    private const val TAG = "FirebaseBootstrap"

    fun initialize(context: Context): FirebaseApp? {
        return try {
            val existing = FirebaseApp.getApps(context).firstOrNull()
            if (existing != null) return existing
            val app = FirebaseApp.initializeApp(context)
            if (app == null) {
                Log.e(
                    TAG,
                    "Firebase gagal diinisialisasi: resource google_app_id/google_api_key tidak ditemukan. " +
                        "Pastikan app/google-services.json valid dari Firebase Console dan plugin " +
                        "com.google.gms.google-services aktif."
                )
            }
            app
        } catch (error: Exception) {
            Log.e(TAG, "Firebase gagal diinisialisasi.", error)
            null
        }
    }

    fun isAuthReady(context: Context): Boolean {
        val app = initialize(context) ?: return false
        return try {
            FirebaseAuth.getInstance(app)
            FirebaseFirestore.getInstance(app)
            true
        } catch (error: Exception) {
            Log.e(TAG, "FirebaseAuth/FirebaseFirestore gagal dimuat.", error)
            false
        }
    }

    fun isFirestoreReady(context: Context): Boolean {
        val app = initialize(context) ?: return false
        return try {
            FirebaseFirestore.getInstance(app)
            true
        } catch (error: Exception) {
            Log.e(TAG, "FirebaseFirestore gagal dimuat.", error)
            false
        }
    }

    fun isConfigured(context: Context): Boolean = initialize(context) != null
}
