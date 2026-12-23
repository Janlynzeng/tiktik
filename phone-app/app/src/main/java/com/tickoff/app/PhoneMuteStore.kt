package com.tickoff.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Date

/**
 * 0.4.87：通知上点「不再提醒」后的手机端静音记录。
 *
 * 只表示「今天这条提醒不再在手机端震动/重复提醒」，不改完成状态、
 * 不改习惯设置、不动 ReminderState 和闹钟链，所以手环之后连上时
 * 照样会继续提醒。按日期存，跨天自然失效。
 */
object PhoneMuteStore {

    private const val PREFS = "tickoff"
    private const val KEY = "phone_muted_reminders"

    private data class Entry(
        val habitId: String,
        val slotId: String,
        val date: String,
        val test: Boolean
    )

    fun isMuted(
        context: Context,
        habitId: String,
        slotId: String,
        isTest: Boolean = false,
        date: String = HabitStore.dateKey(Date())
    ): Boolean =
        load(context).any {
            it.habitId == habitId && it.slotId == slotId &&
                it.test == isTest && it.date == date
        }

    fun mute(
        context: Context,
        habitId: String,
        slotId: String,
        isTest: Boolean = false,
        date: String = HabitStore.dateKey(Date())
    ) {
        val today = HabitStore.dateKey(Date())
        val list = load(context).filter { it.date == today }.toMutableList()
        if (list.none {
                it.habitId == habitId && it.slotId == slotId &&
                    it.test == isTest && it.date == date
            }
        ) {
            list.add(Entry(habitId, slotId, date, isTest))
        }
        save(context, list)
    }

    /** 完成 / 稍后 / 删除习惯时清掉，避免之后同一条提醒被误静音。 */
    fun clear(
        context: Context,
        habitId: String,
        slotId: String,
        isTest: Boolean = false
    ) {
        val list = load(context)
        if (list.removeAll {
                it.habitId == habitId && it.slotId == slotId &&
                    it.test == isTest
            }
        ) {
            save(context, list)
        }
    }

    fun clearHabit(context: Context, habitId: String) {
        val list = load(context)
        if (list.removeAll { it.habitId == habitId }) {
            save(context, list)
        }
    }

    private fun load(context: Context): MutableList<Entry> {
        val raw = prefs(context).getString(KEY, null) ?: return mutableListOf()
        val list = mutableListOf<Entry>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val habitId = obj.optString("habitId")
                val slotId = obj.optString("slotId")
                val date = obj.optString("date")
                if (habitId.isNotEmpty() && slotId.isNotEmpty() && date.isNotEmpty()) {
                    list.add(Entry(habitId, slotId, date, obj.optBoolean("test", false)))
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
                    put("date", entry.date)
                    if (entry.test) put("test", true)
                }
            )
        }
        prefs(context).edit().putString(KEY, arr.toString()).apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
