package com.torayuri.todaytodo

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** GitHub Releases の最新版を確認して、新しいバージョンがあれば知らせる */
object UpdateChecker {
    private const val LATEST_URL = "https://api.github.com/repos/torayuri/keep-to-do/releases/latest"
    private const val PREFS = "update"
    /** ウィジェットからのバックグラウンド確認の間隔 */
    const val WIDGET_INTERVAL_MS = 6L * 60 * 60 * 1000
    /** アプリを開いたときの確認の間隔（短時間に何度も開いたとき用） */
    const val APP_INTERVAL_MS = 5L * 60 * 1000

    data class Release(val versionCode: Long, val tag: String, val apkUrl: String)

    fun currentVersionCode(context: Context): Long =
        context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode

    fun currentVersionName(context: Context): String =
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""

    /** 前回の確認で見つかった、今より新しいバージョン（なければ null） */
    fun available(context: Context): Release? {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val code = p.getLong("code", 0)
        if (code <= currentVersionCode(context)) return null
        return Release(code, p.getString("tag", "") ?: "", p.getString("apk", "") ?: "")
    }

    /** 最新版を確認する（前回から intervalMs 以内なら確認しない）。結果はメインスレッドで返す */
    fun check(
        context: Context,
        intervalMs: Long = APP_INTERVAL_MS,
        force: Boolean = false,
        onResult: (Release?) -> Unit,
    ) {
        val app = context.applicationContext
        val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (!force && now - p.getLong("checkedAt", 0) < intervalMs) {
            onResult(available(app))
            return
        }
        val main = Handler(Looper.getMainLooper())
        Thread {
            val release = runCatching { fetchLatest() }.getOrNull()
            if (release != null) {
                p.edit()
                    .putLong("checkedAt", now)
                    .putLong("code", release.versionCode)
                    .putString("tag", release.tag)
                    .putString("apk", release.apkUrl)
                    .apply()
                TodoWidget.updateAll(app)
            }
            main.post { onResult(available(app)) }
        }.start()
    }

    private fun fetchLatest(): Release? {
        val conn = (URL(LATEST_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 10_000
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        try {
            if (conn.responseCode != 200) return null
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val tag = json.getString("tag_name")
            val code = parseVersionCode(tag) ?: return null
            val assets = json.optJSONArray("assets")
            var apk = json.optString("html_url")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    if (a.optString("name").endsWith(".apk")) {
                        apk = a.getString("browser_download_url")
                        break
                    }
                }
            }
            return Release(code, tag, apk)
        } finally {
            conn.disconnect()
        }
    }

    /** "v1.0.12" → 12（ビルド番号 = versionCode） */
    fun parseVersionCode(tag: String): Long? = Regex("""(\d+)$""").find(tag)?.value?.toLongOrNull()
}
