package com.mavetech.telecelrelay

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony

/** Telecel's OTP SMS: saved, then sent to the site straight away (and again later if there's no connection). */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        // A long SMS arrives in several parts: join them per sender.
        val bySender = LinkedHashMap<String, StringBuilder>()
        for (p in parts) {
            if (p == null) continue
            bySender.getOrPut(p.displayOriginatingAddress ?: "") { StringBuilder() }.append(p.displayMessageBody ?: "")
        }
        var any = false
        val now = System.currentTimeMillis()
        for ((sender, body) in bySender) {
            val text = body.toString()
            // Only Telecel's sign-in SMS leave the phone; every other message is ignored.
            if (!SmsForwarder.looksLikeTelecel(sender, text)) continue
            Prefs.addSms(c, sender, text, now)
            RelayState.lastOtp = "OTP SMS received from $sender"
            RelayState.lastOtpAt = now
            any = true
        }
        if (!any) return
        Notifier.show(c, Notifier.OTP, Notifier.ID_OTP, c.getString(R.string.alert_otp_title), c.getString(R.string.alert_otp_text), tab = "phone")
        val pr = goAsync()
        Thread {
            try {
                SmsForwarder.flush(c.applicationContext)
            } finally {
                pr.finish()
            }
        }.start()
    }
}

/** Starts the relay again after the phone restarts or the app is updated. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (Prefs.paired(c) && Prefs.wantRunning(c)) {
            try {
                RelayService.start(c)
            } catch (e: Exception) {
                // Android may refuse a background start; opening the app starts it.
            }
        }
    }
}
