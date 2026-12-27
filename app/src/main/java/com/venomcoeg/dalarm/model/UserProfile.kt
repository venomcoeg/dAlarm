package com.venomcoeg.dalarm.model

import com.google.firebase.firestore.Exclude

data class UserProfile(
    val uid: String = "",
    val namaLengkap: String = "",
    val nomorRumahBlok: String = "",
    val nomorWa: String = "",
    val rtId: String = "rt_01",
    val role: String = "warga",
    val createdAt: Long = 0L,
    val nik: String = "",
    val provinsi: String = "",
    val kabupaten: String = "",
    val kecamatan: String = "",
    val kelurahan: String = "",
    val alamatKtp: String = "",
    val deviceIdHash: String = "",
    val deviceIdShort: String = "",
    val tokenVerified: Boolean = false,
    val nikHash: String = "",
    val groupId: String = "",
    val adminId: String = ""
) {
    @get:Exclude
    val effectiveGroupId: String
        get() = groupId.trim().uppercase(java.util.Locale.ROOT).ifBlank { DEFAULT_GROUP_ID }

    companion object {
        const val DEFAULT_GROUP_ID = "UMUM000001"
    }
}
