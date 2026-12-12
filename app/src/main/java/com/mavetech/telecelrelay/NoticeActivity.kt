package com.mavetech.telecelrelay

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import androidx.activity.OnBackPressedCallback

/**
 * Full-screen notices that stop normal use:
 *  - REMOVED: the site no longer accepts this phone (removed on the site) → pair again.
 *  - UPDATE: this build is older than the site allows → download the new one. The relay keeps working meanwhile,
 *    so orders don't stop; only the app's screens wait for the update.
 */
class NoticeActivity : BaseActivity() {
    override val lockable = false

    companion object {
        const val REMOVED = "removed"
        const val UPDATE = "update"

        fun open(a: Activity, kind: String, url: String? = null) {
            a.startActivity(Intent(a, NoticeActivity::class.java).putExtra("kind", kind).putExtra("url", url)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            a.finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val kind = intent.getStringExtra("kind") ?: REMOVED
        val root = column(Space.XL, Space.L).apply { gravity = Gravity.CENTER }
        root.addView(logo(96))
        if (kind == UPDATE) {
            root.addView(heading(getString(R.string.update_title), 22f).apply { gravity = Gravity.CENTER })
            root.addView(body(getString(R.string.update_text, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)).apply { gravity = Gravity.CENTER })
            val url = intent.getStringExtra("url") ?: (Prefs.site(this) + "/admin/relay")
            root.addView(button(getString(R.string.download_update)) { openLink(url) }.full())
            root.addView(button(getString(R.string.check_again), "outlined") {
                startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                finish()
            }.full())
        } else {
            root.addView(heading(getString(R.string.removed_title), 22f).apply { gravity = Gravity.CENTER })
            root.addView(body(getString(R.string.err_revoked)).apply { gravity = Gravity.CENTER })
            root.addView(button(getString(R.string.pair_again)) {
                Prefs.unpair(this)
                RelayService.stop(this)
                startActivity(Intent(this, PairActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                finish()
            }.full())
        }
        root.addView(muted(getString(R.string.need_help)).apply { gravity = Gravity.CENTER })
        root.addView(button(getString(R.string.whatsapp_us), "text") { openLink(WHATSAPP) }.full())
        root.insets(top = true, bottom = true)
        setContentView(root)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = finishAffinity()
        })
    }
}
