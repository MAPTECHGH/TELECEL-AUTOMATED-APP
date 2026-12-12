package com.mavetech.telecelrelay

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.material.button.MaterialButton

/** First run: three short pages that explain what the app does and why it asks for each permission. */
class OnboardingActivity : BaseActivity() {
    override val lockable = false
    private var page = 0
    private lateinit var content: LinearLayout
    private lateinit var dots: LinearLayout
    private lateinit var next: MaterialButton
    private lateinit var skip: MaterialButton

    private val askSms = registerForActivityResult(ActivityResultContracts.RequestPermission()) { show() }
    private val askNotify = registerForActivityResult(ActivityResultContracts.RequestPermission()) { show() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = savedInstanceState?.getInt("page") ?: 0
        val root = column(Space.XL, Space.L)
        content = column(0, Space.L).apply { gravity = Gravity.CENTER_HORIZONTAL }
        root.addView(ScrollView(this).apply { addView(content); isFillViewport = true }, LinearLayout.LayoutParams(-1, 0, 1f))
        dots = row(Space.S).apply { gravity = Gravity.CENTER }
        root.addView(dots.full())
        val nav = row()
        skip = button(getString(R.string.skip), "text") { finishOnboarding() }
        next = button(getString(R.string.next)) { if (page < 2) { page++; show() } else finishOnboarding() }
        nav.addView(skip.weight())
        nav.addView(next.weight())
        root.addView(nav.full())
        root.insets(top = true, bottom = true)
        setContentView(root)
        show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("page", page)
    }

    override fun onResume() {
        super.onResume()
        if (::content.isInitialized) show() // permission states may have changed in Settings
    }

    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("BatteryLife")
    private fun show() {
        content.removeAllViews()
        content.addView(logo(if (page == 0) 140 else 88))
        when (page) {
            0 -> {
                content.addView(heading(getString(R.string.ob1_title), 24f).apply { gravity = Gravity.CENTER })
                content.addView(body(getString(R.string.ob1_text)).apply { gravity = Gravity.CENTER })
                content.addView(muted(getString(R.string.ob1_note)).apply { gravity = Gravity.CENTER })
            }
            1 -> {
                content.addView(heading(getString(R.string.ob2_title), 24f).apply { gravity = Gravity.CENTER })
                content.addView(body(getString(R.string.ob2_text)).apply { gravity = Gravity.CENTER })
                val ok = granted(Manifest.permission.RECEIVE_SMS)
                content.addView(button(if (ok) getString(R.string.sms_allowed) else getString(R.string.allow_sms), if (ok) "outlined" else "filled") {
                    askSms.launch(Manifest.permission.RECEIVE_SMS)
                }.apply { isEnabled = !ok }.full())
                content.addView(muted(getString(R.string.ob2_note)).apply { gravity = Gravity.CENTER })
            }
            else -> {
                content.addView(heading(getString(R.string.ob3_title), 24f).apply { gravity = Gravity.CENTER })
                content.addView(body(getString(R.string.ob3_text)).apply { gravity = Gravity.CENTER })
                val nOk = Notifier.allowed(this)
                content.addView(button(if (nOk) getString(R.string.notify_allowed) else getString(R.string.allow_notify), if (nOk) "outlined" else "filled") {
                    if (Build.VERSION.SDK_INT >= 33) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
                }.apply { isEnabled = !nOk }.full())
                val bOk = (getSystemService(POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(packageName)
                content.addView(button(if (bOk) getString(R.string.battery_ok) else getString(R.string.battery_off), if (bOk) "outlined" else "filled") {
                    try {
                        startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
                    } catch (e: Exception) {
                        startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    }
                }.apply { isEnabled = !bOk }.full())
                content.addView(muted(getString(R.string.ob3_note)).apply { gravity = Gravity.CENTER })
            }
        }
        dots.removeAllViews()
        for (i in 0..2) {
            dots.addView(View(this).apply {
                background = GradientDrawable().apply {
                    cornerRadius = dp(8).toFloat()
                    setColor(if (i == page) getColor(R.color.brand) else attrColor(com.google.android.material.R.attr.colorOutlineVariant))
                }
                layoutParams = LinearLayout.LayoutParams(dp(if (i == page) 22 else 8), dp(8))
            })
        }
        dots.contentDescription = getString(R.string.page_of, page + 1, 3)
        next.text = getString(if (page < 2) R.string.next else R.string.get_started)
        skip.visibility = if (page < 2) View.VISIBLE else View.INVISIBLE
    }

    private fun finishOnboarding() {
        Prefs.setOnboarded(this)
        startActivity(Intent(this, if (Prefs.paired(this)) MainActivity::class.java else PairActivity::class.java))
        finish()
    }
}
