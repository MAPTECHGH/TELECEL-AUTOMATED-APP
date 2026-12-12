package com.mavetech.telecelrelay

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** What went wrong, in terms the screens can act on. */
enum class FailKind { OFFLINE, REVOKED, NOT_ADMIN, NOT_FOUND, SERVER }

sealed class ApiResult {
    class Ok(val json: JSONObject) : ApiResult()
    class Fail(val kind: FailKind, val message: String) : ApiResult()
}

object Net {
    fun online(c: Context): Boolean = try {
        val cm = c.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    } catch (e: Exception) {
        true // can't tell: let the request decide
    }
}

/** The app's view-only screens: signed calls to the site (orders, activity, summary). Never on the main thread. */
object Api {
    suspend fun call(c: Context, path: String, body: JSONObject = JSONObject()): ApiResult = withContext(Dispatchers.IO) {
        if (!Prefs.paired(c)) return@withContext ApiResult.Fail(FailKind.REVOKED, c.getString(R.string.err_not_paired))
        if (!Net.online(c)) return@withContext ApiResult.Fail(FailKind.OFFLINE, c.getString(R.string.err_offline))
        try {
            val r = SiteApi.signed(c, path, body, 20_000)
            val j = r.json
            when {
                r.code == 200 && j != null && j.optBoolean("success") -> ApiResult.Ok(j)
                r.code == 401 -> {
                    RelayState.revoked = true
                    ApiResult.Fail(FailKind.REVOKED, c.getString(R.string.err_revoked))
                }
                r.code == 403 && j?.optString("code") == "not_admin" ->
                    ApiResult.Fail(FailKind.NOT_ADMIN, j.optString("message").ifEmpty { c.getString(R.string.err_not_admin) })
                r.code == 404 -> ApiResult.Fail(FailKind.NOT_FOUND, j?.optString("message")?.ifEmpty { null } ?: c.getString(R.string.err_not_found))
                else -> ApiResult.Fail(FailKind.SERVER, c.getString(R.string.err_server, r.code))
            }
        } catch (e: Exception) {
            ApiResult.Fail(FailKind.OFFLINE, c.getString(R.string.err_unreachable))
        }
    }
}
