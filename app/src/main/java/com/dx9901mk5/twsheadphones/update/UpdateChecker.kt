package com.dx9901mk5.twsheadphones.update

import android.content.Context
import com.dx9901mk5.twsheadphones.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** 一筆可更新的版本資訊。 */
data class UpdateInfo(
    val version: String,
    val apkUrl: String,
    val notes: String,
)

/**
 * 從本專案的 GitHub Releases 檢查最新版本並下載 APK。
 * 只讀取公開 Releases API，不需要權杖。
 */
object UpdateChecker {

    /** 檢查是否有比目前版本更新的 Release；沒有則回傳 null。 */
    suspend fun check(): Result<UpdateInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(BuildConfig.GITHUB_API_LATEST).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "kenwood-tw-headphones-app")
                connectTimeout = 10_000
                readTimeout = 10_000
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val tag = json.optString("tag_name").ifEmpty { json.optString("name") }
            val latest = tag.trimStart('v', 'V').trim()

            var apkUrl = ""
            json.optJSONArray("assets")?.let { assets ->
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    if (a.optString("name").endsWith(".apk", ignoreCase = true)) {
                        apkUrl = a.optString("browser_download_url")
                        break
                    }
                }
            }
            val notes = json.optString("body")

            if (latest.isNotEmpty() && apkUrl.isNotEmpty() && isNewer(latest, BuildConfig.VERSION_NAME)) {
                UpdateInfo(latest, apkUrl, notes)
            } else {
                null
            }
        }
    }

    /** 下載 APK 到 App 專屬快取，回傳檔案。 */
    suspend fun download(context: Context, url: String): File = withContext(Dispatchers.IO) {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "kenwood-tw-headphones-app")
            connectTimeout = 15_000
            readTimeout = 60_000
        }
        val dir = File(context.externalCacheDir ?: context.cacheDir, "update").apply { mkdirs() }
        val out = File(dir, "update.apk")
        conn.inputStream.use { input ->
            out.outputStream().use { output -> input.copyTo(output) }
        }
        out
    }

    /** 以點分版號比較；remote 比 local 新則為 true。例如 0.2.0 > 0.1.9。 */
    private fun isNewer(remote: String, local: String): Boolean {
        val r = remote.split('.', '-').mapNotNull { it.toIntOrNull() }
        val l = local.split('.', '-').mapNotNull { it.toIntOrNull() }
        val n = maxOf(r.size, l.size)
        for (i in 0 until n) {
            val rv = r.getOrElse(i) { 0 }
            val lv = l.getOrElse(i) { 0 }
            if (rv != lv) return rv > lv
        }
        return false
    }
}
