package com.venomcoeg.dalarm.data

import android.content.Context
import com.google.firebase.firestore.FirebaseFirestore
import com.venomcoeg.dalarm.model.InfoItem
import com.venomcoeg.dalarm.util.FirebaseBootstrap
import com.venomcoeg.dalarm.util.RtIdNormalizer
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

/** Penyimpanan Info Lingkungan pada groups/{groupId}/info. */
class InfoRepository(context: Context) {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(LOCAL_INFO, Context.MODE_PRIVATE)

    fun saveInfo(info: InfoItem, callback: (Result<InfoItem>) -> Unit) {
        val cleanGroup = normalizedGroupId(info.groupId)
        val item = info.copy(
            id = info.id.ifBlank { UUID.randomUUID().toString() },
            groupId = cleanGroup,
            rtId = RtIdNormalizer.normalize(info.rtId),
            waktuKirim = info.waktuKirim.takeIf { it > 0L } ?: System.currentTimeMillis()
        )

        if (!isFirebaseReady()) {
            cacheIncoming(item)
            callback(Result.success(item))
            return
        }

        try {
            FirebaseFirestore.getInstance()
                .collection(FIRESTORE_GROUPS)
                .document(cleanGroup)
                .collection(COLLECTION_INFO)
                .document(item.id)
                .set(item)
                .addOnSuccessListener {
                    cacheIncoming(item)
                    callback(Result.success(item))
                }
                .addOnFailureListener { error -> callback(Result.failure(error)) }
        } catch (error: Exception) {
            callback(Result.failure(error))
        }
    }

    fun loadInfo(groupId: String, callback: (Result<List<InfoItem>>) -> Unit) {
        val cleanGroup = normalizedGroupId(groupId)
        if (!isFirebaseReady()) {
            callback(Result.success(readLocal(cleanGroup)))
            return
        }

        try {
            FirebaseFirestore.getInstance()
                .collection(FIRESTORE_GROUPS)
                .document(cleanGroup)
                .collection(COLLECTION_INFO)
                .get()
                .addOnSuccessListener { snapshot ->
                    val items = snapshot.documents.mapNotNull { document ->
                        val data = document.data ?: return@mapNotNull null
                        infoFromMap(document.id, data).copy(groupId = cleanGroup)
                    }.sortedByDescending { it.waktuKirim }
                    items.forEach { cacheIncoming(it) }
                    callback(Result.success(items))
                }
                .addOnFailureListener { error -> callback(Result.failure(error)) }
        } catch (error: Exception) {
            callback(Result.failure(error))
        }
    }

    /** Menyimpan salinan lokal agar tab Info Lingkungan tetap bisa dibaca tanpa jaringan. */
    fun cacheIncoming(info: InfoItem) {
        val cleanGroup = normalizedGroupId(info.groupId)
        val item = info.copy(groupId = cleanGroup)
        if (item.id.isBlank() || item.judul.isBlank()) return
        synchronized(LOCAL_LOCK) {
            val current = readLocal(null).toMutableList()
            current.removeAll { it.id == item.id && it.groupId == cleanGroup }
            current.add(item)
            val json = JSONArray()
            current.sortedByDescending { it.waktuKirim }.forEach { json.put(it.toJson()) }
            preferences.edit().putString(KEY_ITEMS, json.toString()).apply()
        }
    }

    fun removeLocal(id: String, groupId: String) {
        synchronized(LOCAL_LOCK) {
            val cleanGroup = normalizedGroupId(groupId)
            val current = readLocal(null).filterNot { it.id == id && it.groupId == cleanGroup }
            val json = JSONArray()
            current.forEach { json.put(it.toJson()) }
            preferences.edit().putString(KEY_ITEMS, json.toString()).apply()
        }
    }

    fun clearLocal() {
        preferences.edit().remove(KEY_ITEMS).apply()
    }

    private fun readLocal(groupId: String?): List<InfoItem> {
        val raw = preferences.getString(KEY_ITEMS, null) ?: return emptyList()
        return try {
            val json = JSONArray(raw)
            buildList {
                for (index in 0 until json.length()) {
                    val item = json.optJSONObject(index)?.toInfo() ?: continue
                    if (groupId == null || item.groupId == groupId) add(item)
                }
            }.sortedByDescending { it.waktuKirim }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun normalizedGroupId(raw: String): String =
        raw.trim().uppercase(Locale.ROOT).ifBlank { "UMUM000001" }

    private fun InfoItem.toJson() = JSONObject().apply {
        put("id", id)
        put("groupId", groupId)
        put("jenis", jenis)
        put("judul", judul)
        put("isi", isi)
        put("pengirimUid", pengirimUid)
        put("pengirimNama", pengirimNama)
        put("nomorRumahBlok", nomorRumahBlok)
        put("rtId", rtId)
        put("waktuKirim", waktuKirim)
    }

    private fun JSONObject.toInfo() = InfoItem(
        id = optString("id"),
        groupId = optString("groupId"),
        jenis = optString("jenis", "Pengumuman Lingkungan"),
        judul = optString("judul"),
        isi = optString("isi"),
        pengirimUid = optString("pengirimUid"),
        pengirimNama = optString("pengirimNama"),
        nomorRumahBlok = optString("nomorRumahBlok"),
        rtId = RtIdNormalizer.normalize(optString("rtId")),
        waktuKirim = optLong("waktuKirim", 0L)
    )

    private fun infoFromMap(id: String, data: Map<String, Any>): InfoItem = InfoItem(
        id = id,
        groupId = data["groupId"] as? String ?: "",
        jenis = data["jenis"] as? String ?: "Pengumuman Lingkungan",
        judul = data["judul"] as? String ?: "",
        isi = data["isi"] as? String ?: "",
        pengirimUid = data["pengirimUid"] as? String ?: "",
        pengirimNama = data["pengirimNama"] as? String ?: "",
        nomorRumahBlok = data["nomorRumahBlok"] as? String ?: "",
        rtId = RtIdNormalizer.normalize(data["rtId"] as? String),
        waktuKirim = (data["waktuKirim"] as? Number)?.toLong() ?: 0L
    )

    private fun isFirebaseReady(): Boolean = FirebaseBootstrap.isFirestoreReady(appContext)

    private companion object {
        const val LOCAL_INFO = "dalarm_local_info"
        const val KEY_ITEMS = "info_items_json"
        const val FIRESTORE_GROUPS = "groups"
        const val COLLECTION_INFO = "info"
        val LOCAL_LOCK = Any()
    }
}
