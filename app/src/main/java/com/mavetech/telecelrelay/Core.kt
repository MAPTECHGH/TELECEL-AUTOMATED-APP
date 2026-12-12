package com.mavetech.telecelrelay

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Saved settings: the site this phone is paired with, and its key.
 * The key is stored encrypted with a key held in the Android Keystore (see [Secure]); 1.x stored it in plain text,
 * and it is moved to the encrypted form the first time it is read.
 */
object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("relay", Context.MODE_PRIVATE)

    fun site(c: Context): String = sp(c).getString("site", "") ?: ""
    fun deviceId(c: Context): String = sp(c).getString("id", "") ?: ""

    @Synchronized
    fun key(c: Context): String {
        val p = sp(c)
        val old = p.getString("key", null)
        if (!old.isNullOrEmpty()) {
            val enc = Secure.encrypt(old)
            if (enc != null) p.edit().putString("keyEnc", enc).remove("key").apply()
            return old
        }
        val enc = p.getString("keyEnc", null) ?: return ""
        return Secure.decrypt(enc) ?: ""
    }
    fun siteName(c: Context): String = sp(c).getString("siteName", "") ?: ""
    fun paired(c: Context): Boolean = site(c).isNotEmpty() && deviceId(c).isNotEmpty() && key(c).isNotEmpty()
    fun wantRunning(c: Context): Boolean = sp(c).getBoolean("run", false)
    fun setWantRunning(c: Context, v: Boolean) = sp(c).edit().putBoolean("run", v).apply()

    fun savePairing(c: Context, site: String, id: String, key: String, siteName: String): Boolean {
        val enc = Secure.encrypt(key) ?: return false
        sp(c).edit().putString("site", site).putString("id", id).putString("keyEnc", enc).remove("key")
            .putString("siteName", siteName).putBoolean("run", true).apply()
        RelayState.revoked = false
        return true
    }

    fun unpair(c: Context) {
        sp(c).edit().remove("site").remove("id").remove("key").remove("keyEnc").remove("siteName").remove("adminName")
            .putBoolean("run", false).putInt("lastReview", 0).apply()
        RelayState.revoked = false
    }

    // App preferences
    fun onboarded(c: Context) = sp(c).getBoolean("onboarded", false)
    fun setOnboarded(c: Context) = sp(c).edit().putBoolean("onboarded", true).apply()
    fun lockEnabled(c: Context) = sp(c).getBoolean("lock", false)
    fun setLockEnabled(c: Context, v: Boolean) = sp(c).edit().putBoolean("lock", v).apply()
    /** "system" | "light" | "dark" */
    fun theme(c: Context) = sp(c).getString("theme", "system") ?: "system"
    fun setTheme(c: Context, v: String) = sp(c).edit().putString("theme", v).apply()
    fun notify(c: Context, kind: String) = sp(c).getBoolean("notify_$kind", true)
    fun setNotify(c: Context, kind: String, v: Boolean) = sp(c).edit().putBoolean("notify_$kind", v).apply()
    fun aboutShown(c: Context) = sp(c).getBoolean("aboutShown", false)
    fun setAboutShown(c: Context) = sp(c).edit().putBoolean("aboutShown", true).apply()
    fun adminName(c: Context) = sp(c).getString("adminName", "") ?: ""
    fun setAdminName(c: Context, v: String) = sp(c).edit().putString("adminName", v).apply()
    fun lastReview(c: Context) = sp(c).getInt("lastReview", 0)
    fun setLastReview(c: Context, v: Int) = sp(c).edit().putInt("lastReview", v).apply()

    /** SMS waiting to be sent to the site (kept until the site confirms it). */
    @Synchronized
    fun pendingSms(c: Context): JSONArray = try {
        JSONArray(sp(c).getString("sms", "[]") ?: "[]")
    } catch (e: Exception) {
        JSONArray()
    }

    @Synchronized
    fun addSms(c: Context, sender: String, body: String, time: Long) {
        val list = pendingSms(c)
        list.put(JSONObject().put("sender", sender).put("body", body).put("time", time))
        // Keep only the latest 20.
        val out = JSONArray()
        val from = if (list.length() > 20) list.length() - 20 else 0
        for (i in from until list.length()) out.put(list.get(i))
        sp(c).edit().putString("sms", out.toString()).apply()
    }

    @Synchronized
    fun removeSms(c: Context, time: Long, body: String) {
        val list = pendingSms(c)
        val out = JSONArray()
        for (i in 0 until list.length()) {
            val o = list.getJSONObject(i)
            if (o.optLong("time") == time && o.optString("body") == body) continue
            out.put(o)
        }
        sp(c).edit().putString("sms", out.toString()).apply()
    }
}

/** What the app is doing right now (shown on the screen and in the notification). */
object RelayState {
    @Volatile var connection: String = "Not started"
    @Volatile var connected: Boolean = false
    @Volatile var lastContact: Long = 0
    @Volatile var portalState: String = "loading"
    @Volatile var portalNote: String = ""
    @Volatile var lastRequest: String = ""
    @Volatile var lastRequestAt: Long = 0
    @Volatile var requests: Int = 0
    @Volatile var lastOtp: String = ""
    @Volatile var lastOtpAt: Long = 0
    @Volatile var testResult: String = ""
    @Volatile var running: Boolean = false
    /** The site refused this phone's key (removed on the site): the app asks to pair again. */
    @Volatile var revoked: Boolean = false
}

class SiteReply(val code: Int, val json: JSONObject?)

/** Talks to the website. Every call except pairing is signed with this phone's key. */
object SiteApi {
    fun normaliseSite(input: String): String {
        var s = input.trim().trimEnd('/')
        if (s.isEmpty()) return ""
        if (!s.startsWith("http://") && !s.startsWith("https://")) s = "https://$s"
        return s
    }

    /** Only https sites (plain http to this phone itself is allowed in debug builds, for tests). */
    fun allowedSite(s: String): Boolean =
        s.startsWith("https://") || (BuildConfig.DEBUG && (s.startsWith("http://127.0.0.1") || s.startsWith("http://localhost")))

    fun hmacHex(key: String, text: String): String = hmac(key, text)

    private fun hmac(key: String, text: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    @Throws(IOException::class)
    private fun send(url: String, raw: String, headers: Map<String, String>, readTimeoutMs: Int): SiteReply {
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 15_000
            conn.readTimeout = readTimeoutMs
            conn.doOutput = true
            conn.useCaches = false
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "application/json")
            for ((k, v) in headers) conn.setRequestProperty(k, v)
            val bytes = raw.toByteArray(Charsets.UTF_8)
            conn.setFixedLengthStreamingMode(bytes.size)
            conn.outputStream.use { it.write(bytes) }
            val code = conn.responseCode
            val stream = if (code >= 400) conn.errorStream else conn.inputStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            val json = try {
                JSONObject(text)
            } catch (e: Exception) {
                null
            }
            return SiteReply(code, json)
        } finally {
            conn.disconnect()
        }
    }

    @Throws(IOException::class)
    fun signed(c: Context, path: String, body: JSONObject, readTimeoutMs: Int = 30_000): SiteReply {
        val raw = body.toString()
        val time = (System.currentTimeMillis() / 1000).toString()
        val headers = mapOf(
            "X-Relay-Device" to Prefs.deviceId(c),
            "X-Relay-Time" to time,
            "X-Relay-Sign" to hmac(Prefs.key(c), "$time.$raw"),
        )
        return send(Prefs.site(c) + path, raw, headers, readTimeoutMs)
    }

    @Throws(IOException::class)
    fun pair(site: String, code: String, name: String): SiteReply {
        val raw = JSONObject().put("code", code).put("name", name).toString()
        return send("$site/relay-app/pair", raw, emptyMap(), 20_000)
    }
}

/** Sends Telecel's SMS to the site; anything that fails stays saved and is tried again later. */
object SmsForwarder {
    private val lock = Any()

    fun looksLikeTelecel(sender: String, body: String): Boolean =
        sender.contains("telecel", ignoreCase = true) || Regex("verification\\s+code", RegexOption.IGNORE_CASE).containsMatchIn(body)

    fun flush(c: Context) {
        if (!Prefs.paired(c)) return
        synchronized(lock) {
            val list = Prefs.pendingSms(c)
            for (i in 0 until list.length()) {
                val o = list.getJSONObject(i)
                try {
                    val r = SiteApi.signed(c, "/relay-app/sms", JSONObject().put("sender", o.optString("sender")).put("body", o.optString("body")), 20_000)
                    val j = r.json
                    if (r.code == 200 && j != null && j.optBoolean("success")) {
                        Prefs.removeSms(c, o.optLong("time"), o.optString("body"))
                        if (j.optBoolean("handled")) {
                            RelayState.lastOtp = "Sent to the site: " + j.optString("reason")
                            RelayState.lastOtpAt = System.currentTimeMillis()
                        }
                    }
                } catch (e: Exception) {
                    return // no connection: try again later
                }
            }
        }
    }
}
