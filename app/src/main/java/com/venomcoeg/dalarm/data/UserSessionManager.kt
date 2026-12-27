package com.venomcoeg.dalarm.data

import android.content.Context
import com.venomcoeg.dalarm.model.UserProfile

class UserSessionManager(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE
    )

    fun saveSession(profile: UserProfile) {
        preferences.edit()
            .putBoolean(KEY_LOGGED_IN, true)
            .putString(KEY_UID, profile.uid)
            .putString(KEY_NAME, profile.namaLengkap)
            .putString(KEY_HOUSE, profile.nomorRumahBlok)
            .putString(KEY_WHATSAPP, profile.nomorWa)
            .putString(KEY_RT, profile.rtId)
            .putString(KEY_ROLE, profile.role)
            .putLong(KEY_CREATED_AT, profile.createdAt)
            .putString(KEY_NIK, profile.nik)
            .putString(KEY_PROVINSI, profile.provinsi)
            .putString(KEY_KABUPATEN, profile.kabupaten)
            .putString(KEY_KECAMATAN, profile.kecamatan)
            .putString(KEY_KELURAHAN, profile.kelurahan)
            .putString(KEY_ALAMAT_KTP, profile.alamatKtp)
            .putString(KEY_DEVICE_ID_HASH, profile.deviceIdHash)
            .putString(KEY_DEVICE_ID_SHORT, profile.deviceIdShort)
            .putBoolean(KEY_TOKEN_VERIFIED, profile.tokenVerified)
            .putString(KEY_NIK_HASH, profile.nikHash)
            .putString(KEY_GROUP_ID, profile.effectiveGroupId)
            .putString(KEY_ADMIN_ID, profile.adminId)
            .apply()
    }

    fun getSession(): UserProfile? {
        if (!preferences.getBoolean(KEY_LOGGED_IN, false)) return null

        return UserProfile(
            uid = preferences.getString(KEY_UID, "").orEmpty(),
            namaLengkap = preferences.getString(KEY_NAME, "Warga").orEmpty(),
            nomorRumahBlok = preferences.getString(KEY_HOUSE, "").orEmpty(),
            nomorWa = preferences.getString(KEY_WHATSAPP, "").orEmpty(),
            rtId = preferences.getString(KEY_RT, "rt_01").orEmpty(),
            role = preferences.getString(KEY_ROLE, "warga").orEmpty(),
            createdAt = preferences.getLong(KEY_CREATED_AT, 0L),
            nik = preferences.getString(KEY_NIK, "").orEmpty(),
            provinsi = preferences.getString(KEY_PROVINSI, "").orEmpty(),
            kabupaten = preferences.getString(KEY_KABUPATEN, "").orEmpty(),
            kecamatan = preferences.getString(KEY_KECAMATAN, "").orEmpty(),
            kelurahan = preferences.getString(KEY_KELURAHAN, "").orEmpty(),
            alamatKtp = preferences.getString(KEY_ALAMAT_KTP, "").orEmpty(),
            deviceIdHash = preferences.getString(KEY_DEVICE_ID_HASH, "").orEmpty(),
            deviceIdShort = preferences.getString(KEY_DEVICE_ID_SHORT, "").orEmpty(),
            tokenVerified = preferences.getBoolean(KEY_TOKEN_VERIFIED, false),
            nikHash = preferences.getString(KEY_NIK_HASH, "").orEmpty(),
            groupId = preferences.getString(KEY_GROUP_ID, "").orEmpty(),
            adminId = preferences.getString(KEY_ADMIN_ID, "").orEmpty()
        )
    }

    fun clearSession() {
        preferences.edit().clear().apply()
    }

    private companion object {
        const val PREFERENCES_NAME = "dalarm_user_session"
        const val KEY_LOGGED_IN = "logged_in"
        const val KEY_UID = "uid"
        const val KEY_NAME = "nama_lengkap"
        const val KEY_HOUSE = "nomor_rumah_blok"
        const val KEY_WHATSAPP = "nomor_wa"
        const val KEY_RT = "rt_id"
        const val KEY_ROLE = "role"
        const val KEY_CREATED_AT = "created_at"
        const val KEY_NIK = "nik"
        const val KEY_PROVINSI = "provinsi"
        const val KEY_KABUPATEN = "kabupaten"
        const val KEY_KECAMATAN = "kecamatan"
        const val KEY_KELURAHAN = "kelurahan"
        const val KEY_ALAMAT_KTP = "alamat_ktp"
        const val KEY_DEVICE_ID_HASH = "device_id_hash"
        const val KEY_DEVICE_ID_SHORT = "device_id_short"
        const val KEY_TOKEN_VERIFIED = "token_verified"
        const val KEY_NIK_HASH = "nik_hash"
        const val KEY_GROUP_ID = "group_id"
        const val KEY_ADMIN_ID = "admin_id"
    }
}
