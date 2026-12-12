package com.mavetech.telecelrelay

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.activity.OnBackPressedCallback
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.bottomnavigation.BottomNavigationView
import org.json.JSONObject

/** A screen inside the main window. Views are built once and kept, so each tab keeps its place and filters. */
abstract class Tab(val host: MainActivity) {
    abstract val view: View
    open fun shown() {}
    open fun hidden() {}
}

/**
 * The app: Home · Orders · Activity · Phone · More, with a bottom bar.
 * Orders and Activity are view-only. Every screen sits behind the app lock when it is on.
 */
class MainActivity : BaseActivity() {
    companion object {
        const val EXTRA_TAB = "tab"
        const val EXTRA_STATUS = "status"
        private val TABS = listOf("home", "orders", "activity", "phone", "more")
    }

    lateinit var toolbar: MaterialToolbar
    private lateinit var nav: BottomNavigationView
    private val tabs = LinkedHashMap<String, Tab>()
    private var current = "home"
    /** The last summary from the site (Home fills it; Orders/More read the admin name from it). */
    var summary: JSONObject? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Prefs.paired(this)) {
            startActivity(Intent(this, PairActivity::class.java))
            finish()
            return
        }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        toolbar = MaterialToolbar(this).apply {
            title = Prefs.siteName(this@MainActivity).ifEmpty { getString(R.string.app_name) }
            subtitle = Prefs.adminName(this@MainActivity).let { if (it.isEmpty()) null else getString(R.string.signed_in_as, it) }
            setLogo(R.drawable.ic_toolbar_logo)
            logoDescription = getString(R.string.logo_desc)
        }
        toolbar.insets(top = true, bottom = false)
        root.addView(toolbar.full())

        val content = FrameLayout(this)
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))

        tabs["home"] = HomeTab(this)
        tabs["orders"] = OrdersTab(this)
        tabs["activity"] = ActivityTab(this)
        tabs["phone"] = PhoneTab(this)
        tabs["more"] = MoreTab(this)
        for (t in tabs.values) {
            t.view.visibility = View.GONE
            content.addView(t.view, FrameLayout.LayoutParams(-1, -1))
        }

        nav = BottomNavigationView(this)
        val labels = listOf(R.string.tab_home, R.string.tab_orders, R.string.tab_activity, R.string.tab_phone, R.string.tab_more)
        val icons = listOf(R.drawable.ic_home, R.drawable.ic_orders, R.drawable.ic_activity, R.drawable.ic_phone, R.drawable.ic_more)
        for (i in TABS.indices) nav.menu.add(0, i + 1, i, labels[i]).setIcon(icons[i])
        nav.labelVisibilityMode = BottomNavigationView.LABEL_VISIBILITY_LABELED
        nav.setOnItemSelectedListener { select(TABS[it.itemId - 1]); true }
        root.addView(nav.full())
        setContentView(root)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (current != "home") go("home") else { isEnabled = false; onBackPressedDispatcher.onBackPressed() }
            }
        })

        val start = savedInstanceState?.getString("tab") ?: intent.getStringExtra(EXTRA_TAB) ?: "home"
        go(start)
        intent.getStringExtra(EXTRA_STATUS)?.let { (tabs["orders"] as OrdersTab).filter(it) }

        if (!Prefs.aboutShown(this)) {
            Prefs.setAboutShown(this)
            showDeveloper()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_TAB)?.let { go(it) }
        intent.getStringExtra(EXTRA_STATUS)?.let { (tabs["orders"] as OrdersTab).filter(it) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("tab", current)
    }

    override fun onResume() {
        super.onResume()
        if (RelayState.revoked) {
            NoticeActivity.open(this, NoticeActivity.REMOVED)
            return
        }
        tabs[current]?.shown()
    }

    override fun onPause() {
        tabs[current]?.hidden()
        super.onPause()
    }

    /** Switch tab from code (also updates the bottom bar). */
    fun go(name: String) {
        val i = TABS.indexOf(name).takeIf { it >= 0 } ?: 0
        if (nav.selectedItemId != i + 1) nav.selectedItemId = i + 1 else select(TABS[i])
    }

    private fun select(name: String) {
        if (name == current && tabs[name]?.view?.visibility == View.VISIBLE) return
        tabs[current]?.let { it.hidden(); it.view.visibility = View.GONE }
        current = name
        tabs[name]?.let { it.view.visibility = View.VISIBLE; it.shown() }
    }

    fun openOrders(status: String) {
        (tabs["orders"] as OrdersTab).filter(status)
        go("orders")
    }

    /** Called by Home with each fresh summary: keeps the title right and enforces the lowest allowed app build. */
    fun onSummary(s: JSONObject) {
        summary = s
        val admin = s.optJSONObject("admin")?.optString("name").orEmpty()
        if (admin.isNotEmpty()) Prefs.setAdminName(this, admin)
        toolbar.title = s.optString("site").ifEmpty { Prefs.siteName(this).ifEmpty { getString(R.string.app_name) } }
        toolbar.subtitle = if (admin.isEmpty()) null else getString(R.string.signed_in_as, admin)
        if (s.optInt("minVersion", 1) > BuildConfig.VERSION_CODE) {
            NoticeActivity.open(this, NoticeActivity.UPDATE, s.optString("downloadUrl").takeIf { it.isNotEmpty() && it != "null" })
        }
    }
}
