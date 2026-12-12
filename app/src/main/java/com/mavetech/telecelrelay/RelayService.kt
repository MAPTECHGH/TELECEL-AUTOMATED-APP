package com.mavetech.telecelrelay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * Runs all the time (with a notification so Android doesn't close it):
 *  - keeps a connection open to the website and picks up Telecel requests within a second,
 *  - runs each one in the hidden Telecel page and sends the reply back,
 *  - sends any saved Telecel SMS (OTP) the site hasn't confirmed yet.
 */
class RelayService : Service() {
    companion object {
        const val ACTION_RELOAD = "reload"
        const val ACTION_TEST = "test"
        private const val NOTE_ID = 1
        private const val WAKE_MS = 15 * 60_000L

        fun start(c: Context, action: String? = null) {
            val i = Intent(c, RelayService::class.java)
            if (action != null) i.action = action
            c.startForegroundService(i)
        }

        fun stop(c: Context) {
            c.stopService(Intent(c, RelayService::class.java))
        }
    }

    private lateinit var main: Handler
    private lateinit var portal: Portal
    private val pool = Executors.newFixedThreadPool(4)
    @Volatile private var running = false
    private var worker: Thread? = null
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private var lastNote = ""
    @Volatile private var wakeAt = System.currentTimeMillis()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        main = Handler(Looper.getMainLooper())
        Notifier.channels(this)
        val n = note(getString(R.string.starting))
        if (Build.VERSION.SDK_INT >= 34) startForeground(NOTE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(NOTE_ID, n)

        // Held while the relay runs (it must answer the site at any hour), renewed every few minutes with a timeout
        // so Android releases it by itself if the app ever stops renewing it.
        wake = (getSystemService(Context.POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "TelecelRelay:run").apply {
            setReferenceCounted(false)
            acquire(WAKE_MS)
        }
        @Suppress("DEPRECATION")
        val mode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
        wifi = (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).createWifiLock(mode, "TelecelRelay:wifi").apply {
            setReferenceCounted(false)
            acquire()
        }

        portal = Portal(this, main)
        portal.start()
        running = true
        RelayState.running = true
        worker = Thread({ loop() }, "relay-poll").also { it.start() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_RELOAD -> portal.reload()
            ACTION_TEST -> test()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        RelayState.running = false
        RelayState.connected = false
        RelayState.connection = "Stopped"
        worker?.interrupt()
        portal.stop()
        pool.shutdownNow()
        try { wake?.release() } catch (e: Exception) { }
        try { wifi?.release() } catch (e: Exception) { }
        super.onDestroy()
    }

    private fun note(text: String): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, Notifier.serviceChannel())
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_stat_relay)
            .setOngoing(true)
            .setContentIntent(open)
            .build()
    }

    private fun show(text: String) {
        if (text == lastNote) return
        lastNote = text
        getSystemService(NotificationManager::class.java).notify(NOTE_ID, note(text))
    }

    private var offlineSince = 0L
    private var offlineAlerted = false
    private var blockedAlerted = false

    /** Alerts the owner (if switched on): connection lost for 2+ minutes, Telecel page blocked on the phone. */
    private fun watch(connected: Boolean) {
        val now = System.currentTimeMillis()
        if (connected) {
            if (offlineAlerted) Notifier.cancel(this, Notifier.ID_OFFLINE)
            offlineSince = 0L
            offlineAlerted = false
        } else {
            if (offlineSince == 0L) offlineSince = now
            if (!offlineAlerted && now - offlineSince > 120_000) {
                offlineAlerted = true
                Notifier.show(this, Notifier.RELAY, Notifier.ID_OFFLINE, getString(R.string.alert_offline_title), getString(R.string.alert_offline_text), tab = "phone")
            }
        }
        if (RelayState.portalState == "blocked") {
            if (!blockedAlerted) {
                blockedAlerted = true
                Notifier.show(this, Notifier.RELAY, Notifier.ID_BLOCKED, getString(R.string.alert_blocked_title), RelayState.portalNote, tab = "phone")
            }
        } else if (blockedAlerted && RelayState.portalState == "ready") {
            blockedAlerted = false
            Notifier.cancel(this, Notifier.ID_BLOCKED)
        }
    }

    /** "N orders need review": notifies when the number goes up (the site sends it with each poll). */
    private fun reviews(n: Int) {
        val last = Prefs.lastReview(this)
        if (n > last) {
            Notifier.show(this, Notifier.ORDERS, Notifier.ID_REVIEW, resources.getQuantityString(R.plurals.alert_review_title, n, n),
                getString(R.string.alert_review_text), tab = "orders", status = "review")
        } else if (n == 0 && last > 0) {
            Notifier.cancel(this, Notifier.ID_REVIEW)
        }
        if (n != last) Prefs.setLastReview(this, n)
    }

    private fun status(text: String, connected: Boolean) {
        RelayState.connection = text
        RelayState.connected = connected
        watch(connected)
        val portalText = when (RelayState.portalState) {
            "ready" -> "Telecel ready"
            "blocked" -> "Telecel page blocked"
            else -> "Opening Telecel"
        }
        show("$text · $portalText")
    }

    private fun info(): JSONObject {
        val o = JSONObject()
        try {
            val b = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (b != null) {
                val level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                if (level >= 0 && scale > 0) o.put("battery", level * 100 / scale)
                val plugged = b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
                o.put("charging", plugged != 0)
            }
        } catch (e: Exception) { }
        try {
            val cm = getSystemService(ConnectivityManager::class.java)
            val caps = cm.getNetworkCapabilities(cm.activeNetwork)
            o.put("network", when {
                caps == null -> "none"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile data"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                else -> "other"
            })
        } catch (e: Exception) { }
        try {
            o.put("version", packageManager.getPackageInfo(packageName, 0).versionName ?: "")
        } catch (e: Exception) { }
        o.put("model", "${Build.MANUFACTURER} ${Build.MODEL}")
        o.put("portal", JSONObject().put("state", RelayState.portalState).put("note", RelayState.portalNote))
        return o
    }

    private fun loop() {
        var backoff = 2_000L
        while (running) {
            try {
                if (System.currentTimeMillis() - wakeAt > 5 * 60_000L) {
                    wakeAt = System.currentTimeMillis()
                    wake?.acquire(WAKE_MS)
                }
                if (!Prefs.paired(this)) {
                    status(getString(R.string.status_not_paired), false)
                    Thread.sleep(5_000)
                    continue
                }
                SmsForwarder.flush(this)
                val r = SiteApi.signed(this, "/relay-app/poll", JSONObject().put("info", info()), 45_000)
                val j = r.json
                when {
                    r.code == 401 -> {
                        // Removed on the site (or the phone's clock is far off): the app's screens ask to pair again.
                        if (!RelayState.revoked) {
                            RelayState.revoked = true
                            Notifier.show(this, Notifier.RELAY, Notifier.ID_REMOVED, getString(R.string.removed_title), getString(R.string.err_revoked))
                        }
                        status(getString(R.string.status_refused), false)
                        Thread.sleep(30_000)
                    }
                    r.code != 200 || j == null || !j.optBoolean("success") -> {
                        status(getString(R.string.status_site_error, r.code), false)
                        Thread.sleep(backoff)
                        backoff = minOf(backoff * 2, 30_000L)
                    }
                    else -> {
                        backoff = 2_000L
                        RelayState.lastContact = System.currentTimeMillis()
                        RelayState.revoked = false
                        status(getString(R.string.status_connected), true)
                        if (!j.isNull("review")) reviews(j.optInt("review"))
                        portal.setPortal(j.optString("portalUrl", ""), j.optString("apiBase", ""))
                        val jobs = j.optJSONArray("jobs")
                        if (jobs != null) {
                            for (i in 0 until jobs.length()) {
                                val o = jobs.getJSONObject(i)
                                val headers = o.optJSONObject("headers") ?: JSONObject()
                                val body = if (o.isNull("body")) null else o.optString("body")
                                handle(RelayJob(o.getLong("id"), o.optString("method", "GET"), o.optString("path", ""), headers, body))
                            }
                        }
                    }
                }
            } catch (e: InterruptedException) {
                return
            } catch (e: Exception) {
                status(getString(if (Net.online(this)) R.string.status_no_site else R.string.status_no_internet), false)
                try {
                    Thread.sleep(backoff)
                } catch (ie: InterruptedException) {
                    return
                }
                backoff = minOf(backoff * 2, 30_000L)
            }
        }
    }

    private fun handle(job: RelayJob) {
        RelayState.lastRequest = "${job.method} ${job.path.substringBefore('?')}"
        RelayState.lastRequestAt = System.currentTimeMillis()
        RelayState.requests++
        portal.run(job) { res -> pool.execute { report(job.id, res) } }
    }

    /** Sends Telecel's reply to the site (a few tries: the site is waiting for it). */
    private fun report(id: Long, res: RelayResult) {
        val body = JSONObject()
            .put("id", id)
            .put("status", res.status)
            .put("contentType", res.contentType)
            .put("body", res.body)
            .put("error", res.error)
            .put("blocked", res.blocked)
            .put("notSent", res.notSent)
            .put("ms", res.ms)
        RelayState.lastRequest += when {
            res.notSent -> " → not sent"
            res.error.isNotEmpty() -> " → lost (${res.error.take(60)})"
            res.blocked -> " → blocked by firewall"
            else -> " → ${res.status}"
        }
        for (attempt in 0 until 4) {
            try {
                val r = SiteApi.signed(this, "/relay-app/result", body, 30_000)
                if (r.code == 200) return
            } catch (e: Exception) { }
            try {
                Thread.sleep(2_000L * (attempt + 1))
            } catch (e: InterruptedException) {
                return
            }
        }
    }

    /** "Test Telecel" on the phone's screen: asks Telecel's API without signing in (expects "not signed in"). */
    private fun test() {
        RelayState.testResult = "Testing…"
        val job = RelayJob(0, "GET", "customer", JSONObject().put("Accept", "application/json"), null)
        portal.run(job) { r ->
            RelayState.testResult = when {
                r.notSent -> "Not sent: ${r.error}"
                r.error.isNotEmpty() -> "Failed: ${r.error}"
                r.blocked -> "Blocked by Telecel's firewall."
                r.body.trimStart().startsWith("{") -> "Working: Telecel's API answered ${r.status} in ${r.ms / 1000.0}s."
                else -> "Telecel answered ${r.status} with a page instead of data."
            }
        }
    }
}
