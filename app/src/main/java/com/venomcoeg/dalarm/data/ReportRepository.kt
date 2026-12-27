package com.venomcoeg.dalarm.data

import android.content.Context
import com.google.firebase.firestore.FirebaseFirestore
import com.venomcoeg.dalarm.model.ReportItem
import com.venomcoeg.dalarm.util.FirebaseBootstrap
import com.venomcoeg.dalarm.util.RtIdNormalizer
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

/** Penyimpanan laporan darurat pada groups/{groupId}/alarms. */
class ReportRepository(context: Context) {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(LOCAL_REPORTS, Context.MODE_PRIVATE)

    fun saveReport(groupId: String, report: ReportItem, callback: (Result<ReportItem>) -> Unit) {
        val cleanGroup = normalizedGroupId(groupId)
        val reportWithId = report.copy(
            id = report.id.ifBlank { UUID.randomUUID().toString() },
            groupId = cleanGroup,
            rtId = RtIdNormalizer.normalize(report.rtId),
            timestamp = report.timestamp.takeIf { it > 0L } ?: System.currentTimeMillis()
        )

        if (!isFirebaseReady()) {
            saveLocal(reportWithId)
            callback(Result.success(reportWithId))
            return
        }

        try {
            val document = FirebaseFirestore.getInstance()
                .collection(FIRESTORE_GROUPS)
                .document(cleanGroup)
                .collection(COLLECTION_ALARMS)
                .document(reportWithId.id)
            document.set(reportWithId)
                .addOnSuccessListener { callback(Result.success(reportWithId)) }
                .addOnFailureListener { error -> callback(Result.failure(error)) }
        } catch (error: Exception) {
            callback(Result.failure(error))
        }
    }

    /** Fetches once with Firestore get(); this deliberately does not attach a realtime listener. */
    fun loadReports(groupId: String, callback: (Result<List<ReportItem>>) -> Unit) {
        val cleanGroup = normalizedGroupId(groupId)
        if (!isFirebaseReady()) {
            callback(Result.success(readLocal(cleanGroup)))
            return
        }

        try {
            FirebaseFirestore.getInstance()
                .collection(FIRESTORE_GROUPS)
                .document(cleanGroup)
                .collection(COLLECTION_ALARMS)
                .get()
                .addOnSuccessListener { snapshot ->
                    val reports = snapshot.documents.mapNotNull { document ->
                        val data = document.data ?: return@mapNotNull null
                        reportFromMap(document.id, data).copy(groupId = cleanGroup)
                    }.sortedByDescending { it.timestamp }
                    callback(Result.success(reports))
                }
                .addOnFailureListener { error -> callback(Result.failure(error)) }
        } catch (error: Exception) {
            callback(Result.failure(error))
        }
    }

    private fun saveLocal(report: ReportItem) {
        synchronized(LOCAL_LOCK) {
            val current = readLocal(null).toMutableList()
            current.removeAll { it.id == report.id && it.groupId == report.groupId }
            current.add(report)
            val json = JSONArray()
            current.forEach { item -> json.put(item.toJson()) }
            preferences.edit().putString(KEY_REPORTS, json.toString()).apply()
        }
    }

    private fun readLocal(groupId: String?): List<ReportItem> {
        val raw = preferences.getString(KEY_REPORTS, null) ?: return emptyList()
        return try {
            val json = JSONArray(raw)
            buildList {
                for (index in 0 until json.length()) {
                    val item = json.optJSONObject(index)?.toReport() ?: continue
                    if (groupId == null || item.groupId == groupId) add(item)
                }
            }.sortedByDescending { it.timestamp }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun normalizedGroupId(raw: String): String =
        raw.trim().uppercase(Locale.ROOT).ifBlank { "UMUM000001" }

    private fun ReportItem.toJson() = JSONObject().apply {
        put("id", id)
        put("pelaporUid", pelaporUid)
        put("pelaporNama", pelaporNama)
        put("nomorRumahBlok", nomorRumahBlok)
        put("rtId", rtId)
        put("groupId", groupId)
        put("kategori", kategori)
        put("criterion", criterion)
        put("judulRingkas", judulRingkas)
        put("detailIsi", detailIsi)
        put("waktuKejadian", waktuKejadian)
        put("timestamp", timestamp)
        put("latitude", latitude ?: JSONObject.NULL)
        put("longitude", longitude ?: JSONObject.NULL)
    }

    private fun JSONObject.toReport() = ReportItem(
        id = optString("id"),
        pelaporUid = optString("pelaporUid"),
        pelaporNama = optString("pelaporNama"),
        nomorRumahBlok = optString("nomorRumahBlok"),
        rtId = RtIdNormalizer.normalize(optString("rtId")),
        groupId = optString("groupId", ""),
        kategori = optString("kategori", "info"),
        criterion = optString("criterion", ""),
        judulRingkas = optString("judulRingkas"),
        detailIsi = optString("detailIsi"),
        waktuKejadian = optString("waktuKejadian"),
        timestamp = optLong("timestamp"),
        latitude = nullableDouble("latitude"),
        longitude = nullableDouble("longitude")
    )

    private fun JSONObject.nullableDouble(key: String): Double? =
        if (has(key) && !isNull(key)) optDouble(key).takeUnless { it.isNaN() } else null

    private fun reportFromMap(id: String, data: Map<String, Any>): ReportItem = ReportItem(
        id = id,
        pelaporUid = data["pelaporUid"] as? String ?: "",
        pelaporNama = data["pelaporNama"] as? String ?: "",
        nomorRumahBlok = data["nomorRumahBlok"] as? String ?: "",
        rtId = RtIdNormalizer.normalize(data["rtId"] as? String),
        groupId = data["groupId"] as? String ?: "",
        kategori = data["kategori"] as? String ?: "info",
        criterion = data["criterion"] as? String ?: "",
        judulRingkas = data["judulRingkas"] as? String ?: "",
        detailIsi = data["detailIsi"] as? String ?: "",
        waktuKejadian = data["waktuKejadian"] as? String ?: "",
        timestamp = (data["timestamp"] as? Number)?.toLong() ?: 0L,
        latitude = (data["latitude"] as? Number)?.toDouble(),
        longitude = (data["longitude"] as? Number)?.toDouble()
    )

    private fun isFirebaseReady(): Boolean = FirebaseBootstrap.isFirestoreReady(appContext)

    private companion object {
        const val LOCAL_REPORTS = "dalarm_local_reports"
        const val KEY_REPORTS = "reports_json"
        const val FIRESTORE_GROUPS = "groups"
        const val COLLECTION_ALARMS = "alarms"
        val LOCAL_LOCK = Any()
    }
}
