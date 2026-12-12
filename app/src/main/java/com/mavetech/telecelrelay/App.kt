package com.mavetech.telecelrelay

import android.Manifest
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Theme.apply(Prefs.theme(this))
        Notifier.channels(this)
    }
}

object Theme {
    fun apply(mode: String) = AppCompatDelegate.setDefaultNightMode(
        when (mode) {
            "light" -> AppCompatDelegate.MODE_NIGHT_NO
            "dark" -> AppCompatDelegate.MODE_NIGHT_YES
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        },
    )
}

/** App lock: asks for fingerprint / face / the phone's PIN on opening, and again after a minute in the background. */
object Lock {
    @Volatile var unlocked = false
    @Volatile private var pausedAt = 0L

    fun paused() {
        pausedAt = SystemClock.elapsedRealtime()
    }

    fun needed(c: Context): Boolean {
        if (!Prefs.lockEnabled(c)) return false
        if (unlocked && pausedAt > 0 && SystemClock.elapsedRealtime() - pausedAt > 60_000) unlocked = false
        return !unlocked
    }
}

/** Phone notifications, each kind with its own on/off switch on the More screen. */
object Notifier {
    const val RELAY = "relay"
    const val ORDERS = "orders"
    const val OTP = "otp"
    private const val SERVICE = "relay_service"

    fun channels(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(SERVICE, c.getString(R.string.ch_service), NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(RELAY, c.getString(R.string.ch_relay), NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(ORDERS, c.getString(R.string.ch_orders), NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(OTP, c.getString(R.string.ch_otp), NotificationManager.IMPORTANCE_LOW))
    }

    fun serviceChannel() = SERVICE

    fun allowed(c: Context): Boolean =
        Build.VERSION.SDK_INT < 33 || c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Shows a notification of [kind] if the user hasn't switched that kind off. Tapping opens the app (behind the lock). */
    fun show(c: Context, kind: String, id: Int, title: String, text: String, tab: String? = null, status: String? = null) {
        if (!Prefs.notify(c, kind) || !allowed(c)) return
        val open = Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (tab != null) open.putExtra(MainActivity.EXTRA_TAB, tab)
        if (status != null) open.putExtra(MainActivity.EXTRA_STATUS, status)
        val pi = PendingIntent.getActivity(c, id, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(c, kind)
            .setSmallIcon(R.drawable.ic_stat_relay)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(c).notify(id, n)
        } catch (e: SecurityException) {
            // permission withdrawn meanwhile
        }
    }

    fun cancel(c: Context, id: Int) = NotificationManagerCompat.from(c).cancel(id)

    const val ID_OFFLINE = 11
    const val ID_BLOCKED = 12
    const val ID_REVIEW = 13
    const val ID_OTP = 14
    const val ID_REMOVED = 15
}
