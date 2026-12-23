package com.tickoff.app

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * 匿名安装统计：每个安装只在首次成功上报一次。
 *
 * - 只发送随机 UUID、版本名、versionCode，不含任何可识别个人信息。
 * - 失败静默、不阻塞启动；下次启动重试，成功一次后永不再发。
 * - 卸载重装会生成新 UUID，与新安装同等对待（与主流商店口径一致）。
 */
object InstallReporter {
    private const val PREFS = "install_report"
    private const val KEY_ID = "install_id"
    private const val KEY_REPORTED = "reported"

    // 部署完云开发后替换成 <环境默认域名>/report。
    // 仍是占位值时不发任何请求。
    private const val ENDPOINT = "https://REPLACE-ME.service.tcloudbase.com/report"
    private const val APP_TOKEN = "97be459815f3df7fcf65bec558b72f5c"

    @Volatile
    private var inFlight = false

    fun reportAsync(context: Context) {
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_REPORTED, false)) return
        if (ENDPOINT.contains("REPLACE-ME")) return
        if (inFlight) return
        inFlight = true
        Thread({
            try {
                report(appContext)
            } finally {
                inFlight = false
            }
        }, "install-report").start()
    }

    private fun report(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_REPORTED, false)) return

        val installId = prefs.getString(KEY_ID, null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString(KEY_ID, it).apply()
        }
        val (versionName, versionCode) = versionInfo(context)
        val payload = JSONObject()
            .put("token", APP_TOKEN)
            .put("id", installId)
            .put("version", versionName)
            .put("vcode", versionCode)
            .toString()

        var conn: HttpURLConnection? = null
        try {
            conn = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 5000
                readTimeout = 5000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code in 200..299) {
                prefs.edit().putBoolean(KEY_REPORTED, true).apply()
                bgLog(context, "安装统计已上报")
            } else {
                bgLog(context, "安装统计上报失败（HTTP $code），下次启动再试")
            }
        } catch (e: Exception) {
            bgLog(context, "安装统计上报失败（${e.javaClass.simpleName}），下次启动再试")
        } finally {
            conn?.disconnect()
        }
    }

    private fun versionInfo(context: Context): Pair<String, Long> {
        val pm = context.packageManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val info = pm.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(0)
            )
            (info.versionName ?: "") to info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            val info = pm.getPackageInfo(context.packageName, 0)
            @Suppress("DEPRECATION")
            (info.versionName ?: "") to info.versionCode.toLong()
        }
    }
}
