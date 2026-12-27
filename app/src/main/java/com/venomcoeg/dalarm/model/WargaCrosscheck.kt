package com.venomcoeg.dalarm.model

/**
 * Data crosscheck warga baru yang diterima dari dAlarm Master (share intent,
 * deep link, Firestore, atau FCM). Sengaja hanya membawa data yang aman
 * ditampilkan: Nama, Alamat/Keterangan Rumah, RT/Wilayah, dan Kode Warga.
 */
data class WargaCrosscheck(
    val id: String = "",
    val nama: String = "",
    val alamat: String = "",
    val wilayah: String = "",
    val kode: String = "",
    val rtId: String = "",
    val createdAt: Long = 0L,
    val response: String = "",
    val respondedAt: Long = 0L,
    val source: String = ""
) {
    val isResponded: Boolean get() = response.isNotBlank()

    companion object {
        const val RESPONSE_KNOWN = "ya_benar_kenal"
        const val RESPONSE_UNKNOWN = "tidak_kenal_perlu_dicek"
    }
}
