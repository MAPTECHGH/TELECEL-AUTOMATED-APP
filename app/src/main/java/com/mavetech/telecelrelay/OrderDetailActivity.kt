package com.mavetech.telecelrelay

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
import androidx.core.widget.NestedScrollView
import androidx.lifecycle.lifecycleScope
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.appbar.MaterialToolbar
import kotlinx.coroutines.launch
import org.json.JSONObject

/** One order, view-only: everything the site knows about it and its full timeline (to the second). */
class OrderDetailActivity : BaseActivity() {
    private lateinit var content: LinearLayout
    private lateinit var refresh: SwipeRefreshLayout
    private var reference = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        reference = intent.getStringExtra("reference").orEmpty()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val bar = MaterialToolbar(this).apply {
            title = reference
            subtitle = getString(R.string.order_details)
            setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material)
            setNavigationContentDescription(R.string.back)
            setNavigationOnClickListener { finish() }
        }
        bar.insets(top = true, bottom = false)
        root.addView(bar.full())
        content = column(Space.L, Space.M)
        refresh = SwipeRefreshLayout(this).apply {
            addView(NestedScrollView(this@OrderDetailActivity).apply { addView(content) })
            setOnRefreshListener { load() }
            setColorSchemeColors(getColor(R.color.brand))
        }
        refresh.insets(top = false, bottom = true)
        root.addView(refresh, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        load()
    }

    private fun load() {
        if (content.childCount == 0) content.addView(stateBox(getString(R.string.loading), loading = true))
        lifecycleScope.launch {
            val r = Api.call(this@OrderDetailActivity, "/relay-app/order", JSONObject().put("reference", reference))
            refresh.isRefreshing = false
            content.removeAllViews()
            when (r) {
                is ApiResult.Ok -> draw(r.json.optJSONObject("order") ?: JSONObject(), r.json)
                is ApiResult.Fail -> {
                    if (r.kind == FailKind.REVOKED) { NoticeActivity.open(this@OrderDetailActivity, NoticeActivity.REMOVED); return@launch }
                    content.addView(stateBox(r.message, action = getString(R.string.retry)) { load() })
                }
            }
        }
    }

    private fun line(label: String, value: String?) {
        if (value.isNullOrEmpty() || value == "null") return
        content.addView(column(0, 2).apply {
            addView(muted(label))
            addView(body(value).apply { setTextIsSelectable(true) })
        }.full())
    }

    private fun draw(o: JSONObject, all: JSONObject) {
        val look = Format.status(o.optString("status"))
        content.addView(card {
            val top = row()
            top.addView(heading(o.optString("recipient"), 22f).weight())
            top.addView(pill(look))
            addView(top.full())
            val gbText = Format.gb(o.optString("volumeGb"))
            val pkgName = o.optString("packageName").takeIf { it.isNotEmpty() && it != "null" && it.replace(" ", "") != gbText.replace(" ", "") }
            addView(body(listOfNotNull(gbText, pkgName, Format.money(o.optString("amount"))).joinToString(" · ")))
            addView(button(getString(R.string.copy_reference), "text") {
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Reference", o.optString("reference")))
                Toast.makeText(this@OrderDetailActivity, R.string.copied, Toast.LENGTH_SHORT).show()
            })
        }.full())
        line(getString(R.string.d_customer), listOf(o.optString("customer"), o.optString("customerEmail")).filter { it.isNotEmpty() && it != "null" }.joinToString(" · "))
        line(getString(R.string.d_channel), o.optString("channel").uppercase())
        line(getString(R.string.d_client_ref), o.optString("clientRef"))
        line(getString(R.string.d_placed), Format.dateTime(o.optString("createdAt")))
        line(getString(R.string.d_sent), o.optString("sentAt").let { if (it.isEmpty() || it == "null") null else Format.dateTime(it) })
        line(getString(R.string.d_completed), o.optString("completedAt").let { if (it.isEmpty() || it == "null") null else Format.dateTime(it) })
        line(getString(R.string.d_sent_with), o.optString("sentWith"))
        val before = o.optString("beforeGb")
        val after = o.optString("afterGb")
        if (before != "null" && before.isNotEmpty()) line(getString(R.string.d_gb), "${Format.gb(before)} → ${if (after == "null" || after.isEmpty()) "?" else Format.gb(after)}")
        line(getString(R.string.d_next_check), o.optString("nextCheckAt").let { if (it.isEmpty() || it == "null") null else Format.dateTime(it) })
        line(getString(R.string.d_reply), o.optString("telecelReply"))
        line(getString(R.string.d_note), o.optString("adminNote"))

        content.addView(heading(getString(R.string.timeline), 18f).apply { setPadding(0, dp(Space.S), 0, 0) })
        val tl = all.optJSONArray("timeline")
        for (i in 0 until (tl?.length() ?: 0)) {
            val e = tl!!.getJSONObject(i)
            val l = Format.status(e.optString("status"))
            content.addView(card(Space.M, Space.XS) {
                val r = row()
                r.addView(pill(l))
                r.addView(muted(Format.dateTime(e.optString("at"))).weight())
                addView(r.full())
                val note = e.optString("note")
                if (note.isNotEmpty() && note != "null") addView(body(note))
            }.full())
        }
        content.addView(muted(getString(R.string.view_only_note)).apply { visibility = View.VISIBLE })
    }
}
