package com.tickoff.app

import android.content.Context
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val PREFS = "tickoff"
private const val KEY = "bg_log"
private const val MAX_CHARS = 8000

/** Append a line to the shared background log that MainActivity drains into the on-screen log. */
fun bgLog(context: Context, line: String) {
    // 同时写 logcat，方便用 adb logcat -s Tickoff 直接看真机日志，
    // 不需要用户再把手环 / 手机的运行状态读出来。
    Log.i("Tickoff", line)
    val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    val stamp = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
    val old = prefs.getString(KEY, "") ?: ""
    var next = old + "[$stamp] $line\n"
    if (next.length > MAX_CHARS) next = next.takeLast(MAX_CHARS)
    prefs.edit().putString(KEY, next).apply()
}

/** Read and clear the background log. */
fun drainBgLog(context: Context): String {
    val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    val text = prefs.getString(KEY, "") ?: ""
    if (text.isNotEmpty()) prefs.edit().putString(KEY, "").apply()
    return text
}
