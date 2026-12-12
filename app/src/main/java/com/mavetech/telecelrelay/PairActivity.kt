package com.mavetech.telecelrelay

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Connect this phone to the site.
 *  - QR code login: the site shows a one-time QR (Admin → Relay phone → QR code login); scanning it pairs the phone
 *    and signs it in as that admin. Google's scanner runs in Play services, so the app needs no camera permission.
 *  - Pairing code: the 8-digit code from the same page, typed with the site address (no camera needed).
 * A telecelrelay://pair link opened from another scanner also lands here, after the user confirms the site.
 */
class PairActivity : BaseActivity() {
    override val lockable = false
    private lateinit var site: TextInputEditText
    private lateinit var code: TextInputEditText
    private lateinit var name: TextInputEditText
    private lateinit var siteBox: TextInputLayout
    private lateinit var codeBox: TextInputLayout
    private lateinit var msg: TextView
    private lateinit var pairBtn: MaterialButton
    private lateinit var qrBtn: MaterialButton
    @Volatile private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = column(Space.XL, Space.M).apply { gravity = Gravity.CENTER_HORIZONTAL }
        col.addView(logo(96))
        col.addView(heading(getString(R.string.pair_title), 24f).apply { gravity = Gravity.CENTER })
        col.addView(muted(getString(R.string.pair_sub), 15f).apply { gravity = Gravity.CENTER })
        if (RelayState.revoked) col.addView(card { addView(body(getString(R.string.err_revoked))) }.full())

        qrBtn = button(getString(R.string.qr_login)) { scan() }.apply {
            setIconResource(R.drawable.ic_qr)
            iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
            minHeight = dp(56)
        }
        col.addView(qrBtn.full())
        col.addView(muted(getString(R.string.qr_hint)).apply { gravity = Gravity.CENTER })

        col.addView(title(getString(R.string.or_code)).apply { setPadding(0, dp(Space.L), 0, 0) })
        siteBox = field(getString(R.string.site_label), getString(R.string.site_help), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        site = siteBox.editText as TextInputEditText
        site.setText(Prefs.site(this).ifEmpty { "https://" })
        codeBox = field(getString(R.string.code_label), getString(R.string.code_help), InputType.TYPE_CLASS_NUMBER)
        code = codeBox.editText as TextInputEditText
        val nameBox = field(getString(R.string.name_label), getString(R.string.name_help), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        name = nameBox.editText as TextInputEditText
        name.imeOptions = EditorInfo.IME_ACTION_DONE
        col.addView(siteBox.full())
        col.addView(codeBox.full())
        col.addView(nameBox.full())
        msg = body("").apply { visibility = View.GONE; setTextColor(toneColor(Tone.BAD)) }
        col.addView(msg.full())
        pairBtn = button(getString(R.string.pair)) { pairWithCode() }
        col.addView(pairBtn.full())
        col.addView(button(getString(R.string.about), "text") { showDeveloper() }.full())

        val scroll = ScrollView(this).apply { addView(col); isFillViewport = true }
        scroll.insets(top = true, bottom = true, ime = true)
        setContentView(scroll)
        handleLink(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleLink(intent)
    }

    private fun field(label: String, help: String, type: Int): TextInputLayout {
        val box = TextInputLayout(this, null, com.google.android.material.R.attr.textInputOutlinedStyle)
        box.hint = label
        box.helperText = help
        val e = TextInputEditText(box.context)
        e.inputType = type
        e.setSingleLine(true)
        box.addView(e)
        return box
    }

    /** A pairing link from another QR app: confirm the site first, so a stray link can't pair the phone elsewhere. */
    private fun handleLink(i: Intent?) {
        val raw = i?.data?.toString() ?: return
        val link = Format.parsePairLink(raw) ?: return
        AlertDialog.Builder(this)
            .setTitle(R.string.confirm_pair_title)
            .setMessage(getString(R.string.confirm_pair_text, link.first))
            .setPositiveButton(R.string.pair) { _, _ -> pair(link.first, link.second) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun scan() {
        if (busy) return
        val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
        GmsBarcodeScanning.getClient(this, options).startScan()
            .addOnSuccessListener { b ->
                val link = Format.parsePairLink(b.rawValue ?: "")
                if (link == null) showError(getString(R.string.qr_wrong)) else pair(link.first, link.second)
            }
            .addOnCanceledListener { /* closed the scanner */ }
            .addOnFailureListener { showError(getString(R.string.qr_unavailable)) }
    }

    private fun pairWithCode() {
        siteBox.error = null
        codeBox.error = null
        val s = SiteApi.normaliseSite(site.text?.toString() ?: "")
        val c = (code.text?.toString() ?: "").filter { it.isDigit() }
        var bad = false
        if (!SiteApi.allowedSite(s) || s.length < 12) { siteBox.error = getString(R.string.site_error); bad = true }
        if (c.length != 8) { codeBox.error = getString(R.string.code_error); bad = true }
        if (!bad) pair(s, c)
    }

    private fun pair(s: String, c: String) {
        if (busy) return
        if (!SiteApi.allowedSite(s)) { showError(getString(R.string.site_error)); return }
        if (!Net.online(this)) { showError(getString(R.string.err_offline)); return }
        busy = true
        setBusy(true)
        val deviceName = name.text?.toString()?.trim().orEmpty().ifEmpty { "${Build.MANUFACTURER} ${Build.MODEL}" }
        lifecycleScope.launch {
            val error = withContext(Dispatchers.IO) {
                try {
                    val r = SiteApi.pair(s, c, deviceName)
                    val j = r.json
                    if (r.code == 200 && j != null && j.optBoolean("success")) {
                        if (Prefs.savePairing(this@PairActivity, s, j.optLong("id").toString(), j.optString("key"), j.optString("site"))) null
                        else getString(R.string.err_keystore)
                    } else if (r.code == 429) {
                        getString(R.string.err_too_many)
                    } else {
                        j?.optString("message")?.ifEmpty { null } ?: getString(R.string.err_server, r.code)
                    }
                } catch (e: Exception) {
                    getString(R.string.err_unreachable)
                }
            }
            busy = false
            setBusy(false)
            if (error != null) {
                showError(error)
                return@launch
            }
            Lock.unlocked = true
            RelayService.start(this@PairActivity)
            startActivity(Intent(this@PairActivity, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK))
            finish()
        }
    }

    private fun setBusy(b: Boolean) {
        pairBtn.isEnabled = !b
        qrBtn.isEnabled = !b
        pairBtn.text = getString(if (b) R.string.pairing else R.string.pair)
        if (b) msg.visibility = View.GONE
    }

    private fun showError(text: String) {
        msg.text = text
        msg.visibility = View.VISIBLE
        msg.announceForAccessibility(text)
    }
}
