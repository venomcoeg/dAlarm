package com.venomcoeg.dalarm.data

import android.content.Context
import android.util.Log
import android.util.Patterns
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessaging
import com.venomcoeg.dalarm.model.UserProfile
import com.venomcoeg.dalarm.util.FirebaseBootstrap
import com.venomcoeg.dalarm.util.RegistrationTokenGuard
import com.venomcoeg.dalarm.util.RtIdNormalizer
import java.security.MessageDigest
import java.util.Locale

class AuthRepository(context: Context) {
    private val appContext = context.applicationContext
    private val sessions = UserSessionManager(appContext)

    fun currentSession(): UserProfile? = sessions.getSession()

    fun usesFirebaseBackend(): Boolean = isFirebaseReady()

    fun login(email: String, password: String, callback: (Result<UserProfile>) -> Unit) {
        val cleanEmail = email.trim().lowercase(Locale.ROOT)
        if (!isValidCredentials(cleanEmail, password)) {
            callback(Result.failure(IllegalArgumentException("Email atau password belum valid.")))
            return
        }

        if (!isFirebaseReady()) {
            callback(Result.failure(IllegalStateException("Layanan aktivasi Firebase belum tersedia di perangkat ini.")))
            return
        }

        try {
            FirebaseAuth.getInstance()
                .signInWithEmailAndPassword(cleanEmail, password)
                .addOnSuccessListener { result ->
                    val firebaseUser = result.user
                    if (firebaseUser == null) {
                        callback(Result.failure(IllegalStateException("Akun tidak ditemukan.")))
                        return@addOnSuccessListener
                    }

                    FirebaseFirestore.getInstance()
                        .collection(USERS_COLLECTION)
                        .document(firebaseUser.uid)
                        .get()
                        .addOnSuccessListener { document ->
                            val profileRtId = RtIdNormalizer.normalize(document.getString("rtId"))
                                .ifBlank {
                                    RtIdNormalizer.extract(document.getString("alamatKtp").orEmpty())
                                }
                                .ifBlank {
                                    RtIdNormalizer.extract(document.getString("nomorRumahBlok").orEmpty())
                                }
                            val profile = UserProfile(
                                uid = firebaseUser.uid,
                                namaLengkap = document.getString("namaLengkap")
                                    ?: firebaseUser.displayName
                                    ?: cleanEmail.substringBefore('@'),
                                nomorRumahBlok = document.getString("nomorRumahBlok").orEmpty(),
                                nomorWa = document.getString("nomorWa").orEmpty(),
                                rtId = profileRtId,
                                role = document.getString("role") ?: ROLE_WARGA,
                                createdAt = document.getLong("createdAt") ?: System.currentTimeMillis(),
                                nik = document.getString("nik").orEmpty(),
                                provinsi = document.getString("provinsi").orEmpty(),
                                kabupaten = document.getString("kabupaten").orEmpty(),
                                kecamatan = document.getString("kecamatan").orEmpty(),
                                kelurahan = document.getString("kelurahan").orEmpty(),
                                alamatKtp = document.getString("alamatKtp").orEmpty(),
                                deviceIdHash = document.getString("deviceIdHash").orEmpty(),
                                deviceIdShort = document.getString("deviceIdShort").orEmpty(),
                                tokenVerified = document.getBoolean("tokenVerified") ?: false,
                                nikHash = document.getString("nikHash").orEmpty(),
                                groupId = document.getString("groupId").orEmpty(),
                                adminId = document.getString("adminId").orEmpty()
                            )
                            finishLogin(profile, callback)
                        }
                        .addOnFailureListener { error -> callback(Result.failure(error)) }
                }
                .addOnFailureListener { error -> callback(Result.failure(error)) }
        } catch (error: Exception) {
            Log.e(TAG, "Login Firebase gagal.", error)
            callback(Result.failure(IllegalStateException("Login belum berhasil. Periksa koneksi lalu coba lagi.", error)))
        }
    }

    fun register(
        namaLengkap: String,
        email: String,
        password: String,
        nomorRumahBlok: String,
        nomorWa: String,
        adminId: String,
        rtId: String,
        nik: String,
        provinsi: String,
        kabupaten: String,
        kecamatan: String,
        kelurahan: String,
        alamatKtp: String,
        deviceIdHash: String,
        deviceIdShort: String,
        registrationToken: String,
        groupId: String,
        callback: (Result<UserProfile>) -> Unit
    ) {
        val cleanEmail = email.trim().lowercase(Locale.ROOT)
        val cleanName = namaLengkap.trim()
        val cleanPassword = password.trim()
        val cleanHouse = nomorRumahBlok.trim()
        val cleanWa = nomorWa.trim()
        val cleanAdminId = adminId.replace(Regex("\\s+"), "").uppercase(Locale.ROOT)
        val cleanNik = nik.trim()
        val cleanProvinsi = provinsi.trim()
        val cleanKabupaten = kabupaten.trim()
        val cleanKecamatan = kecamatan.trim()
        val cleanKelurahan = kelurahan.trim()
        val cleanAlamatKtp = alamatKtp.trim()
        val cleanRtId = RtIdNormalizer.normalize(rtId)
            .ifBlank { RtIdNormalizer.extract(cleanAlamatKtp) }
            .ifBlank { RtIdNormalizer.extract(cleanHouse) }
        val cleanDeviceIdHash = deviceIdHash.trim().lowercase(Locale.ROOT)
        val cleanDeviceIdShort = deviceIdShort.trim().lowercase(Locale.ROOT)
        val cleanGroupId = groupId.trim().uppercase(Locale.ROOT)

        if (cleanName.isBlank()) {
            callback(Result.failure(IllegalArgumentException("Nama Lengkap wajib diisi.")))
            return
        }
        if (!Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
            callback(Result.failure(IllegalArgumentException("Format email tidak valid.")))
            return
        }
        if (cleanPassword.length < 6) {
            callback(Result.failure(IllegalArgumentException("Password minimal 6 karakter.")))
            return
        }
        if (cleanHouse.isBlank()) {
            callback(Result.failure(IllegalArgumentException("Nomor Rumah / Blok wajib diisi.")))
            return
        }
        if (cleanWa.isBlank()) {
            callback(Result.failure(IllegalArgumentException("Nomor WhatsApp wajib diisi.")))
            return
        }
        if (cleanAdminId.isBlank()) {
            callback(Result.failure(IllegalArgumentException("ID Profil Admin wajib diisi")))
            return
        }
        if (!NIK_PATTERN.matches(cleanNik)) {
            callback(Result.failure(IllegalArgumentException("NIK wajib tepat 16 digit angka.")))
            return
        }
        if (!GROUP_ID_PATTERN.matches(cleanGroupId)) {
            callback(Result.failure(IllegalArgumentException("Group ID wajib 8–10 karakter huruf/angka.")))
            return
        }
        if (cleanProvinsi.isBlank() || cleanKabupaten.isBlank() || cleanKecamatan.isBlank() ||
            cleanKelurahan.isBlank() || cleanAlamatKtp.isBlank()
        ) {
            callback(Result.failure(IllegalArgumentException("Lengkapi Provinsi, Kabupaten/Kota, Kecamatan, Kelurahan/Desa, dan Alamat sesuai KTP.")))
            return
        }
        if (cleanRtId.isBlank()) {
            callback(Result.failure(IllegalArgumentException("RT wajib dicantumkan pada Alamat KTP atau Nomor Rumah / Blok (contoh: RT 006).")))
            return
        }
        if (!HASH_PATTERN.matches(cleanDeviceIdHash)) {
            callback(Result.failure(IllegalArgumentException("Identitas perangkat tidak valid. Buka ulang aplikasi lalu coba lagi.")))
            return
        }
        if (!DEVICE_ID_SHORT_PATTERN.matches(cleanDeviceIdShort) ||
            !RegistrationTokenGuard.verifyToken(cleanDeviceIdShort, registrationToken)
        ) {
            callback(Result.failure(IllegalArgumentException("Token tidak valid untuk perangkat ini. Hubungi Admin/Ketua RT.")))
            return
        }
        val cleanNikHash = sha256Hex(cleanNik)

        if (!isFirebaseReady()) {
            callback(Result.failure(IllegalStateException("Layanan aktivasi Firebase belum tersedia di perangkat ini.")))
            return
        }

        try {
            FirebaseAuth.getInstance()
                .createUserWithEmailAndPassword(cleanEmail, cleanPassword)
                .addOnSuccessListener { result ->
                    val createdUser = result.user
                    val uid = createdUser?.uid
                    if (createdUser == null || uid == null) {
                        callback(Result.failure(IllegalStateException("Akun berhasil dibuat tetapi UID tidak tersedia.")))
                        return@addOnSuccessListener
                    }

                    val now = System.currentTimeMillis()
                    val profile = UserProfile(
                        uid = uid,
                        namaLengkap = cleanName,
                        nomorRumahBlok = cleanHouse,
                        nomorWa = cleanWa,
                        rtId = cleanRtId,
                        role = ROLE_WARGA,
                        adminId = cleanAdminId,
                        createdAt = now,
                        nik = cleanNik,
                        provinsi = cleanProvinsi,
                        kabupaten = cleanKabupaten,
                        kecamatan = cleanKecamatan,
                        kelurahan = cleanKelurahan,
                        alamatKtp = cleanAlamatKtp,
                        deviceIdHash = cleanDeviceIdHash,
                        deviceIdShort = cleanDeviceIdShort,
                        tokenVerified = true,
                        nikHash = cleanNikHash,
                        groupId = cleanGroupId
                    )

                    val firestore = FirebaseFirestore.getInstance()
                    val indexRef = firestore.collection(NIK_INDEX_COLLECTION).document(cleanNikHash)
                    val userRef = firestore.collection(USERS_COLLECTION).document(uid)
                    val batch = firestore.batch()
                    batch.set(
                        indexRef,
                        mapOf(
                            "uid" to uid,
                            "nikHash" to cleanNikHash,
                            "createdAt" to now
                        )
                    )
                    batch.set(userRef, profile)
                    batch.commit()
                        .addOnSuccessListener { finishLogin(profile, callback) }
                        .addOnFailureListener { error ->
                            // Roll back the auth account so the same email can retry.
                            createdUser.delete()
                            val friendly = if (error.message?.contains("PERMISSION_DENIED", ignoreCase = true) == true) {
                                "Pendaftaran ditolak. NIK ini mungkin sudah terdaftar atau data belum lengkap."
                            } else {
                                "Pendaftaran belum berhasil. Periksa koneksi lalu coba lagi."
                            }
                            callback(Result.failure(IllegalStateException(friendly, error)))
                        }
                }
                .addOnFailureListener { error -> callback(Result.failure(error)) }
        } catch (error: Exception) {
            Log.e(TAG, "Registrasi Firebase gagal.", error)
            callback(Result.failure(IllegalStateException("Pendaftaran belum berhasil. Periksa koneksi lalu coba lagi.", error)))
        }
    }

    fun logout() {
        val session = sessions.getSession()
        val rtId = session?.rtId.orEmpty().trim()
        val groupId = session?.effectiveGroupId
        sessions.clearSession()
        try {
            FirebaseAuth.getInstance().signOut()
        } catch (error: Exception) {
            Log.w(TAG, "Logout FirebaseAuth gagal; sesi lokal tetap dibersihkan.", error)
        }
        try {
            if (!groupId.isNullOrBlank()) {
                FirebaseMessaging.getInstance().unsubscribeFromTopic(groupId)
            }
            if (rtId.isNotBlank()) {
                FirebaseMessaging.getInstance().unsubscribeFromTopic(rtId)
            }
        } catch (error: Exception) {
            Log.w(TAG, "Unsubscribe topik FCM gagal saat logout.", error)
        }
    }

    private fun finishLogin(profile: UserProfile, callback: (Result<UserProfile>) -> Unit) {
        val lockedProfile = profile.copy(groupId = profile.effectiveGroupId)
        sessions.saveSession(lockedProfile)
        subscribeGroupTopic(lockedProfile.effectiveGroupId)
        if (lockedProfile.rtId.isNotBlank()) {
            try {
                FirebaseMessaging.getInstance().subscribeToTopic(lockedProfile.rtId)
            } catch (error: Exception) {
                Log.w(TAG, "Subscribe topik RT FCM gagal; login tetap lanjut.", error)
            }
        }
        callback(Result.success(lockedProfile))
    }

    private fun subscribeGroupTopic(groupId: String) {
        if (groupId.isBlank()) return
        try {
            FirebaseMessaging.getInstance().subscribeToTopic(groupId)
        } catch (error: Exception) {
            Log.w(TAG, "Subscribe topik Group FCM gagal; login tetap lanjut.", error)
        }
    }

    private fun isFirebaseReady(): Boolean = FirebaseBootstrap.isAuthReady(appContext)

    private fun isValidCredentials(email: String, password: String): Boolean =
        Patterns.EMAIL_ADDRESS.matcher(email).matches() && password.isNotBlank()

    private fun accountKey(email: String): String = hashPassword(email.lowercase(Locale.ROOT))

    private fun hashPassword(password: String): String = sha256Hex(password)

    private fun sha256Hex(value: String): String = MessageDigest
        .getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { byte -> "%02x".format(byte) }

    private companion object {
        const val TAG = "AuthRepository"
        const val USERS_COLLECTION = "users"
        const val NIK_INDEX_COLLECTION = "nik_index"
        const val ROLE_WARGA = "warga"
        val NIK_PATTERN = Regex("^[0-9]{16}$")
        val HASH_PATTERN = Regex("^[0-9a-f]{64}$")
        val DEVICE_ID_SHORT_PATTERN = Regex("^[a-z0-9]{16}$")
        val GROUP_ID_PATTERN = Regex("^[A-Z0-9]{8,10}$")
    }
}
