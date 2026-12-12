package com.mavetech.telecelrelay

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen

/**
 * Launcher: shows Android's own splash screen (the site logo) and sends the user to the right place using only
 * what is saved on the phone, so it never waits on the network: first run → welcome; not paired → pairing;
 * otherwise → the app (which checks the site, the app lock and the minimum version itself).
 */
class StartActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        val next = when {
            !Prefs.onboarded(this) -> OnboardingActivity::class.java
            !Prefs.paired(this) -> PairActivity::class.java
            else -> MainActivity::class.java
        }
        if (Prefs.paired(this) && Prefs.wantRunning(this)) {
            try { RelayService.start(this) } catch (e: Exception) { /* started again from the Phone tab */ }
        }
        startActivity(Intent(this, next))
        finish()
    }
}
