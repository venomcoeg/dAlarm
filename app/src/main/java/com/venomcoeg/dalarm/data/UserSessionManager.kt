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
            createdAt = preferences.getLong(KEY_CREATED_AT, 0L)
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
    }
}
