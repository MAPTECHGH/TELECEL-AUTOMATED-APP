package com.mavetech.telecelrelay

import android.content.Context
import android.graphics.Bitmap
import android.widget.EditText
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withHint
import androidx.test.espresso.matcher.ViewMatchers.withSubstring
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.hamcrest.Matchers.allOf
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * The main journey against a fake website (MockWebServer on the phone itself, debug build only):
 * welcome → pairing code → Home (site data) → Orders → order details → Activity → More, then the
 * "removed on the site" screen. Screenshots of each step are saved for review.
 */
@RunWith(AndroidJUnit4::class)
class AppFlowTest {
    private lateinit var server: MockWebServer
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    @Volatile private var revoke = false
    private val paths = mutableListOf<String>()

    private fun json(o: JSONObject, code: Int = 200) = MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(o.toString())

    @Before
    fun setUp() {
        ctx.getSharedPreferences("relay", Context.MODE_PRIVATE).edit().clear().commit()
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path ?: ""
                synchronized(paths) { paths.add(path) }
                // Every call except pairing must be signed.
                if (path != "/relay-app/pair" && (request.getHeader("X-Relay-Sign")?.length != 64 || request.getHeader("X-Relay-Device") != "7")) {
                    return json(JSONObject().put("success", false), 401)
                }
                if (revoke && path != "/relay-app/pair") return json(JSONObject().put("success", false).put("message", "removed"), 401)
                return when (path) {
                    "/relay-app/pair" -> {
                        val b = JSONObject(request.body.readUtf8())
                        if (b.optString("code") == "12345678") json(JSONObject().put("success", true).put("id", 7).put("key", "k".repeat(64)).put("site", "Test Data Portal"))
                        else json(JSONObject().put("success", false).put("message", "That pairing code is wrong or has expired."), 400)
                    }
                    "/relay-app/poll" -> {
                        Thread.sleep(1500)
                        json(JSONObject().put("success", true).put("jobs", org.json.JSONArray()).put("review", 1))
                    }
                    "/relay-app/summary" -> json(JSONObject(SUMMARY))
                    "/relay-app/orders" -> json(JSONObject(ORDERS))
                    "/relay-app/order" -> json(JSONObject(ORDER))
                    "/relay-app/activity" -> json(JSONObject(ACTIVITY))
                    else -> json(JSONObject().put("success", false), 404)
                }
            }
        }
        server.start()
    }

    @After
    fun tearDown() {
        RelayService.stop(ctx)
        server.shutdown()
    }

    private fun shot(name: String) {
        Thread.sleep(700)
        val bmp: Bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return
        val dir = File(ctx.getExternalFilesDir(null), "shots").apply { mkdirs() }
        FileOutputStream(File(dir, "$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Waits until a view with this text exists (on screen, unless [onScreen] is false). Several matches count as found. */
    private fun waitFor(text: String, ms: Long = 10_000, onScreen: Boolean = true) {
        val end = System.currentTimeMillis() + ms
        while (true) {
            try {
                if (onScreen) onView(allOf(withSubstring(text), isDisplayed())).check(matches(isDisplayed()))
                else onView(withSubstring(text)).check(matches(withSubstring(text)))
                return
            } catch (e: androidx.test.espresso.AmbiguousViewMatcherException) {
                return
            } catch (e: Throwable) {
                if (System.currentTimeMillis() > end) throw e
                Thread.sleep(300)
            }
        }
    }

    @Test
    fun fullJourney() {
        val site = "http://127.0.0.1:${server.port}"
        ActivityScenario.launch(StartActivity::class.java)

        // Welcome
        waitFor("Your Telecel orders")
        shot("01-welcome")
        onView(withText("Skip")).perform(click())

        // Pairing: a wrong code shows the site's message; the right one pairs
        waitFor("Connect to your site")
        shot("02-pair")
        onView(allOf(isAssignableFrom(EditText::class.java), withHint("Site address"))).perform(scrollTo(), replaceText(site))
        onView(allOf(isAssignableFrom(EditText::class.java), withHint("Pairing code"))).perform(scrollTo(), replaceText("99999999"), closeSoftKeyboard())
        onView(withText("Pair")).perform(scrollTo(), click())
        waitFor("wrong or has expired")
        shot("03-pair-wrong-code")
        onView(allOf(isAssignableFrom(EditText::class.java), withHint("Pairing code"))).perform(scrollTo(), replaceText("12345678"), closeSoftKeyboard())
        onView(withText("Pair")).perform(scrollTo(), click())

        // First open: the developer popup
        waitFor("M-AVETECH IT SERVICES")
        shot("04-developer-popup")
        onView(withText("Close")).perform(click())

        // Home with the site's data
        waitFor("Delivered today", onScreen = false)
        waitFor("Signed in as Ama Admin")
        shot("05-home")
        assertTrue("key must be stored encrypted", ctx.getSharedPreferences("relay", Context.MODE_PRIVATE).getString("key", null) == null)

        // Orders → details
        onView(allOf(withText("Orders"), isDisplayed())).perform(click())
        waitFor("0201234567")
        shot("06-orders")
        onView(withSubstring("0201234567")).perform(click())
        waitFor("Timeline")
        waitFor("Picked up by the relay phone", onScreen = false)
        shot("07-order-detail")
        pressBack()

        // Activity
        onView(allOf(withText("Activity"), isDisplayed())).perform(click())
        waitFor("signed in to Telecel")
        shot("08-activity")

        // Phone and More
        onView(allOf(withText("Phone"), isDisplayed())).perform(click())
        waitFor("Phone settings")
        shot("09-phone")
        onView(allOf(withText("More"), isDisplayed())).perform(click())
        waitFor("App lock")
        shot("10-more")

        // Dark theme
        onView(allOf(withText("Dark"), isDisplayed())).perform(click())
        Thread.sleep(1500)
        onView(allOf(withText("Home"), isDisplayed())).perform(click())
        waitFor("Delivered today", onScreen = false)
        shot("10b-home-dark")
        onView(allOf(withText("Orders"), isDisplayed())).perform(click())
        waitFor("0201234567")
        shot("10c-orders-dark")

        // The site removes the phone → "This phone was removed"
        revoke = true
        onView(allOf(withText("Home"), isDisplayed())).perform(click())
        Thread.sleep(6000) // the relay's next poll gets the site's "not accepted" answer
        ActivityScenario.launch(StartActivity::class.java)
        waitFor("This phone was removed", 40_000)
        shot("11-removed")

        synchronized(paths) {
            assertTrue(paths.contains("/relay-app/summary"))
            assertTrue(paths.contains("/relay-app/orders"))
            assertTrue(paths.contains("/relay-app/order"))
            assertTrue(paths.contains("/relay-app/activity"))
            assertTrue(paths.contains("/relay-app/poll"))
        }
        assertEquals(7L, Prefs.deviceId(ctx).toLong())
    }

    companion object {
        const val SUMMARY = """{"success":true,"site":"Test Data Portal","admin":{"name":"Ama Admin"},"relay":{"route":"phone","how":"phone"},
            "today":{"queued":{"n":1,"amount":"5.00"},"processing":{"n":0,"amount":"0"},"delivered":{"n":12,"amount":"540.00"},"review":{"n":1,"amount":"20"},"failed":{"n":0,"amount":"0"},"refunded":{"n":1,"amount":"10"}},
            "open":{"waiting":1,"review":1},
            "accounts":[{"label":"Main account","state":"ready","lastError":null,"packages":[{"label":"Bundle Sharer","balanceGb":"2829.49","readAt":"2026-12-12T10:40:11.000Z","endDate":"20270208"}]}],
            "minVersion":1,"notice":"Maintenance tonight 23:00–23:30.","downloadUrl":null,"serverTime":"2026-12-12T10:50:00.000Z"}"""
        const val ORDERS = """{"success":true,"page":1,"pages":1,"total":2,"items":[
            {"reference":"TCNEZUT8SYSAYB","recipient":"0201234567","packageName":"10 GB","volumeGb":"10.00","amount":"45.00","status":"delivered","channel":"web","customer":"Kwame","createdAt":"2026-12-12T10:50:39.000Z","completedAt":"2026-12-12T10:50:44.000Z"},
            {"reference":"TC2UN2VKHVUNX6","recipient":"0509990000","packageName":"5 GB","volumeGb":"5.00","amount":"23.00","status":"review","channel":"api","customer":"Reseller","createdAt":"2026-12-12T10:40:00.000Z","completedAt":null}]}"""
        const val ORDER = """{"success":true,"order":{"reference":"TCNEZUT8SYSAYB","recipient":"0201234567","packageName":"10 GB","volumeGb":"10.00","amount":"45.00","status":"delivered","channel":"web","clientRef":null,"customer":"Kwame","customerEmail":"kwame@example.com","sentWith":"Main account · Bundle Sharer","beforeGb":"0.00","afterGb":"10.00","telecelReply":"[Main account · Bundle Sharer] Beneficiary added successfully","adminNote":null,"attempts":1,"createdAt":"2026-12-12T10:50:39.000Z","sentAt":"2026-12-12T10:50:41.000Z","completedAt":"2026-12-12T10:50:44.000Z","nextCheckAt":null},
            "timeline":[{"status":"placed","at":"2026-12-12T10:50:39.000Z","note":null},{"status":"processing","at":"2026-12-12T10:50:41.000Z","note":"Main account · Bundle Sharer"},{"status":"processing","at":"2026-12-12T10:50:42.000Z","note":"Picked up by the relay phone (Shop phone) and sent to Telecel"},{"status":"delivered","at":"2026-12-12T10:50:44.000Z","note":null}]}"""
        const val ACTIVITY = """{"success":true,"page":1,"pages":1,"items":[{"id":3,"level":"info","message":"Main account: signed in to Telecel.","createdAt":"2026-12-12T10:08:37.000Z"},{"id":2,"level":"warn","message":"Order TC2UN2VKHVUNX6: no clear answer from Telecel. Checking Telecel's list in 2 min.","createdAt":"2026-12-12T10:41:00.000Z"}]}"""
    }
}
