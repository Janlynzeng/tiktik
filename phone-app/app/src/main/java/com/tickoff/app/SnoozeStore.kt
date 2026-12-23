package com.tickoff.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 0.4.50：手机侧「稍后 / 未完成自动重复」的下一次触发时刻。
 *
 * 只用于常驻通知展示「下一条：…（稍后）」。手环的 pending 在用户点稍后时
 * 必须清掉（否则会被当成新提醒重新弹出来），所以这个时刻不能塞进
 * ReminderState，单独存一份轻量记录。
 */
object SnoozeStore {

    /**
     * slotDate 是这条稍后所属「时段」的日期（yyyy-MM-dd），不是 at 的日期。
     * 0.4.53 起必填；旧版本写入的记录没有这个字段，读出来是空串，
     * 由 TickoffService 清理掉，绝不能当成今天的记录复活。
     */
    data class Entry(
        val habitId: String,
        val slotId: String,
        val at: Long,
        val slotDate: String
    )

    private const val PREFS = "tickoff"
    private const val KEY = "snooze_until"

    fun set(context: Context, habitId: String, slotId: String, at: Long, slotDate: String) {
        val list = load(context)
        list.removeAll { it.habitId == habitId && it.slotId == slotId }
        list.add(Entry(habitId, slotId, at, slotDate))
        save(context, list)
    }

    fun removeSlot(context: Context, habitId: String, slotId: String) {
        val list = load(context)
        if (list.removeAll { it.habitId == habitId && it.slotId == slotId }) {
            save(context, list)
        }
    }

    fun removeHabit(context: Context, habitId: String) {
        val list = load(context)
        if (list.removeAll { it.habitId == habitId }) {
            save(context, list)
        }
    }

    fun load(context: Context): MutableList<Entry> {
        val raw = prefs(context).getString(KEY, null) ?: return mutableListOf()
        val list = mutableListOf<Entry>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val habitId = obj.optString("habitId")
                val slotId = obj.optString("slotId")
                val at = obj.optLong("at", 0L)
                // 旧记录没有 slotDate，保留空串交给上层清理。
                val slotDate = obj.optString("slotDate")
                if (habitId.isNotEmpty() && slotId.isNotEmpty() && at > 0L) {
                    list.add(Entry(habitId, slotId, at, slotDate))
                }
            }
        } catch (e: Exception) {
            // 数据损坏时按空处理，不影响提醒本身。
        }
        return list
    }

    private fun save(context: Context, list: List<Entry>) {
        val arr = JSONArray()
        for (entry in list) {
            arr.put(
                JSONObject().apply {
                    put("habitId", entry.habitId)
                    put("slotId", entry.slotId)
                    put("at", entry.at)
                    put("slotDate", entry.slotDate)
                }
            )
        }
        prefs(context).edit().putString(KEY, arr.toString()).apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
