package com.mavetech.telecelrelay

import android.view.Gravity
import android.view.View
import androidx.core.widget.NestedScrollView
import androidx.lifecycle.lifecycleScope
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.button.MaterialButtonToggleGroup
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Activity (view-only): the site's Telecel log (sign-ins, OTPs, sends, problems) or the requests this relay
 * carried, newest first, 20 at a time.
 */
class ActivityTab(host: MainActivity) : Tab(host) {
    private val c = host
    private val refresh = SwipeRefreshLayout(c)
    private val list = c.column(0, Space.S)
    private val footer = c.column(0, 0)
    private var kind = "telecel"
    private var page = 0
    private var pages = 1
    private var job: Job? = null
    private var loadedAt = 0L

    override val view: View = refresh

    init {
        val col = c.column(Space.L, Space.M)
        val toggle = MaterialButtonToggleGroup(c).apply { isSingleSelection = true; isSelectionRequired = true }
        val a = c.button(c.getString(R.string.act_telecel), "outlined") {}.apply { id = View.generateViewId() }
        val b = c.button(c.getString(R.string.act_phone), "outlined") {}.apply { id = View.generateViewId() }
        toggle.addView(a.weight())
        toggle.addView(b.weight())
        toggle.check(a.id)
        toggle.addOnButtonCheckedListener { _, id, checked ->
            if (checked) { kind = if (id == a.id) "telecel" else "phone"; reload() }
        }
        col.addView(toggle.full())
        col.addView(list.full())
        col.addView(footer.full())
        refresh.addView(NestedScrollView(c).apply { addView(col) })
        refresh.setOnRefreshListener { reload() }
        refresh.setColorSchemeColors(c.getColor(R.color.brand))
    }

    override fun shown() {
        if (page == 0 || System.currentTimeMillis() - loadedAt > 60_000) reload()
    }

    private fun reload() {
        job?.cancel()
        page = 0
        pages = 1
        list.removeAllViews()
        footer.removeAllViews()
        footer.addView(c.stateBox(c.getString(R.string.loading), loading = true))
        loadMore()
    }

    private fun loadMore() {
        if (job?.isActive == true || page >= pages) return
        val want = page + 1
        val k = kind
        job = c.lifecycleScope.launch {
            val r = Api.call(c, "/relay-app/activity", JSONObject().put("page", want).put("kind", k))
            refresh.isRefreshing = false
            footer.removeAllViews()
            when (r) {
                is ApiResult.Ok -> {
                    loadedAt = System.currentTimeMillis()
                    page = r.json.optInt("page", want)
                    pages = r.json.optInt("pages", 1)
                    val items = r.json.optJSONArray("items")
                    for (i in 0 until (items?.length() ?: 0)) {
                        val o = items!!.getJSONObject(i)
                        list.addView((if (k == "phone") jobRow(o) else logRow(o)).full())
                    }
                    if (list.childCount == 0) footer.addView(c.stateBox(c.getString(R.string.no_activity)))
                    else if (page < pages) footer.addView(c.button(c.getString(R.string.load_older), "outlined") { loadMore() }.full())
                    else footer.addView(c.muted(c.getString(R.string.end_of_activity)).apply { gravity = Gravity.CENTER })
                }
                is ApiResult.Fail -> {
                    if (r.kind == FailKind.REVOKED) { NoticeActivity.open(c, NoticeActivity.REMOVED); return@launch }
                    footer.addView(c.stateBox(r.message, action = c.getString(R.string.retry)) { if (page == 0) reload() else loadMore() })
                }
            }
        }
    }

    private fun logRow(o: JSONObject): View {
        val look = when (o.optString("level")) {
            "error" -> StatusLook(c.getString(R.string.lvl_problem), "!", Tone.BAD)
            "warn" -> StatusLook(c.getString(R.string.lvl_warning), "▲", Tone.WARN)
            else -> StatusLook(c.getString(R.string.lvl_info), "i", Tone.INFO)
        }
        return c.card(Space.M, Space.XS) {
            val r = c.row()
            r.addView(c.pill(look))
            r.addView(c.muted(Format.dateTime(o.optString("createdAt"))).weight())
            addView(r.full())
            addView(c.body(o.optString("message")).apply { setTextIsSelectable(true) })
        }
    }

    private fun jobRow(o: JSONObject): View {
        val st = o.optString("status")
        val err = o.optString("error").takeIf { it.isNotEmpty() && it != "null" }
        val look = when {
            st == "done" && err != null -> StatusLook(c.getString(R.string.j_blocked), "!", Tone.BAD)
            st == "done" -> StatusLook(c.getString(R.string.j_answered), "✓", Tone.GOOD)
            st == "taken" || st == "queued" -> StatusLook(c.getString(R.string.j_running), "…", Tone.WARN)
            st == "failed" || st == "lost" -> StatusLook(c.getString(R.string.j_lost), "!", Tone.BAD)
            st == "notsent" -> StatusLook(c.getString(R.string.j_not_sent), "–", Tone.MUTED)
            else -> StatusLook(c.getString(R.string.j_not_picked), "–", Tone.MUTED)
        }
        return c.card(Space.M, Space.XS) {
            val r = c.row()
            r.addView(c.pill(look))
            r.addView(c.muted(Format.dateTime(o.optString("createdAt"))).weight())
            addView(r.full())
            addView(c.body("${o.optString("method")} ${o.optString("path")}").apply { typeface = android.graphics.Typeface.MONOSPACE; textSize = 13f })
            val extra = listOfNotNull(
                o.optString("resStatus").takeIf { it.isNotEmpty() && it != "null" }?.let { c.getString(R.string.j_telecel_code, it) },
                o.optString("ms").takeIf { it.isNotEmpty() && it != "null" }?.toLongOrNull()?.let { c.getString(R.string.j_took, it / 1000.0) },
                err,
            ).joinToString(" · ")
            if (extra.isNotEmpty()) addView(c.muted(extra))
        }
    }
}
