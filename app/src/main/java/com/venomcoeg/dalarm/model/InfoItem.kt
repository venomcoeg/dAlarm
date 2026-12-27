package com.venomcoeg.dalarm.model

/**
 * Informasi lingkungan non-darurat (duka, kerja bakti, pengumuman, dll.).
 * Disimpan pada groups/{groupId}/info dan dikirim sebagai notifikasi biasa.
 */
data class InfoItem(
    val id: String = "",
    val groupId: String = "",
    val jenis: String = "Pengumuman Lingkungan",
    val judul: String = "",
    val isi: String = "",
    val pengirimUid: String = "",
    val pengirimNama: String = "",
    val nomorRumahBlok: String = "",
    val rtId: String = "rt_01",
    val waktuKirim: Long = 0L
)
