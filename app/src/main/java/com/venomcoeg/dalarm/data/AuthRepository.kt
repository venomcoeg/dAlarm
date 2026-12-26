package com.venomcoeg.dalarm.data

import android.content.Context
import android.util.Patterns
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessaging
import com.venomcoeg.dalarm.model.UserProfile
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
                                createdAt = document.getLong("createdAt") ?: System.currentTimeMillis()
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

    fun loginDemo(callback: (Result<UserProfile>) -> Unit) {
        val profile = UserProfile(
            uid = "demo-${UUID.randomUUID()}",
            namaLengkap = "Warga Demo",
            nomorRumahBlok = "A-01",
            nomorWa = "081234567890",
            rtId = DEFAULT_RT,
            role = ROLE_WARGA,
            createdAt = System.currentTimeMillis()
        )
        finishLogin(profile, callback)
    }

    fun register(
        namaLengkap: String,
        email: String,
        password: String,
        nomorRumahBlok: String,
        nomorWa: String,
        rtId: String,
        role: String,
        callback: (Result<UserProfile>) -> Unit
    ) {
        val cleanEmail = email.trim().lowercase(Locale.ROOT)
        val cleanName = namaLengkap.trim()
        val cleanHouse = nomorRumahBlok.trim()
        val cleanWa = nomorWa.trim()
        val cleanRt = rtId.trim().lowercase(Locale.ROOT)
        val cleanRole = if (role == ROLE_PENGURUS_RT) ROLE_PENGURUS_RT else ROLE_WARGA

        if (cleanName.isBlank() || !Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches() || password.length < 6 ||
            cleanHouse.isBlank() || cleanWa.isBlank() || !RT_ID_PATTERN.matches(cleanRt)
        ) {
            callback(Result.failure(IllegalArgumentException("Periksa kembali data. Password minimal 6 karakter dan RT harus berupa rt_01 atau rt_02.")))
            return
        }

        if (!isFirebaseReady()) {
            registerDemoAccount(
                cleanName, cleanEmail, password, cleanHouse, cleanWa, cleanRt, cleanRole, callback
            )
            return
        }

        try {
            FirebaseAuth.getInstance()
                .createUserWithEmailAndPassword(cleanEmail, password)
                .addOnSuccessListener { result ->
                    val uid = result.user?.uid
                    if (uid == null) {
                        callback(Result.failure(IllegalStateException("Akun berhasil dibuat tetapi UID tidak tersedia.")))
                        return@addOnSuccessListener
                    }

                    val profile = UserProfile(
                        uid = uid,
                        namaLengkap = cleanName,
                        nomorRumahBlok = cleanHouse,
                        nomorWa = cleanWa,
                        rtId = cleanRt,
                        role = cleanRole,
                        createdAt = System.currentTimeMillis()
                    )

                    FirebaseFirestore.getInstance()
                        .collection(USERS_COLLECTION)
                        .document(uid)
                        .set(profile)
                        .addOnSuccessListener { finishLogin(profile, callback) }
                        .addOnFailureListener { error -> callback(Result.failure(error)) }
                }
                .addOnFailureListener { error -> callback(Result.failure(error)) }
        } catch (error: Exception) {
            registerDemoAccount(
                cleanName, cleanEmail, password, cleanHouse, cleanWa, cleanRt, cleanRole, callback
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
            callback(Result.failure(IllegalArgumentException("Akun demo tidak ditemukan atau password salah. Daftar terlebih dahulu atau gunakan tombol Masuk Demo.")))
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
        callback: (Result<UserProfile>) -> Unit
    ) {
        val accountKey = accountKey(email)
        if (demoAccounts.contains("$accountKey.password_hash")) {
            callback(Result.failure(IllegalArgumentException("Email ini sudah terdaftar pada perangkat ini.")))
            return
        }

        val profile = UserProfile(
            uid = "local-${UUID.randomUUID()}",
            namaLengkap = name,
            nomorRumahBlok = house,
            nomorWa = wa,
            rtId = rtId,
            role = role,
            createdAt = System.currentTimeMillis()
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
            createdAt = demoAccounts.getLong("$accountKey.createdAt", 0L)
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

    private fun hashPassword(password: String): String = MessageDigest
        .getInstance("SHA-256")
        .digest(password.toByteArray(Charsets.UTF_8))
        .joinToString("") { byte -> "%02x".format(byte) }

    private companion object {
        const val DEMO_ACCOUNTS = "dalarm_demo_accounts"
        const val USERS_COLLECTION = "users"
        const val DEFAULT_RT = "rt_01"
        const val ROLE_WARGA = "warga"
        const val ROLE_PENGURUS_RT = "pengurus_rt"
        val RT_ID_PATTERN = Regex("rt_0[12]")
    }
}
