package com.mavetech.telecelrelay

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.TextView
import androidx.core.widget.NestedScrollView
import com.google.android.material.button.MaterialButton

/**
 * Phone: everything the relay needs on this phone (it was the whole app in 1.x): start/stop, Telecel page,
 * test, and the three phone settings, each with the reason it is needed.
 */
class PhoneTab(host: MainActivity) : Tab(host) {
    private val c = host
    private val ui = Handler(Looper.getMainLooper())
    private val status: TextView = c.body("")
    private val runBtn: MaterialButton
    private val smsBtn: MaterialButton
    private val notifyBtn: MaterialButton
    private val batteryBtn: MaterialButton
    private val pending: TextView = c.muted("")

    override val view: View

    private val tick = object : Runnable {
        override fun run() {
            draw()
            ui.postDelayed(this, 1_000)
        }
    }

    init {
        val col = c.column(Space.L, Space.M)
        runBtn = c.button(c.getString(R.string.stop_relay)) { toggleRun() }
        col.addView(c.card {
            addView(c.title(c.getString(R.string.relay_title)))
            addView(status)
            addView(runBtn.full())
            val r = c.row()
            r.addView(c.button(c.getString(R.string.test_telecel), "outlined") {
                RelayState.testResult = c.getString(R.string.testing)
                RelayService.start(c, RelayService.ACTION_TEST)
            }.weight())
            r.addView(c.button(c.getString(R.string.reload_page), "outlined") { RelayService.start(c, RelayService.ACTION_RELOAD) }.weight())
            addView(r.full())
            addView(pending)
        }.full())

        smsBtn = c.button("", "filled") { c.requestPermissions(arrayOf(Manifest.permission.RECEIVE_SMS), 21) }
        notifyBtn = c.button("", "filled") { if (Build.VERSION.SDK_INT >= 33) c.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 22) }
        batteryBtn = c.button("", "filled") { askBattery() }
        col.addView(c.card {
            addView(c.title(c.getString(R.string.phone_settings)))
            addView(c.muted(c.getString(R.string.phone_settings_why)))
            addView(smsBtn.full())
            addView(c.muted(c.getString(R.string.sms_why)))
            addView(notifyBtn.full())
            addView(c.muted(c.getString(R.string.notify_why)))
            addView(batteryBtn.full())
            addView(c.muted(c.getString(R.string.battery_why)))
        }.full())
        view = NestedScrollView(c).apply { addView(col) }
    }

    override fun shown() {
        ui.post(tick)
    }

    override fun hidden() {
        ui.removeCallbacks(tick)
    }

    @SuppressLint("BatteryLife")
    private fun askBattery() {
        try {
            c.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${c.packageName}")))
        } catch (e: Exception) {
            c.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun toggleRun() {
        if (RelayState.running) {
            Prefs.setWantRunning(c, false)
            RelayService.stop(c)
        } else {
            Prefs.setWantRunning(c, true)
            RelayService.start(c)
        }
        draw()
    }

    private fun draw() {
        val portal = when (RelayState.portalState) {
            "ready" -> c.getString(R.string.portal_ready_line)
            "blocked" -> c.getString(R.string.portal_blocked_line, RelayState.portalNote)
            else -> c.getString(R.string.portal_loading_line, RelayState.portalNote)
        }
        status.text = buildString {
            append(c.getString(R.string.site_line, Prefs.siteName(c).ifEmpty { Prefs.site(c) })).append('\n')
            append(c.getString(R.string.relay_line, if (RelayState.running) RelayState.connection else c.getString(R.string.relay_stopped))).append('\n')
            append(c.getString(R.string.last_contact, Format.ago(RelayState.lastContact))).append('\n')
            append(portal).append('\n')
            append(c.getString(R.string.requests_since_start, RelayState.requests)).append('\n')
            append(c.getString(R.string.last_otp_line, RelayState.lastOtp.ifEmpty { "–" }, if (RelayState.lastOtpAt > 0) Format.ago(RelayState.lastOtpAt) else "–"))
            if (RelayState.testResult.isNotEmpty()) append("\n\n").append(c.getString(R.string.test_result, RelayState.testResult))
        }
        status.setTextColor(c.toneColor(if (RelayState.running && RelayState.connected) Tone.MUTED else Tone.BAD).let {
            if (RelayState.running && RelayState.connected) c.attrColor(com.google.android.material.R.attr.colorOnSurface) else it
        })
        runBtn.text = c.getString(if (RelayState.running) R.string.stop_relay else R.string.start_relay)
        val waiting = Prefs.pendingSms(c).length()
        pending.text = if (waiting > 0) c.resources.getQuantityString(R.plurals.sms_waiting, waiting, waiting) else ""
        pending.visibility = if (waiting > 0) View.VISIBLE else View.GONE

        val smsOk = c.checkSelfPermission(Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED
        smsBtn.text = c.getString(if (smsOk) R.string.sms_allowed else R.string.allow_sms)
        smsBtn.isEnabled = !smsOk
        val nOk = Notifier.allowed(c)
        notifyBtn.text = c.getString(if (nOk) R.string.notify_allowed else R.string.allow_notify)
        notifyBtn.isEnabled = !nOk
        val bOk = (c.getSystemService(android.content.Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(c.packageName)
        batteryBtn.text = c.getString(if (bOk) R.string.battery_ok else R.string.battery_off)
        batteryBtn.isEnabled = !bOk
    }
}
