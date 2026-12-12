package com.mavetech.telecelrelay

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** One request from the site. */
class RelayJob(val id: Long, val method: String, val path: String, val headers: JSONObject, val body: String?)

/** How it went. notSent = it certainly never reached Telecel. */
class RelayResult(
    val status: Int = 0,
    val contentType: String = "",
    val body: String = "",
    val error: String = "",
    val blocked: Boolean = false,
    val notSent: Boolean = false,
    val ms: Long = 0,
)

/**
 * A hidden browser window on the Telecel portal. Telecel's firewall checks it like any visitor's browser
 * and gives it cookies; every request then runs from inside that page with fetch(), exactly as the portal's own
 * web app does. All methods may be called from any thread; the WebView itself is only touched on the main thread.
 */
class Portal(private val ctx: Context, private val main: Handler) {
    companion object {
        const val HOST = "play.telecel.com.gh"
        const val DEFAULT_PORTAL = "https://play.telecel.com.gh/enterprise-request/"
        const val DEFAULT_API = "/enterprise-request/api"
        private const val TIMEOUT_MS = 45_000L
        private const val READY_WAIT_MS = 30_000L
        private val FIREWALL = Regex("incapsula|imperva|_Incapsula_Resource|Request unsuccessful", RegexOption.IGNORE_CASE)
        private val SAFE_PATH = Regex("^[A-Za-z0-9/_\\-.%?=&]+$")
    }

    private var web: WebView? = null
    @Volatile var portalUrl: String = DEFAULT_PORTAL
    @Volatile var apiBase: String = DEFAULT_API
    @Volatile private var state = "loading"
    private var loadedAt = 0L
    private val readyWaiters = mutableListOf<() -> Unit>() // main thread only
    private val pending = ConcurrentHashMap<String, (RelayResult) -> Unit>()
    private val seq = AtomicInteger(0)
    private val reloadLater = Runnable { load() }
    private val refresh = object : Runnable {
        override fun run() {
            // Every 30 minutes, reload the page when nothing is running, so the firewall cookies stay fresh.
            if (pending.isEmpty()) load()
            main.postDelayed(this, 30 * 60_000L)
        }
    }

    fun start() = main.post {
        create()
        load()
        main.postDelayed(refresh, 30 * 60_000L)
    }

    fun stop() = main.post {
        main.removeCallbacks(refresh)
        main.removeCallbacks(reloadLater)
        web?.destroy()
        web = null
    }

    fun reload() = main.post { load() }

    fun setPortal(url: String?, api: String?) {
        if (url != null && url.startsWith("https://$HOST/")) portalUrl = url
        if (api != null && api.startsWith("/enterprise-request/") && !api.contains("..")) apiBase = api.trimEnd('/')
    }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private fun create() {
        val w = WebView(ctx)
        val s = w.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.cacheMode = WebSettings.LOAD_DEFAULT
        s.mediaPlaybackRequiresUserGesture = true
        // Look like Chrome on this phone (drop the "wv" WebView marker).
        s.userAgentString = s.userAgentString.replace("; wv", "").replace(Regex("Version/\\d+\\.\\d+ "), "")
        if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
            WebSettingsCompat.setRequestedWithHeaderOriginAllowList(s, emptySet())
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)
        w.addJavascriptInterface(Bridge(), "RelayBridge")
        w.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                main.postDelayed({ check() }, 2_500)
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                // Stay on the Telecel portal.
                return request.url.host != HOST
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) {
                    setState("loading", "Couldn't open Telecel's page: ${error.description}")
                    main.removeCallbacks(reloadLater)
                    main.postDelayed(reloadLater, 15_000)
                }
            }
        }
        // Give the hidden window a real size, as if on screen.
        w.layout(0, 0, 1080, 1920)
        w.onResume()
        w.resumeTimers()
        web = w
    }

    private fun setState(s: String, note: String) {
        state = s
        RelayState.portalState = s
        RelayState.portalNote = note
    }

    private fun load() {
        val w = web ?: return
        setState("loading", "Opening Telecel's page…")
        loadedAt = System.currentTimeMillis()
        w.loadUrl(portalUrl)
    }

    /** After the page loads: is it the portal, or the firewall's "Access denied" page? */
    private fun check() {
        val w = web ?: return
        w.evaluateJavascript("(function(){try{return document.title+' | '+(document.body?document.body.innerText.slice(0,500):'')}catch(e){return ''}})()") { v ->
            val text = decodeJs(v)
            val blocked = FIREWALL.containsMatchIn(text) || (text.contains("Access denied", true) && text.contains("Incident", true))
            if (blocked) {
                val incident = Regex("Incident ID:?\\s*([0-9-]+)", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)
                setState("blocked", "Telecel's firewall blocked the page" + (if (incident != null) " (incident $incident)" else "") + ". Trying again in 2 minutes.")
                main.removeCallbacks(reloadLater)
                main.postDelayed(reloadLater, 120_000)
            } else {
                setState("ready", "")
                val list = readyWaiters.toList()
                readyWaiters.clear()
                for (f in list) f()
            }
        }
    }

    private fun decodeJs(v: String?): String = try {
        if (v == null || v == "null") "" else JSONArray("[$v]").getString(0)
    } catch (e: Exception) {
        ""
    }

    /** Runs [block] on the main thread once the page is ready, or [failed] if it isn't within 30 s. */
    private fun whenReady(block: () -> Unit, failed: () -> Unit) {
        main.post {
            if (web == null) {
                failed()
                return@post
            }
            if (state == "ready") {
                block()
                return@post
            }
            var done = false
            val go: () -> Unit = {
                if (!done) {
                    done = true
                    block()
                }
            }
            readyWaiters.add(go)
            if (System.currentTimeMillis() - loadedAt > 20_000) load()
            main.postDelayed({
                if (!done) {
                    done = true
                    readyWaiters.remove(go)
                    failed()
                }
            }, READY_WAIT_MS)
        }
    }

    /** Sends one request through the page. [cb] is called exactly once, from any thread. */
    fun run(job: RelayJob, cb: (RelayResult) -> Unit) {
        val started = System.currentTimeMillis()
        val path = job.path.trimStart('/')
        if (!SAFE_PATH.matches(path) || path.contains("..") || path.contains("//")) {
            cb(RelayResult(error = "Refused: not a Telecel portal address.", notSent = true))
            return
        }
        val url = "https://$HOST$apiBase/$path"
        whenReady({ exec(job, url, started, false, cb) }, {
            cb(RelayResult(error = "Telecel's page isn't ready on the phone (${RelayState.portalNote.ifEmpty { state }})", notSent = true, ms = System.currentTimeMillis() - started))
        })
    }

    private fun exec(job: RelayJob, url: String, started: Long, retried: Boolean, cb: (RelayResult) -> Unit) {
        val w = web
        if (w == null) {
            cb(RelayResult(error = "The phone's browser was closed.", notSent = true))
            return
        }
        val key = "${job.id}-${seq.incrementAndGet()}"
        pending[key] = { r ->
            val firewall = r.error.isEmpty() && (r.status == 403 || r.contentType.contains("html", true)) && FIREWALL.containsMatchIn(r.body)
            // Only reads and sign-in steps are tried again by the phone. Sending data is never repeated here:
            // the site decides (it checks Telecel's list first), so an order can't go out twice.
            val safeToRepeat = job.method == "GET" || job.path == "check-login" || job.path == "login"
            if (firewall && !retried && safeToRepeat) {
                // The firewall wants a fresh check: reload the page once and try again.
                main.post { load() }
                whenReady({ exec(job, url, started, true, cb) }, {
                    cb(RelayResult(status = r.status, contentType = r.contentType, body = r.body.take(2000), blocked = true, ms = System.currentTimeMillis() - started))
                })
            } else {
                if (firewall) main.post { load() } // refresh the firewall check for the next request
                cb(RelayResult(r.status, r.contentType, r.body, r.error, firewall, false, System.currentTimeMillis() - started))
            }
        }
        val headers = JSONObject()
        for (h in listOf("Accept", "Content-Type", "Authorization")) {
            if (job.headers.has(h)) headers.put(h, job.headers.optString(h))
        }
        val payload = JSONObject()
            .put("id", key)
            .put("m", if (job.method == "POST") "POST" else "GET")
            .put("u", url)
            .put("h", headers)
            .put("b", job.body ?: JSONObject.NULL)
            .toString()
            .replace(" ", "\\u2028")
            .replace(" ", "\\u2029")
        val js = "(function(j){var o={method:j.m,headers:j.h,credentials:'include',cache:'no-store'};if(j.b!==null)o.body=j.b;" +
            "fetch(j.u,o).then(function(r){return r.text().then(function(t){RelayBridge.done(j.id,r.status,r.headers.get('content-type')||'',t,'');});})" +
            ".catch(function(e){RelayBridge.done(j.id,0,'','',String((e&&e.message)||e||'error'));});})(" + payload + ");"
        w.evaluateJavascript(js, null)
        main.postDelayed({
            pending.remove(key)?.invoke(RelayResult(error = "No answer from Telecel within 45 seconds"))
        }, TIMEOUT_MS)
    }

    inner class Bridge {
        @JavascriptInterface
        fun done(id: String, status: Int, contentType: String, body: String, error: String) {
            val cb = pending.remove(id) ?: return
            cb(RelayResult(status = status, contentType = contentType, body = body, error = error))
        }
    }
}
