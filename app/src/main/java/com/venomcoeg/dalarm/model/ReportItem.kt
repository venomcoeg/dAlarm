package com.venomcoeg.dalarm.model

data class ReportItem(
    val id: String = "",
    val pelaporUid: String = "",
    val pelaporNama: String = "",
    val nomorRumahBlok: String = "",
    val rtId: String = "rt_01",
    val groupId: String = "",
    val kategori: String = "info",
    val criterion: String = "",
    val judulRingkas: String = "",
    val detailIsi: String = "",
    val waktuKejadian: String = "",
    val timestamp: Long = 0L,
    val latitude: Double? = null,
    val longitude: Double? = null
)
