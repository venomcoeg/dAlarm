package com.venomcoeg.dalarm.data

import android.content.Context
import android.util.Log
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FirebaseFirestore
import com.venomcoeg.dalarm.model.UserProfile
import com.venomcoeg.dalarm.model.WargaCrosscheck
import com.venomcoeg.dalarm.util.FirebaseBootstrap
import com.venomcoeg.dalarm.util.RtIdNormalizer
import org.json.JSONArray
import org.json.JSONObject
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Penyimpanan lokal crosscheck warga baru + tanggapan warga.
 * Semua data tersimpan di SharedPreferences (tanpa background service/polling).
 */
class WargaCrosscheckRepository(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    data class UpsertResult(val item: WargaCrosscheck, val isNew: Boolean)

    @Synchronized
    fun list(): List<WargaCrosscheck> {
        val raw = prefs.getString(KEY_ITEMS, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            val items = mutableListOf<WargaCrosscheck>()
            for (i in 0 until array.length()) {
                array.optJSONObject(i)?.let { obj -> fromJson(obj) }?.let(items::add)
            }
            items.sortedByDescending { it.createdAt }
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun pending(): List<WargaCrosscheck> = list().filter { !it.isResponded }

    @Synchronized
    fun find(id: String): WargaCrosscheck? = list().firstOrNull { it.id == id }

    @Synchronized
    fun upsert(incoming: WargaCrosscheck): UpsertResult {
        val clean = incoming.copy(
            nama = sanitizeText(incoming.nama, 100),
            alamat = sanitizeText(incoming.alamat, 220),
            wilayah = sanitizeText(incoming.wilayah, 120).ifBlank { "Belum disebutkan" },
            kode = sanitizeText(incoming.kode, 60),
            rtId = RtIdNormalizer.normalize(incoming.rtId),
            id = sanitizeText(incoming.id, 120),
            response = "",
            respondedAt = 0L,
            source = sanitizeText(incoming.source, 40)
        )
        if (clean.nama.isBlank() || clean.alamat.isBlank()) {
            return UpsertResult(clean, false)
        }

        val now = System.currentTimeMillis()
        val items = list().toMutableList()
        val existingIndex = items.indexOfFirst { matches(it, clean) }
        if (existingIndex >= 0) {
            val old = items[existingIndex]
            val merged = old.copy(
                nama = clean.nama.ifBlank { old.nama },
                alamat = clean.alamat.ifBlank { old.alamat },
                wilayah = clean.wilayah.ifBlank { old.wilayah },
                kode = clean.kode.ifBlank { old.kode },
                rtId = clean.rtId.ifBlank { RtIdNormalizer.normalize(old.rtId) },
                createdAt = if (old.createdAt > 0L) old.createdAt else clean.createdAt.takeIf { it > 0L } ?: now,
                source = if (old.source.isNotBlank()) old.source else clean.source
            )
            items[existingIndex] = merged
            persist(items)
            return UpsertResult(merged, false)
        }

        val item = clean.copy(
            id = clean.id.ifBlank {
                if (clean.kode.isNotBlank()) "kode:${clean.kode}"
                else "warga-$now-${UUID.randomUUID().toString().take(8)}"
            },
            createdAt = clean.createdAt.takeIf { it > 0L } ?: now
        )
        items.add(item)
        persist(items)
        return UpsertResult(item, true)
    }

    @Synchronized
    fun respond(id: String, response: String): WargaCrosscheck? {
        if (response != WargaCrosscheck.RESPONSE_KNOWN &&
            response != WargaCrosscheck.RESPONSE_UNKNOWN
        ) return null
        val items = list().toMutableList()
        val index = items.indexOfFirst { it.id == id }
        if (index < 0) return null
        val updated = items[index].copy(
            response = response,
            respondedAt = System.currentTimeMillis()
        )
        items[index] = updated
        persist(items)
        return updated
    }

    /**
     * Sinkronisasi satu kali (bukan realtime listener) dari koleksi Firestore
     * `warga_baru` milik RT pengguna, hanya bila Firebase sudah dikonfigurasi.
     */
    fun syncFromFirestore(profile: UserProfile, onNew: (List<WargaCrosscheck>) -> Unit) {
        if (!FirebaseBootstrap.isFirestoreReady(appContext)) return
        try {
            FirebaseFirestore.getInstance()
                .collection(COLLECTION_GROUPS)
                .document(profile.effectiveGroupId)
                .collection(COLLECTION_WARGA_BARU)
                .limit(50)
                .get()
                .addOnSuccessListener { snapshot ->
                    val newItems = mutableListOf<WargaCrosscheck>()
                    for (document in snapshot.documents) {
                        val raw = document.data ?: continue
                        val rtId = RtIdNormalizer.normalize(valueString(raw["rtId"]))
                        val docGroupId = valueString(raw["groupId"]).trim()
                        if (docGroupId.isNotBlank() &&
                            !docGroupId.equals(profile.effectiveGroupId, ignoreCase = true)
                        ) {
                            continue
                        }
                        val fields = mutableMapOf<String, String>()
                        raw.forEach { (key, value) ->
                            if (value != null) fields[key] = valueString(value)
                        }
                        fields["rtId"] = rtId.ifBlank { RtIdNormalizer.normalize(profile.rtId) }
                        fields["id"] = document.id
                        val parsed = WargaCrosscheckParser.fromKeyValues(fields, "firestore")
                            ?: continue
                        val result = upsert(parsed)
                        if (result.isNew && !result.item.isResponded) newItems.add(result.item)
                    }
                    if (newItems.isNotEmpty()) onNew(newItems)
                }
        } catch (error: Exception) {
            // Firebase opsional; kegagalan tidak boleh mengganggu alur lokal, tetapi tetap dicatat.
            Log.w("WargaCrosscheckRepository", "Sinkronisasi warga_baru dari Firestore gagal.", error)
        }
    }

    private fun matches(existing: WargaCrosscheck, incoming: WargaCrosscheck): Boolean {
        if (incoming.kode.isNotBlank() && existing.kode.isNotBlank()) {
            return existing.kode.equals(incoming.kode, ignoreCase = true)
        }
        if (incoming.id.isNotBlank() && existing.id.isNotBlank()) {
            return existing.id == incoming.id
        }
        return normalize(existing.nama) == normalize(incoming.nama) &&
            normalize(existing.alamat) == normalize(incoming.alamat) &&
            normalize(existing.wilayah) == normalize(incoming.wilayah)
    }

    private fun normalize(value: String): String =
        value.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")

    private fun sanitizeText(value: String?, maxLength: Int): String =
        value.orEmpty()
            .replace(Regex("[\\s\\u0000-\\u001F\\u007F]+"), " ")
            .trim()
            .take(maxLength)

    private fun persist(items: List<WargaCrosscheck>) {
        val array = JSONArray()
        items.forEach { item -> array.put(toJson(item)) }
        prefs.edit().putString(KEY_ITEMS, array.toString()).apply()
    }

    private fun toJson(item: WargaCrosscheck): JSONObject = JSONObject().apply {
        put("id", item.id)
        put("nama", item.nama)
        put("alamat", item.alamat)
        put("wilayah", item.wilayah)
        put("kode", item.kode)
        put("rtId", item.rtId)
        put("createdAt", item.createdAt)
        put("response", item.response)
        put("respondedAt", item.respondedAt)
        put("source", item.source)
    }

    private fun fromJson(obj: JSONObject): WargaCrosscheck? {
        val id = obj.optString("id").trim()
        val nama = obj.optString("nama").trim()
        val alamat = obj.optString("alamat").trim()
        if (id.isEmpty() && nama.isEmpty() && alamat.isEmpty()) return null
        return WargaCrosscheck(
            id = id,
            nama = nama,
            alamat = alamat,
            wilayah = obj.optString("wilayah").trim(),
            kode = obj.optString("kode").trim(),
            rtId = RtIdNormalizer.normalize(obj.optString("rtId")),
            createdAt = obj.optLong("createdAt", 0L),
            response = obj.optString("response").trim(),
            respondedAt = obj.optLong("respondedAt", 0L),
            source = obj.optString("source").trim()
        )
    }

    private fun valueString(value: Any?): String = when (value) {
        null -> ""
        is String -> value
        is Number -> value.toLong().toString()
        is Boolean -> value.toString()
        is Timestamp -> value.toDate().time.toString()
        is Date -> value.time.toString()
        else -> ""
    }

    companion object {
        private const val PREFS_NAME = "dalarm_warga_crosscheck_v1"
        private const val KEY_ITEMS = "items"
        const val COLLECTION_GROUPS = "groups"
        const val COLLECTION_WARGA_BARU = "warga_baru"
    }
}
