package com.venomcoeg.dalarm.util

import java.util.Locale

/**
 * Normalizes berbagai penulisan nomor RT menjadi format kanonik `rt_XX`
 * (mis. `rt 006` / `RT_6` / `006` -> `rt_06`).
 *
 * Tidak pernah mengembalikan fallback nomor RT default; input yang tidak mengandung RT
 * yang valid akan menghasilkan string kosong.
 */
object RtIdNormalizer {
    private val STRICT_RT_PATTERN = Regex(
        "^(?:(?:rt|rts)(?:[\\s._:-]*[/]?[\\s._:-]*rw)?[\\s._:-]*)?0*([0-9]{1,2})" +
            "(?:\\s*(?:[/,.-]|\\s)\\s*(?:rw[\\s._:-]*)?0*[0-9]{1,2})?$",
        RegexOption.IGNORE_CASE
    )

    private val INLINE_RT_PATTERN = Regex(
        "(?:^|[^a-z0-9])rt(?:[\\s._:-]*[/]?[\\s._:-]*rw)?[\\s._:-]*0*([0-9]{1,2})(?![0-9])",
        RegexOption.IGNORE_CASE
    )

    fun normalize(raw: String?): String {
        val cleaned = raw.orEmpty().trim().replace(Regex("\\s+"), " ")
        if (cleaned.isEmpty()) return ""
        val match = STRICT_RT_PATTERN.matchEntire(cleaned) ?: return ""
        return format(match.groupValues.getOrNull(1))
    }

    fun extract(raw: String?): String {
        val strict = normalize(raw)
        if (strict.isNotEmpty()) return strict
        val cleaned = raw.orEmpty().trim().replace(Regex("\\s+"), " ")
        if (cleaned.isEmpty()) return ""
        val match = INLINE_RT_PATTERN.find(cleaned) ?: return ""
        return format(match.groupValues.getOrNull(1))
    }

    private fun format(digits: String?): String {
        val number = digits?.toIntOrNull() ?: return ""
        if (number !in 0..99) return ""
        return "rt_" + number.toString().padStart(2, '0').lowercase(Locale.ROOT)
    }
}
