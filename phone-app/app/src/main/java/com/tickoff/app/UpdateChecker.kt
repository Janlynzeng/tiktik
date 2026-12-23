package com.tickoff.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** 0.5.37：GitHub Releases 更新检查与下载。 */
object UpdateChecker {
    private const val REPO = "Janlynzeng/tiktik"
    private const val RELEASES_URL = "https://api.github.com/repos/$REPO/releases?per_page=5"
    private const val USER_AGENT = "tiktik-android"

    data class Asset(
        val name: String,
        val url: String,
        val size: Long
    )

    data class Release(
        val tag: String,
        val version: String,
        val notes: String,
        val htmlUrl: String,
        val phoneAsset: Asset?,
        val bandAsset: Asset?
    )

    /** 同步请求 GitHub Releases API，必须在后台线程调用。 */
    fun fetchLatest(): Release {
        val conn = (URL(RELEASES_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 12000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        try {
            val code = conn.responseCode
            if (code != 200) throw IOException("HTTP $code")
            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val array = JSONArray(text)
            val stableReleases = mutableListOf<JSONObject>()
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                if (obj.optBoolean("draft", false) || obj.optBoolean("prerelease", false)) continue
                stableReleases.add(obj)
            }
            if (stableReleases.isEmpty()) throw IOException("没有可用的发布版本")
            val latest = parseRelease(stableReleases.first())
            if (latest.version.isBlank()) throw IOException("发布版本为空")
            val previous = stableReleases.drop(1).firstOrNull()?.let { parseRelease(it) }
            return latest.copy(
                bandAsset = changedBandAsset(latest.bandAsset, previous?.bandAsset)
            )
        } finally {
            conn.disconnect()
        }
    }

    private fun parseRelease(obj: JSONObject): Release {
        val tag = obj.optString("tag_name", "").trim()
        val version = tag.removePrefix("v").ifBlank {
            obj.optString("name", "").trim().removePrefix("v")
        }
        val assets = mutableListOf<Asset>()
        val arr = obj.optJSONArray("assets")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val a = arr.optJSONObject(i) ?: continue
                val name = a.optString("name", "")
                val url = a.optString("browser_download_url", "")
                if (name.isBlank() || url.isBlank()) continue
                assets.add(Asset(name, url, a.optLong("size", 0L)))
            }
        }
        val phone = assets.firstOrNull {
            it.name.startsWith("tiktik-phone-") && it.name.endsWith(".apk", ignoreCase = true)
        }
        val band = assets.firstOrNull {
            it.name.startsWith("tiktik-band-") && it.name.endsWith(".rpk", ignoreCase = true)
        }
        return Release(
            tag = tag.ifBlank { "v$version" },
            version = version,
            notes = obj.optString("body", "").trim(),
            htmlUrl = obj.optString("html_url", ""),
            phoneAsset = phone,
            bandAsset = band
        )
    }

    /** 手环端本次没有更新时（与上一版 Release 的 rpk 文件名/版本相同）不提供下载。 */
    private fun changedBandAsset(current: Asset?, previous: Asset?): Asset? {
        if (current == null) return null
        if (previous == null) return current
        return if (current.name.equals(previous.name, ignoreCase = true)) null else current
    }

    /** 比较版本号（按数字段，每段缺省为 0），latest > current 返回 true。 */
    fun isNewer(latest: String, current: String): Boolean {
        val a = versionParts(latest)
        val b = versionParts(current)
        val n = maxOf(a.size, b.size)
        for (i in 0 until n) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun versionParts(v: String): List<Int> =
        v.trim().removePrefix("v").split(Regex("[^0-9]+"))
            .filter { it.isNotEmpty() }
            .map { it.toIntOrNull() ?: 0 }

    /** 下载文件到 dest，跟随重定向；onProgress 在主线程之外回调 0..100。 */
    fun download(url: String, dest: File, expectedSize: Long, onProgress: (Int) -> Unit) {
        dest.parentFile?.mkdirs()
        var currentUrl = url
        var redirects = 0
        val conn: HttpURLConnection
        while (true) {
            val c = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 30000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", USER_AGENT)
            }
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location")
                c.disconnect()
                if (loc.isNullOrBlank()) throw IOException("下载地址重定向无效")
                currentUrl = URL(URL(currentUrl), loc).toString()
                if (++redirects > 8) throw IOException("下载重定向次数过多")
                continue
            }
            if (code != 200) {
                c.disconnect()
                throw IOException("HTTP $code")
            }
            conn = c
            break
        }
        try {
            conn.inputStream.use { input ->
                FileOutputStream(dest).use { out ->
                    val buf = ByteArray(32 * 1024)
                    var total = 0L
                    var lastPct = -1
                    val knownSize = if (expectedSize > 0) expectedSize else conn.contentLengthLong
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        total += n
                        val denom = if (knownSize > 0) knownSize else maxOf(total, 1L)
                        val pct = ((total * 100L) / denom).toInt().coerceIn(0, 100)
                        if (pct != lastPct) {
                            lastPct = pct
                            onProgress(pct)
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        onProgress(100)
    }
}
