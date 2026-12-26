package com.venomcoeg.dalarm.model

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
    val nikHash: String = ""
)
