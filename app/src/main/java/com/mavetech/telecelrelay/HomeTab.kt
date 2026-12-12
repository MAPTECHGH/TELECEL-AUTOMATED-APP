package com.mavetech.telecelrelay

import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.NestedScrollView
import androidx.lifecycle.lifecycleScope
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Home: this phone's relay status (live), today's orders, orders waiting, Telecel accounts and packages, a notice
 * from the site, and who built the app. Everything shown about orders and accounts comes from the site.
 */
class HomeTab(host: MainActivity) : Tab(host) {
    private val c = host
    private val ui = Handler(Looper.getMainLooper())
    private val refresh = SwipeRefreshLayout(c)
    private val col = c.column(Space.L, Space.M)
    private val relayText: TextView = c.body("")
    private val relayPill = TextView(c)
    private val siteBox = c.column(0, Space.M)
    private var loadJob: Job? = null
    private var loadedAt = 0L

    override val view: View = refresh

    private val tick = object : Runnable {
        override fun run() {
            drawRelay()
            ui.postDelayed(this, 2_000)
        }
    }

    init {
        col.addView(c.card {
            val head = c.row(Space.S)
            head.addView(c.title(c.getString(R.string.this_phone)).weight())
            head.addView(relayPill)
            addView(head.full())
            addView(relayText)
            val r = c.row()
            r.addView(c.button(c.getString(R.string.test_telecel), "outlined") {
                RelayState.testResult = c.getString(R.string.testing)
                RelayService.start(c, RelayService.ACTION_TEST)
                drawRelay()
            }.weight())
            r.addView(c.button(c.getString(R.string.reload_page), "outlined") { RelayService.start(c, RelayService.ACTION_RELOAD) }.weight())
            addView(r.full())
        }.full())
        col.addView(siteBox.full())
        col.addView(c.card { addView(c.developerBlock().full()) }.full())
        val scroll = NestedScrollView(c).apply { addView(col) }
        refresh.addView(scroll)
        refresh.setOnRefreshListener { load(force = true) }
        refresh.setColorSchemeColors(c.getColor(R.color.brand))
    }

    override fun shown() {
        ui.post(tick)
        if (System.currentTimeMillis() - loadedAt > 30_000) load(force = false)
    }

    override fun hidden() {
        ui.removeCallbacks(tick)
    }

    private fun drawRelay() {
        val ok = RelayState.running && RelayState.connected
        val look = when {
            !RelayState.running -> StatusLook(c.getString(R.string.relay_stopped), "■", Tone.BAD)
            !RelayState.connected -> StatusLook(c.getString(R.string.relay_connecting), "…", Tone.WARN)
            RelayState.portalState == "blocked" -> StatusLook(c.getString(R.string.portal_blocked), "!", Tone.BAD)
            RelayState.portalState == "ready" -> StatusLook(c.getString(R.string.relay_ready), "✓", Tone.GOOD)
            else -> StatusLook(c.getString(R.string.portal_loading), "…", Tone.WARN)
        }
        val p = c.pill(look)
        relayPill.text = p.text
        relayPill.setTextColor(p.currentTextColor)
        relayPill.background = p.background
        relayPill.setPadding(p.paddingLeft, p.paddingTop, p.paddingRight, p.paddingBottom)
        relayPill.textSize = 12.5f
        relayPill.contentDescription = p.contentDescription
        relayText.text = buildString {
            append(c.getString(R.string.last_contact, Format.ago(RelayState.lastContact)))
            append('\n').append(c.getString(R.string.requests_since_start, RelayState.requests))
            if (RelayState.lastRequest.isNotEmpty()) append('\n').append(c.getString(R.string.last_request, RelayState.lastRequest, Format.ago(RelayState.lastRequestAt)))
            if (!ok && RelayState.running) append('\n').append(RelayState.connection)
            if (RelayState.testResult.isNotEmpty()) append('\n').append(c.getString(R.string.test_result, RelayState.testResult))
        }
    }

    fun load(force: Boolean) {
        if (loadJob?.isActive == true) return
        if (!force && siteBox.childCount == 0) siteBox.addView(c.stateBox(c.getString(R.string.loading), loading = true))
        loadJob = c.lifecycleScope.launch {
            val r = Api.call(c, "/relay-app/summary")
            refresh.isRefreshing = false
            siteBox.removeAllViews()
            when (r) {
                is ApiResult.Ok -> {
                    loadedAt = System.currentTimeMillis()
                    host.onSummary(r.json)
                    draw(r.json)
                }
                is ApiResult.Fail -> {
                    if (r.kind == FailKind.REVOKED) {
                        NoticeActivity.open(c, NoticeActivity.REMOVED)
                        return@launch
                    }
                    siteBox.addView(c.card {
                        addView(c.stateBox(r.message, action = c.getString(R.string.retry)) { load(force = true) })
                    }.full())
                }
            }
        }
    }

    private fun draw(s: JSONObject) {
        val notice = s.optString("notice")
        if (notice.isNotEmpty() && notice != "null") {
            siteBox.addView(c.card {
                addView(c.title(c.getString(R.string.notice_from_site)))
                addView(c.body(notice))
            }.full())
        }

        val relay = s.optJSONObject("relay")
        val how = relay?.optString("how")
        if (how == "offline") {
            siteBox.addView(c.card { addView(c.body(c.getString(R.string.site_says_offline)).apply { setTextColor(c.toneColor(Tone.BAD)) }) }.full())
        }

        // Today
        val today = s.optJSONObject("today") ?: JSONObject()
        val open = s.optJSONObject("open") ?: JSONObject()
        siteBox.addView(c.card {
            addView(c.title(c.getString(R.string.today)))
            val grid = GridLayout(c).apply { columnCount = 2; useDefaultMargins = false }
            fun cell(label: String, value: String, status: String?) {
                val box = c.column(Space.S, 2).apply {
                    addView(c.heading(value, 22f))
                    addView(c.muted(label))
                    if (status != null) {
                        isClickable = true
                        isFocusable = true
                        setOnClickListener { host.openOrders(status) }
                        contentDescription = "$label: $value. Opens the orders list."
                        val tv = android.util.TypedValue()
                        c.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
                        setBackgroundResource(tv.resourceId)
                    }
                }
                grid.addView(box, GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED, 1f), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply { width = 0 })
            }
            val delivered = today.optJSONObject("delivered")
            cell(c.getString(R.string.delivered_today), (delivered?.optInt("n") ?: 0).toString(), "delivered")
            cell(c.getString(R.string.sales_today), Format.money(delivered?.optString("amount")), null)
            cell(c.getString(R.string.waiting_now), open.optInt("waiting").toString(), "queued")
            cell(c.getString(R.string.needs_review_now), open.optInt("review").toString(), "review")
            val failed = (today.optJSONObject("failed")?.optInt("n") ?: 0) + (today.optJSONObject("refunded")?.optInt("n") ?: 0)
            cell(c.getString(R.string.failed_refunded_today), failed.toString(), "refunded")
            cell(c.getString(R.string.route_label), if (relay?.optString("route") == "phone") c.getString(R.string.route_phone) else c.getString(R.string.route_server), null)
            addView(grid.full())
        }.full())

        // Telecel accounts
        val accounts = s.optJSONArray("accounts")
        siteBox.addView(c.card {
            addView(c.title(c.getString(R.string.telecel_accounts)))
            if (accounts == null || accounts.length() == 0) addView(c.muted(c.getString(R.string.no_accounts)))
            for (i in 0 until (accounts?.length() ?: 0)) {
                val a = accounts!!.getJSONObject(i)
                val head = c.row()
                head.addView(c.body(a.optString("label")).weight())
                val st = a.optString("state")
                head.addView(c.pill(when (st) {
                    "ready" -> StatusLook(c.getString(R.string.signed_in), "✓", Tone.GOOD)
                    "waiting_otp" -> StatusLook(c.getString(R.string.waiting_otp), "…", Tone.WARN)
                    "disabled" -> StatusLook(c.getString(R.string.switched_off), "■", Tone.MUTED)
                    else -> StatusLook(c.getString(R.string.signed_out), "!", Tone.BAD)
                }))
                addView(head.full())
                val err = a.optString("lastError")
                if (st != "ready" && err.isNotEmpty() && err != "null") addView(c.muted(err).apply { setTextColor(c.toneColor(Tone.BAD)) })
                val pk = a.optJSONArray("packages")
                for (j in 0 until (pk?.length() ?: 0)) {
                    val p = pk!!.getJSONObject(j)
                    val bal = p.optString("balanceGb").takeIf { it.isNotEmpty() && it != "null" }
                    // Balances are as last read by the site: show when, so an old figure isn't taken as current.
                    addView(c.muted(c.getString(R.string.package_line, p.optString("label"), if (bal == null) "–" else Format.gb(bal), Format.short(p.optString("readAt")))))
                }
            }
        }.full())
        siteBox.addView(c.muted(c.getString(R.string.updated_at, Format.dateTime(s.optString("serverTime")))))
    }
}
