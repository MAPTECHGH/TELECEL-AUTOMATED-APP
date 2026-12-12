package com.mavetech.telecelrelay

import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Order statuses as the site names them, with a symbol so status never depends on colour alone. */
enum class Tone { GOOD, WARN, BAD, MUTED, INFO }

class StatusLook(val label: String, val symbol: String, val tone: Tone)

object Format {
    private val dateTime = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm:ss", Locale.ENGLISH)
    private val shortTime = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.ENGLISH)

    fun status(s: String): StatusLook = when (s) {
        "delivered" -> StatusLook("Delivered", "✓", Tone.GOOD)
        "processing" -> StatusLook("Processing", "⟳", Tone.INFO)
        "queued" -> StatusLook("Queued", "⏳", Tone.WARN)
        "review" -> StatusLook("Needs review", "!", Tone.BAD)
        "failed" -> StatusLook("Failed", "✕", Tone.BAD)
        "refunded" -> StatusLook("Refunded", "↺", Tone.MUTED)
        "placed" -> StatusLook("Placed", "•", Tone.MUTED)
        else -> StatusLook(s.replaceFirstChar { it.uppercase() }, "•", Tone.MUTED)
    }

    fun instant(iso: String?): Instant? = try {
        if (iso.isNullOrBlank() || iso == "null") null else Instant.parse(iso)
    } catch (e: Exception) {
        null
    }

    fun dateTime(iso: String?, zone: ZoneId = ZoneId.systemDefault()): String =
        instant(iso)?.atZone(zone)?.format(dateTime) ?: "–"

    fun short(iso: String?, zone: ZoneId = ZoneId.systemDefault()): String =
        instant(iso)?.atZone(zone)?.format(shortTime) ?: "–"

    fun ago(ms: Long, now: Long = System.currentTimeMillis()): String {
        if (ms <= 0L) return "never"
        val s = (now - ms) / 1000
        return when {
            s < 5 -> "just now"
            s < 60 -> "${s}s ago"
            s < 3600 -> "${s / 60} min ago"
            s < 86_400 -> "${s / 3600} h ago"
            else -> "${s / 86_400} d ago"
        }
    }

    fun money(v: String?): String {
        val n = v?.toDoubleOrNull() ?: 0.0
        val f = NumberFormat.getNumberInstance(Locale.ENGLISH).apply { minimumFractionDigits = 2; maximumFractionDigits = 2 }
        return "GHS ${f.format(n)}"
    }

    fun gb(v: String?): String {
        val n = v?.toDoubleOrNull() ?: return "–"
        val f = NumberFormat.getNumberInstance(Locale.ENGLISH).apply { minimumFractionDigits = 0; maximumFractionDigits = 2 }
        return "${f.format(n)} GB"
    }

    /** Pairing link inside the site's QR code: telecelrelay://pair?… (redbundle) or maptelrelay://pair?… (maptel). */
    fun parsePairLink(raw: String): Pair<String, String>? {
        val t = raw.trim()
        if (!t.startsWith("telecelrelay://pair?") && !t.startsWith("maptelrelay://pair?")) return null
        val query = t.substringAfter('?')
        val params = query.split('&').mapNotNull {
            val i = it.indexOf('=')
            if (i <= 0) null else it.substring(0, i) to java.net.URLDecoder.decode(it.substring(i + 1), "UTF-8")
        }.toMap()
        val site = params["site"]?.trim()?.trimEnd('/') ?: return null
        val code = params["code"]?.trim() ?: return null
        if (!Regex("^[A-Za-z0-9_-]{30,40}$").matches(code)) return null
        if (!site.startsWith("https://") && !site.startsWith("http://")) return null
        return site to code
    }
}
