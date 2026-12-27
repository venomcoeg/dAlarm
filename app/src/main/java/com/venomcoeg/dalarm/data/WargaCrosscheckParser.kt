package com.venomcoeg.dalarm.data

import android.net.Uri
import android.util.Base64
import com.venomcoeg.dalarm.model.WargaCrosscheck
import com.venomcoeg.dalarm.util.RtIdNormalizer
import org.json.JSONObject
import java.util.Locale

/**
 * Parser pengumuman warga baru dari dAlarm Master.
 *
 * Format teks yang didukung:
 *   [WARGA BARU dAlarm]
 *   Nama: ...
 *   Alamat / Keterangan Rumah: ...
 *   RT / Wilayah: ...
 *   Kode Warga: ...
 *
 * Juga mendukung payload JSON dan deep link:
 *   dalarm://warga-baru?data=<teks/JSON/base64>
 *   dalarm://warga-baru?nama=...&alamat=...&rt=...&kode=...
 */
object WargaCrosscheckParser {
    const val HEADER_MARKER = "[WARGA BARU dAlarm]"

    private val HEADER_PATTERN = Regex(
        "\\[\\s*WARGA\\s+BARU\\s+dAlarm\\s*\\]",
        RegexOption.IGNORE_CASE
    )
    private val SPACE_PATTERN = Regex("[\\s\\u0000-\\u001F\\u007F]+")
    private val KEY_CLEAN_PATTERN = Regex("[^a-z0-9]+")

    fun parseSharedText(raw: String?, source: String = "share"): WargaCrosscheck? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return null

        val jsonStart = text.indexOf('{')
        val jsonEnd = text.lastIndexOf('}')
        if (jsonStart >= 0 && jsonEnd > jsonStart) {
            parseJson(text.substring(jsonStart, jsonEnd + 1), source)?.let { return it }
        }
        return parseKeyValueText(text, source)
    }

    fun parseDeepLink(uri: Uri?): WargaCrosscheck? {
        if (uri == null) return null
        if (!uri.scheme.equals("dalarm", ignoreCase = true)) return null
        if (!uri.host.equals("warga-baru", ignoreCase = true)) return null

        val payload = firstNonBlank(
            uri.getQueryParameter("data"),
            uri.getQueryParameter("text"),
            uri.getQueryParameter("q"),
            uri.getQueryParameter("payload")
        )
        if (payload != null) {
            parseSharedText(payload, "deep_link")?.let { return it }
            val decoded = decodeBase64Payload(payload)
            if (decoded != null) {
                parseSharedText(decoded, "deep_link")?.let { return it }
            }
        }

        val params = mutableMapOf<String, String>()
        uri.queryParameterNames?.forEach { name ->
            val value = uri.getQueryParameter(name)
            if (value != null) params[name] = value
        }
        return fromKeyValues(params, "deep_link")
    }

    fun fromKeyValues(raw: Map<String, String?>, source: String): WargaCrosscheck? {
        var nama = ""
        var alamat = ""
        var wilayah = ""
        var kode = ""
        var rtId = ""
        var createdAt = 0L
        var explicitId = ""

        for ((rawKey, rawValue) in raw) {
            val value = sanitizeLine(rawValue, 240)
            if (value.isEmpty()) continue
            when (normalizeKey(rawKey)) {
                "nama", "nama lengkap", "nama warga", "nama lengkap warga",
                "namalengkap", "name", "nama warga baru" -> if (nama.isBlank()) nama = value

                "alamat", "alamat keterangan rumah", "alamat rumah",
                "keterangan rumah", "alamat sesuai ktp", "address" -> if (alamat.isBlank()) alamat = value

                "rtid", "rt id", "dusun / rt", "dusun/rt", "dusun", "dusun rt" -> {
                    if (rtId.isBlank()) {
                        rtId = RtIdNormalizer.normalize(value)
                            .ifBlank { RtIdNormalizer.extract(value) }
                    }
                }

                "rt", "rt / rw", "rt rw", "rtrw" -> {
                    if (wilayah.isBlank()) wilayah = value
                    if (rtId.isBlank()) {
                        val normalized = RtIdNormalizer.normalize(value)
                            .ifBlank { RtIdNormalizer.extract(value) }
                        if (normalized.isNotBlank()) rtId = normalized
                    }
                }

                "wilayah", "rt wilayah", "wilayah rt", "rt rw wilayah" -> {
                    if (wilayah.isBlank()) wilayah = value
                    if (rtId.isBlank()) {
                        val normalized = RtIdNormalizer.normalize(value)
                            .ifBlank { RtIdNormalizer.extract(value) }
                        if (normalized.isNotBlank()) rtId = normalized
                    }
                }

                "kode", "kode warga", "kode crosscheck", "kodewarga",
                "kode warga baru" -> if (kode.isBlank()) kode = value

                "id", "crosscheck id", "crosscheckid", "dokumen id" ->
                    if (explicitId.isBlank()) explicitId = value

                "createdat", "created at", "timestamp", "waktu",
                "waktu dibuat", "dibuat" -> if (createdAt <= 0L) {
                    createdAt = value.toLongOrNull() ?: 0L
                }
            }
        }
        return build(nama, alamat, wilayah, kode, rtId, createdAt, source, explicitId)
    }

    private fun parseJson(json: String, source: String): WargaCrosscheck? {
        val root = try {
            JSONObject(json)
        } catch (_: Exception) {
            return null
        }
        val obj = root.optJSONObject("data")
            ?: root.optJSONObject("warga")
            ?: root.optJSONObject("wargaBaru")
            ?: root
        val map = mutableMapOf<String, String>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = obj.opt(key)
            if (value != null && value != JSONObject.NULL &&
                (value is String || value is Number || value is Boolean)
            ) {
                map[key] = value.toString()
            }
        }
        return fromKeyValues(map, source)
    }

    private fun parseKeyValueText(text: String, source: String): WargaCrosscheck? {
        if (!HEADER_PATTERN.containsMatchIn(text)) return null
        val map = mutableMapOf<String, String>()
        text.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || HEADER_PATTERN.matches(line)) return@forEach
            val separatorIndex = when {
                line.indexOf(':') > 0 -> line.indexOf(':')
                line.indexOf('=') > 0 -> line.indexOf('=')
                else -> -1
            }
            if (separatorIndex <= 0) return@forEach
            val key = line.substring(0, separatorIndex).trim()
            val value = line.substring(separatorIndex + 1).trim()
            if (key.isNotEmpty() && value.isNotEmpty()) map[key] = value
        }
        return fromKeyValues(map, source)
    }

    private fun build(
        nama: String,
        alamat: String,
        wilayah: String,
        kode: String,
        rtId: String,
        createdAt: Long,
        source: String,
        explicitId: String
    ): WargaCrosscheck? {
        val cleanNama = sanitizeLine(nama, 100)
        val cleanAlamat = sanitizeLine(alamat, 220)
        if (cleanNama.length < 2 || cleanAlamat.length < 3) return null

        return WargaCrosscheck(
            id = sanitizeLine(explicitId, 120),
            nama = cleanNama,
            alamat = cleanAlamat,
            wilayah = sanitizeLine(wilayah, 120).ifBlank { "Belum disebutkan" },
            kode = sanitizeLine(kode, 60),
            rtId = RtIdNormalizer.normalize(rtId),
            createdAt = createdAt,
            source = sanitizeLine(source, 40)
        )
    }

    private fun sanitizeLine(value: String?, maxLength: Int): String {
        return SPACE_PATTERN.replace(value.orEmpty(), " ").trim().take(maxLength)
    }

    private fun normalizeKey(raw: String): String {
        return KEY_CLEAN_PATTERN.replace(raw.trim().lowercase(Locale.ROOT), " ").trim()
    }

    private fun firstNonBlank(vararg values: String?): String? {
        return values.firstOrNull { !it.isNullOrBlank() }?.trim()
    }

    private fun decodeBase64Payload(raw: String): String? {
        val compact = raw.replace(' ', '+').trim()
        if (compact.length < 8) return null
        return try {
            val bytes = Base64.decode(
                compact,
                Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
            )
            bytes.toString(Charsets.UTF_8)
        } catch (_: Exception) {
            try {
                Base64.decode(compact, Base64.DEFAULT).toString(Charsets.UTF_8)
            } catch (_: Exception) {
                null
            }
        }
    }
}
