package com.mavetech.telecelrelay

import android.content.Intent
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.NestedScrollView
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.materialswitch.MaterialSwitch

/** More: appearance, app lock, notifications, about / developer, privacy, unpair. Every switch here works. */
class MoreTab(host: MainActivity) : Tab(host) {
    private val c = host
    private val lockSwitch: MaterialSwitch
    override val view: View

    init {
        val col = c.column(Space.L, Space.M)

        // Appearance
        col.addView(c.card {
            addView(c.title(c.getString(R.string.appearance)))
            val g = MaterialButtonToggleGroup(c).apply { isSingleSelection = true; isSelectionRequired = true }
            val modes = listOf("system" to R.string.theme_system, "light" to R.string.theme_light, "dark" to R.string.theme_dark)
            val ids = HashMap<Int, String>()
            for ((m, label) in modes) {
                val b = c.button(c.getString(label), "outlined") {}.apply { id = View.generateViewId() }
                ids[b.id] = m
                g.addView(b.weight())
                if (Prefs.theme(c) == m) g.check(b.id)
            }
            g.addOnButtonCheckedListener { _, id, checked ->
                val m = ids[id]
                if (checked && m != null && m != Prefs.theme(c)) {
                    Prefs.setTheme(c, m)
                    Theme.apply(m)
                }
            }
            addView(g.full())
        }.full())

        // Security
        lockSwitch = MaterialSwitch(c).apply {
            text = c.getString(R.string.app_lock)
            isChecked = Prefs.lockEnabled(c)
            minHeight = c.dp(48)
        }
        lockSwitch.setOnCheckedChangeListener { sw, on ->
            if (on && !LockActivity.available(c)) {
                sw.isChecked = false
                Toast.makeText(c, R.string.lock_unavailable, Toast.LENGTH_LONG).show()
                return@setOnCheckedChangeListener
            }
            Prefs.setLockEnabled(c, on)
            if (on) Lock.unlocked = true // already inside: ask next time the app is opened
        }
        col.addView(c.card {
            addView(c.title(c.getString(R.string.security)))
            addView(lockSwitch.full())
            addView(c.muted(c.getString(R.string.app_lock_help)))
        }.full())

        // Notifications
        col.addView(c.card {
            addView(c.title(c.getString(R.string.notifications)))
            for ((kind, label) in listOf(Notifier.ORDERS to R.string.n_orders, Notifier.RELAY to R.string.n_relay, Notifier.OTP to R.string.n_otp)) {
                addView(MaterialSwitch(c).apply {
                    text = c.getString(label)
                    isChecked = Prefs.notify(c, kind)
                    minHeight = c.dp(48)
                    setOnCheckedChangeListener { _, on -> Prefs.setNotify(c, kind, on) }
                }.full())
            }
            addView(c.muted(c.getString(R.string.notifications_help)))
        }.full())

        // About
        col.addView(c.card {
            addView(c.title(c.getString(R.string.about)))
            addView(c.body(c.getString(R.string.version_line, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)))
            addView(c.developerBlock().full())
            addView(c.button(c.getString(R.string.privacy), "text") { privacy() }.full())
        }.full())

        // Account
        col.addView(c.card {
            addView(c.title(c.getString(R.string.this_connection)))
            addView(c.muted(c.getString(R.string.unpair_help)))
            addView(c.button(c.getString(R.string.unpair), "outlined") { unpair() }.apply {
                setTextColor(c.toneColor(Tone.BAD))
            }.full())
        }.full())

        view = NestedScrollView(c).apply { addView(col) }
    }

    override fun shown() {
        lockSwitch.isChecked = Prefs.lockEnabled(c)
    }

    private fun privacy() {
        AlertDialog.Builder(c)
            .setTitle(R.string.privacy)
            .setMessage(R.string.privacy_text)
            .setPositiveButton(R.string.close, null)
            .show()
    }

    private fun unpair() {
        AlertDialog.Builder(c)
            .setTitle(R.string.unpair_confirm_title)
            .setMessage(R.string.unpair_confirm_text)
            .setPositiveButton(R.string.unpair) { _, _ ->
                Prefs.unpair(c)
                RelayService.stop(c)
                c.startActivity(Intent(c, PairActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                c.finish()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}
