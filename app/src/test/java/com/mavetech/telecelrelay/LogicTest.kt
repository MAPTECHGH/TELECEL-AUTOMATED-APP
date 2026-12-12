package com.mavetech.telecelrelay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId

/** Plain JVM tests for the app's logic that must match the website exactly. */
class LogicTest {
    @Test
    fun signatureMatchesTheWebsite() {
        // Same key, time and body signed by the website's Node code (crypto.createHmac("sha256", key).update(`${time}.${raw}`)).
        val key = "f19bb699abb19c5468204de1bba3abba250f2721652c2fea3db511543a25249c"
        assertEquals("a26f4fde80a15d41d83ce645df5206bcf2abb6b84138a7a82bd08fea45caffb5", SiteApi.hmacHex(key, "1797070000.{\"info\":{}}"))
    }

    @Test
    fun pairLinkFromTheSiteQr() {
        val token = "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789_-ab"
        val ok = Format.parsePairLink("telecelrelay://pair?site=https%3A%2F%2Fredbundle.top&code=$token")
        assertNotNull(ok)
        assertEquals("https://redbundle.top", ok!!.first)
        assertEquals(token, ok.second)
        // maptel's QR code (Maptel Relay build) is read the same way; other apps' links are not.
        val m = Format.parsePairLink("maptelrelay://pair?site=https%3A%2F%2Fmaptel.top&code=$token")
        assertEquals("https://maptel.top", m!!.first)
        assertNull(Format.parsePairLink("otherapp://pair?site=https%3A%2F%2Fmaptel.top&code=$token"))
    }

    @Test
    fun pairLinkRejectsAnythingElse() {
        assertNull(Format.parsePairLink("https://redbundle.top"))
        assertNull(Format.parsePairLink("telecelrelay://pair?site=https%3A%2F%2Fx.com&code=12345678")) // short codes are typed, not scanned
        assertNull(Format.parsePairLink("telecelrelay://pair?code=AbCdEfGhIjKlMnOpQrStUvWxYz0123456789"))
        assertNull(Format.parsePairLink("telecelrelay://pair?site=ftp%3A%2F%2Fx.com&code=AbCdEfGhIjKlMnOpQrStUvWxYz0123456789"))
        assertNull(Format.parsePairLink("telecelrelay://pair?site=https%3A%2F%2Fx.com&code=AbCdEf<script>IjKlMnOpQrStUvWxYz0123"))
    }

    @Test
    fun statusLabelsAlwaysHaveWordsAndSymbols() {
        for (s in listOf("queued", "processing", "delivered", "review", "failed", "refunded")) {
            val l = Format.status(s)
            assert(l.label.isNotBlank() && l.symbol.isNotBlank())
        }
        assertEquals("Needs review", Format.status("review").label)
        assertEquals(Tone.GOOD, Format.status("delivered").tone)
    }

    @Test
    fun datesShowSeconds() {
        assertEquals("12 Dec 2026, 10:50:41", Format.dateTime("2026-12-12T10:50:41.123Z", ZoneId.of("UTC")))
        assertEquals("–", Format.dateTime(null))
        assertEquals("–", Format.dateTime("null"))
    }

    @Test
    fun moneyAndGb() {
        assertEquals("GHS 1,234.50", Format.money("1234.5"))
        assertEquals("2,829.49 GB", Format.gb("2829.49"))
        assertEquals("10 GB", Format.gb("10.00"))
        assertEquals("–", Format.gb(null))
    }

    @Test
    fun ago() {
        val now = 1_000_000_000L
        assertEquals("never", Format.ago(0, now))
        assertEquals("30s ago", Format.ago(now - 30_000, now))
        assertEquals("5 min ago", Format.ago(now - 300_000, now))
    }

    @Test
    fun siteAddress() {
        assertEquals("https://redbundle.top", SiteApi.normaliseSite(" redbundle.top/ "))
        assertEquals("https://redbundle.top", SiteApi.normaliseSite("https://redbundle.top"))
    }
}
