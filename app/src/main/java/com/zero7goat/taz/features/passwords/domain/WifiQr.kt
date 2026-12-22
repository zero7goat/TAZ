package com.zero7goat.taz.features.passwords.domain

import com.zero7goat.taz.core.fields.CustomField
import com.zero7goat.taz.core.fields.FieldType

/** The QR code text phones understand as "join this Wi-Fi network". */
object WifiQr {
    /** The code for a Wi-Fi entry, or null without a network name, or a password (unless it is marked open). */
    fun textFor(name: String, password: String, fields: List<CustomField>): String? {
        fun named(vararg words: String) = fields.firstOrNull { f -> f.value.isNotBlank() && words.any { f.label.contains(it, ignoreCase = true) } }
        val ssid = named("network", "ssid")?.value ?: name
        val key = password.ifEmpty { fields.firstOrNull { it.type == FieldType.SECRET && it.value.isNotEmpty() }?.value.orEmpty() }
        val security = named("security")?.value.orEmpty()
        if (key.isEmpty() && listOf("none", "open", "no password").none { security.trim().equals(it, ignoreCase = true) }) return null
        return text(ssid, key, security)
    }

    fun text(ssid: String, password: String, security: String): String? {
        if (ssid.isBlank()) return null
        val type = when {
            password.isEmpty() -> "nopass"
            security.contains("WEP", ignoreCase = true) -> "WEP"
            else -> "WPA"
        }
        return "WIFI:T:$type;S:${escape(ssid.trim())};" + (if (type == "nopass") "" else "P:${escape(password)};") + ";"
    }

    private fun escape(value: String) = value.replace(Regex("([\\\\;,:\"])")) { "\\" + it.value }
}
