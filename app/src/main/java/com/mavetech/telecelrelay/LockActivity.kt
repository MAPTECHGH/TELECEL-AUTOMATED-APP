package com.mavetech.telecelrelay

import android.os.Bundle
import android.view.Gravity
import androidx.activity.OnBackPressedCallback
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat

/** App lock screen: fingerprint / face, or the phone's own PIN, pattern or password. */
class LockActivity : BaseActivity() {
    override val lockable = false
    private lateinit var msg: android.widget.TextView

    companion object {
        const val AUTH = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

        /** Can the phone verify its owner at all (a screen lock must be set)? */
        fun available(c: android.content.Context): Boolean =
            BiometricManager.from(c).canAuthenticate(AUTH) == BiometricManager.BIOMETRIC_SUCCESS
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = column(Space.XL, Space.L).apply { gravity = Gravity.CENTER }
        root.addView(logo(96))
        root.addView(heading(getString(R.string.app_name)).apply { gravity = Gravity.CENTER })
        msg = muted(getString(R.string.lock_message), 15f).apply { gravity = Gravity.CENTER }
        root.addView(msg)
        root.addView(button(getString(R.string.unlock)) { prompt() }.full())
        root.insets(top = true, bottom = true)
        setContentView(root)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = finishAffinity() // locked: leaving closes the app
        })
        prompt()
    }

    private fun prompt() {
        if (!available(this)) {
            // The phone's screen lock was removed: nothing can verify the owner, so the lock can't stay on.
            Prefs.setLockEnabled(this, false)
            Lock.unlocked = true
            finish()
            return
        }
        val p = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                Lock.unlocked = true
                finish()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                msg.text = getString(R.string.lock_failed, errString)
            }
        })
        p.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle(getString(R.string.unlock_title))
                .setSubtitle(getString(R.string.unlock_subtitle))
                .setAllowedAuthenticators(AUTH)
                .build(),
        )
    }
}
