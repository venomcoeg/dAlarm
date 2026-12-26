package com.venomcoeg.dalarm.data

import android.content.Context
import android.util.Patterns
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessaging
import com.venomcoeg.dalarm.model.UserProfile
import com.venomcoeg.dalarm.util.RegistrationTokenGuard
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

class AuthRepository(context: Context) {
    private val appContext = context.applicationContext
    private val sessions = UserSessionManager(appContext)
    private val demoAccounts = appContext.getSharedPreferences(DEMO_ACCOUNTS, Context.MODE_PRIVATE)

    fun currentSession(): UserProfile? = sessions.getSession()

    fun usesFirebaseBackend(): Boolean = isFirebaseReady()

    fun login(email: String, password: String, callback: (Result<UserProfile>) -> Unit) {
        val cleanEmail = email.trim().lowercase(Locale.ROOT)
        if (!isValidCredentials(cleanEmail, password)) {
            callback(Result.failure(IllegalArgumentException("Email atau password belum valid.")))
            return
        }

        if (!isFirebaseReady()) {
            loginDemoAccount(cleanEmail, password, callback)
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
                            val profile = UserProfile(
                                uid = firebaseUser.uid,
                                namaLengkap = document.getString("namaLengkap")
                                    ?: firebaseUser.displayName
                                    ?: cleanEmail.substringBefore('@'),
                                nomorRumahBlok = document.getString("nomorRumahBlok").orEmpty(),
                                nomorWa = document.getString("nomorWa").orEmpty(),
                                rtId = document.getString("rtId") ?: DEFAULT_RT,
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
                                nikHash = document.getString("nikHash").orEmpty()
                            )
                            finishLogin(profile, callback)
                        }
                        .addOnFailureListener { error -> callback(Result.failure(error)) }
                }
                .addOnFailureListener { error -> callback(Result.failure(error)) }
        } catch (error: Exception) {
            loginDemoAccount(cleanEmail, password, callback)
        }
    }

    fun register(
        namaLengkap: String,
        email: String,
        password: String,
        nomorRumahBlok: String,
        nomorWa: String,
        rtId: String,
        role: String,
        nik: String,
        provinsi: String,
        kabupaten: String,
        kecamatan: String,
        kelurahan: String,
        alamatKtp: String,
        deviceIdHash: String,
        deviceIdShort: String,
        registrationToken: String,
        callback: (Result<UserProfile>) -> Unit
    ) {
        val cleanEmail = email.trim().lowercase(Locale.ROOT)
        val cleanName = namaLengkap.trim()
        val cleanHouse = nomorRumahBlok.trim()
        val cleanWa = nomorWa.trim()
        val cleanRt = rtId.trim().lowercase(Locale.ROOT)
        val cleanRole = if (role == ROLE_PENGURUS_RT) ROLE_PENGURUS_RT else ROLE_WARGA
        val cleanNik = nik.trim()
        val cleanProvinsi = provinsi.trim()
        val cleanKabupaten = kabupaten.trim()
        val cleanKecamatan = kecamatan.trim()
        val cleanKelurahan = kelurahan.trim()
        val cleanAlamatKtp = alamatKtp.trim()
        val cleanDeviceIdHash = deviceIdHash.trim().lowercase(Locale.ROOT)
        val cleanDeviceIdShort = deviceIdShort.trim().lowercase(Locale.ROOT)

        if (cleanName.isBlank() || !Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches() || password.length < 6 ||
            cleanHouse.isBlank() || cleanWa.isBlank() || !RT_ID_PATTERN.matches(cleanRt)
        ) {
            callback(Result.failure(IllegalArgumentException("Periksa kembali data. Password minimal 6 karakter dan RT harus berupa rt_01 atau rt_02.")))
            return
        }
        if (!NIK_PATTERN.matches(cleanNik)) {
            callback(Result.failure(IllegalArgumentException("NIK wajib tepat 16 digit angka.")))
            return
        }
        if (cleanProvinsi.isBlank() || cleanKabupaten.isBlank() || cleanKecamatan.isBlank() ||
            cleanKelurahan.isBlank() || cleanAlamatKtp.isBlank()
        ) {
            callback(Result.failure(IllegalArgumentException("Lengkapi Provinsi, Kabupaten/Kota, Kecamatan, Kelurahan/Desa, dan Alamat sesuai KTP.")))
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
            registerDemoAccount(
                cleanName, cleanEmail, password, cleanHouse, cleanWa, cleanRt, cleanRole,
                cleanNik, cleanProvinsi, cleanKabupaten, cleanKecamatan, cleanKelurahan,
                cleanAlamatKtp, cleanDeviceIdHash, cleanDeviceIdShort, cleanNikHash, callback
            )
            return
        }

        try {
            FirebaseAuth.getInstance()
                .createUserWithEmailAndPassword(cleanEmail, password)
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
                        rtId = cleanRt,
                        role = cleanRole,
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
                        nikHash = cleanNikHash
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
            registerDemoAccount(
                cleanName, cleanEmail, password, cleanHouse, cleanWa, cleanRt, cleanRole,
                cleanNik, cleanProvinsi, cleanKabupaten, cleanKecamatan, cleanKelurahan,
                cleanAlamatKtp, cleanDeviceIdHash, cleanDeviceIdShort, cleanNikHash, callback
            )
        }
    }

    fun logout() {
        val rtId = sessions.getSession()?.rtId ?: DEFAULT_RT
        sessions.clearSession()
        try {
            FirebaseAuth.getInstance().signOut()
        } catch (_: Exception) {
            // Firebase is optional during local/demo development.
        }
        try {
            FirebaseMessaging.getInstance().unsubscribeFromTopic(rtId)
        } catch (_: Exception) {
            // Best effort only; logging out must always work offline.
        }
    }

    private fun loginDemoAccount(
        email: String,
        password: String,
        callback: (Result<UserProfile>) -> Unit
    ) {
        val accountKey = accountKey(email)
        val savedHash = demoAccounts.getString("$accountKey.password_hash", null)
        if (savedHash == null || savedHash != hashPassword(password)) {
            callback(Result.failure(IllegalArgumentException("Email atau password salah. Silakan daftar terlebih dahulu bila belum memiliki akun.")))
            return
        }

        val profile = readDemoProfile(accountKey)
        if (profile == null) {
            callback(Result.failure(IllegalStateException("Data akun demo tidak dapat dibaca.")))
        } else {
            finishLogin(profile, callback)
        }
    }

    private fun registerDemoAccount(
        name: String,
        email: String,
        password: String,
        house: String,
        wa: String,
        rtId: String,
        role: String,
        nik: String,
        provinsi: String,
        kabupaten: String,
        kecamatan: String,
        kelurahan: String,
        alamatKtp: String,
        deviceIdHash: String,
        deviceIdShort: String,
        nikHash: String,
        callback: (Result<UserProfile>) -> Unit
    ) {
        val accountKey = accountKey(email)
        if (demoAccounts.contains("$accountKey.password_hash")) {
            callback(Result.failure(IllegalArgumentException("Email ini sudah terdaftar pada perangkat ini.")))
            return
        }
        if (demoAccounts.contains("nik.$nikHash")) {
            callback(Result.failure(IllegalArgumentException("NIK ini sudah terdaftar pada perangkat ini.")))
            return
        }

        val profile = UserProfile(
            uid = "local-${UUID.randomUUID()}",
            namaLengkap = name,
            nomorRumahBlok = house,
            nomorWa = wa,
            rtId = rtId,
            role = role,
            createdAt = System.currentTimeMillis(),
            nik = nik,
            provinsi = provinsi,
            kabupaten = kabupaten,
            kecamatan = kecamatan,
            kelurahan = kelurahan,
            alamatKtp = alamatKtp,
            deviceIdHash = deviceIdHash,
            deviceIdShort = deviceIdShort,
            tokenVerified = true,
            nikHash = nikHash
        )
        demoAccounts.edit()
            .putString("$accountKey.password_hash", hashPassword(password))
            .putString("$accountKey.uid", profile.uid)
            .putString("$accountKey.namaLengkap", profile.namaLengkap)
            .putString("$accountKey.nomorRumahBlok", profile.nomorRumahBlok)
            .putString("$accountKey.nomorWa", profile.nomorWa)
            .putString("$accountKey.rtId", profile.rtId)
            .putString("$accountKey.role", profile.role)
            .putLong("$accountKey.createdAt", profile.createdAt)
            .putString("$accountKey.nik", profile.nik)
            .putString("$accountKey.provinsi", profile.provinsi)
            .putString("$accountKey.kabupaten", profile.kabupaten)
            .putString("$accountKey.kecamatan", profile.kecamatan)
            .putString("$accountKey.kelurahan", profile.kelurahan)
            .putString("$accountKey.alamatKtp", profile.alamatKtp)
            .putString("$accountKey.deviceIdHash", profile.deviceIdHash)
            .putString("$accountKey.deviceIdShort", profile.deviceIdShort)
            .putBoolean("$accountKey.tokenVerified", profile.tokenVerified)
            .putString("$accountKey.nikHash", profile.nikHash)
            .putString("nik.$nikHash", accountKey)
            .apply()
        finishLogin(profile, callback)
    }

    private fun readDemoProfile(accountKey: String): UserProfile? {
        if (!demoAccounts.contains("$accountKey.uid")) return null
        return UserProfile(
            uid = demoAccounts.getString("$accountKey.uid", "").orEmpty(),
            namaLengkap = demoAccounts.getString("$accountKey.namaLengkap", "Warga").orEmpty(),
            nomorRumahBlok = demoAccounts.getString("$accountKey.nomorRumahBlok", "").orEmpty(),
            nomorWa = demoAccounts.getString("$accountKey.nomorWa", "").orEmpty(),
            rtId = demoAccounts.getString("$accountKey.rtId", DEFAULT_RT).orEmpty(),
            role = demoAccounts.getString("$accountKey.role", ROLE_WARGA).orEmpty(),
            createdAt = demoAccounts.getLong("$accountKey.createdAt", 0L),
            nik = demoAccounts.getString("$accountKey.nik", "").orEmpty(),
            provinsi = demoAccounts.getString("$accountKey.provinsi", "").orEmpty(),
            kabupaten = demoAccounts.getString("$accountKey.kabupaten", "").orEmpty(),
            kecamatan = demoAccounts.getString("$accountKey.kecamatan", "").orEmpty(),
            kelurahan = demoAccounts.getString("$accountKey.kelurahan", "").orEmpty(),
            alamatKtp = demoAccounts.getString("$accountKey.alamatKtp", "").orEmpty(),
            deviceIdHash = demoAccounts.getString("$accountKey.deviceIdHash", "").orEmpty(),
            deviceIdShort = demoAccounts.getString("$accountKey.deviceIdShort", "").orEmpty(),
            tokenVerified = demoAccounts.getBoolean("$accountKey.tokenVerified", false),
            nikHash = demoAccounts.getString("$accountKey.nikHash", "").orEmpty()
        )
    }

    private fun finishLogin(profile: UserProfile, callback: (Result<UserProfile>) -> Unit) {
        sessions.saveSession(profile)
        try {
            FirebaseMessaging.getInstance().subscribeToTopic(profile.rtId)
        } catch (_: Exception) {
            // FCM is optional in demo mode; it never blocks login.
        }
        callback(Result.success(profile))
    }

    private fun isFirebaseReady(): Boolean = try {
        FirebaseApp.getApps(appContext).isNotEmpty() &&
            run {
                FirebaseAuth.getInstance()
                FirebaseFirestore.getInstance()
                FirebaseMessaging.getInstance()
                true
            }
    } catch (_: Exception) {
        false
    }

    private fun isValidCredentials(email: String, password: String): Boolean =
        Patterns.EMAIL_ADDRESS.matcher(email).matches() && password.isNotBlank()

    private fun accountKey(email: String): String = hashPassword(email.lowercase(Locale.ROOT))

    private fun hashPassword(password: String): String = sha256Hex(password)

    private fun sha256Hex(value: String): String = MessageDigest
        .getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { byte -> "%02x".format(byte) }

    private companion object {
        const val DEMO_ACCOUNTS = "dalarm_demo_accounts"
        const val USERS_COLLECTION = "users"
        const val NIK_INDEX_COLLECTION = "nik_index"
        const val DEFAULT_RT = "rt_01"
        const val ROLE_WARGA = "warga"
        const val ROLE_PENGURUS_RT = "pengurus_rt"
        val RT_ID_PATTERN = Regex("rt_0[12]")
        val NIK_PATTERN = Regex("^[0-9]{16}$")
        val HASH_PATTERN = Regex("^[0-9a-f]{64}$")
        val DEVICE_ID_SHORT_PATTERN = Regex("^[a-z0-9]{16}$")
    }
}
