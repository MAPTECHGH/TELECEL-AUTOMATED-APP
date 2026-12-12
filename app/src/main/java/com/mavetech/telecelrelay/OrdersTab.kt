package com.mavetech.telecelrelay

import android.content.Intent
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import androidx.core.widget.NestedScrollView
import androidx.lifecycle.lifecycleScope
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Orders (view-only): search by reference, number or customer; filter by status; 20 at a time; tap for details. */
class OrdersTab(host: MainActivity) : Tab(host) {
    private val c = host
    private val refresh = SwipeRefreshLayout(c)
    private val list = c.column(0, Space.S)
    private val footer = c.column(0, 0)
    private val chips = ChipGroup(c)
    private val search: TextInputEditText
    private var status = ""
    private var q = ""
    private var page = 0
    private var pages = 1
    private var job: Job? = null
    private var loadedAt = 0L

    override val view: View = refresh

    private val filters = listOf(
        "" to R.string.f_all, "queued" to R.string.f_queued, "processing" to R.string.f_processing, "delivered" to R.string.f_delivered,
        "review" to R.string.f_review, "failed" to R.string.f_failed, "refunded" to R.string.f_refunded,
    )

    init {
        val col = c.column(Space.L, Space.M)
        val box = TextInputLayout(c, null, com.google.android.material.R.attr.textInputOutlinedStyle).apply {
            hint = c.getString(R.string.search_orders)
            endIconMode = TextInputLayout.END_ICON_CLEAR_TEXT
        }
        search = TextInputEditText(box.context).apply {
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { _, action, ev ->
                if (action == EditorInfo.IME_ACTION_SEARCH || ev?.keyCode == KeyEvent.KEYCODE_ENTER) { runSearch(); true } else false
            }
        }
        box.addView(search)
        box.setEndIconOnClickListener { search.setText(""); runSearch() }
        col.addView(box.full())

        chips.isSingleSelection = true
        chips.isSelectionRequired = true
        for ((i, f) in filters.withIndex()) {
            chips.addView(Chip(c, null, com.google.android.material.R.attr.chipStyle).apply {
                id = View.generateViewId()
                tag = f.first
                text = c.getString(f.second)
                isCheckable = true
                isChecked = i == 0
                setOnClickListener { if (status != f.first) { status = f.first; reload() } }
            })
        }
        chips.isSingleLine = true
        col.addView(HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; addView(chips) }.full())
        col.addView(list.full())
        col.addView(footer.full())
        refresh.addView(NestedScrollView(c).apply { addView(col) })
        refresh.setOnRefreshListener { reload() }
        refresh.setColorSchemeColors(c.getColor(R.color.brand))
    }

    override fun shown() {
        if (page == 0 || System.currentTimeMillis() - loadedAt > 60_000) reload()
    }

    /** From Home or a notification: show only orders with this status. */
    fun filter(s: String) {
        status = if (filters.any { it.first == s }) s else ""
        for (i in 0 until chips.childCount) {
            val ch = chips.getChildAt(i) as Chip
            ch.isChecked = ch.tag == status
        }
        page = 0
        if (view.visibility == View.VISIBLE) reload()
    }

    private fun runSearch() {
        q = search.text?.toString()?.trim().orEmpty()
        (c.getSystemService(InputMethodManager::class.java)).hideSoftInputFromWindow(search.windowToken, 0)
        reload()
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
        job = c.lifecycleScope.launch {
            val r = Api.call(c, "/relay-app/orders", JSONObject().put("page", want).put("status", status).put("q", q))
            refresh.isRefreshing = false
            footer.removeAllViews()
            when (r) {
                is ApiResult.Ok -> {
                    loadedAt = System.currentTimeMillis()
                    page = r.json.optInt("page", want)
                    pages = r.json.optInt("pages", 1)
                    val items = r.json.optJSONArray("items")
                    for (i in 0 until (items?.length() ?: 0)) list.addView(row(items!!.getJSONObject(i)).full())
                    if (list.childCount == 0) {
                        footer.addView(c.stateBox(c.getString(if (q.isEmpty() && status.isEmpty()) R.string.no_orders else R.string.no_orders_match)))
                    } else if (page < pages) {
                        footer.addView(c.button(c.resources.getQuantityString(R.plurals.load_more, r.json.optInt("total") - list.childCount, r.json.optInt("total") - list.childCount), "outlined") { loadMore() }.full())
                    } else {
                        footer.addView(c.muted(c.resources.getQuantityString(R.plurals.end_of_list, r.json.optInt("total"), r.json.optInt("total"))).apply { gravity = android.view.Gravity.CENTER })
                    }
                }
                is ApiResult.Fail -> {
                    if (r.kind == FailKind.REVOKED) { NoticeActivity.open(c, NoticeActivity.REMOVED); return@launch }
                    footer.addView(c.stateBox(r.message, action = c.getString(R.string.retry)) { if (page == 0) reload() else loadMore() })
                }
            }
        }
    }

    private fun row(o: JSONObject): View {
        val look = Format.status(o.optString("status"))
        val card = c.card(Space.M, Space.XS) {
            val top = c.row()
            top.addView(c.title(o.optString("recipient")).weight())
            top.addView(c.pill(look))
            addView(top.full())
            addView(c.body("${Format.gb(o.optString("volumeGb"))} · ${Format.money(o.optString("amount"))}"))
            addView(c.muted("${o.optString("reference")} · ${o.optString("customer")}"))
            addView(c.muted(Format.dateTime(o.optString("createdAt"))))
        }
        card.isClickable = true
        card.isFocusable = true
        card.contentDescription = c.getString(R.string.order_row_desc, o.optString("recipient"), Format.gb(o.optString("volumeGb")), look.label)
        card.setOnClickListener {
            c.startActivity(Intent(c, OrderDetailActivity::class.java).putExtra("reference", o.optString("reference")))
        }
        return card
    }
}
