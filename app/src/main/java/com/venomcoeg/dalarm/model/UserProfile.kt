package com.venomcoeg.dalarm.model

data class UserProfile(
    val uid: String = "",
    val namaLengkap: String = "",
    val nomorRumahBlok: String = "",
    val nomorWa: String = "",
    val rtId: String = "rt_01",
    val role: String = "warga",
    val createdAt: Long = 0L
)
