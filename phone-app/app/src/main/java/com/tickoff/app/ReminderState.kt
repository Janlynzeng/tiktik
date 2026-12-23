package com.tickoff.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Date

/**
 * 当前正在提醒的时段。0.4.57 起每个元素带 slotId：
 * 同一个习惯的 08:00 和 12:00 可以同时存在 pending，
 * 完成/稍后其中一个不能把另一个一起清掉。
 *
 * 存储结构：JSON 数组，每个元素带 habitId / slotId / triggerAt。
 * 旧的单条 key（pending_reminder）会在第一次读取时迁移。
 */
object ReminderState {

    private const val PREFS = "tickoff"
    private const val KEY = "pending_reminders"
    private const val LEGACY_KEY = "pending_reminder"

    fun upsert(
        context: Context,
        habit: Habit,
        slot: ReminderSlot,
        isSnooze: Boolean,
        isTest: Boolean = false
    ) {
        val list = load(context)
        list.removeAll {
            it.optString("habitId") == habit.id &&
                (it.optString("slotId") == slot.id || it.optString("slotId").isBlank())
        }
        list.add(
            JSONObject().apply {
                put("habitId", habit.id)
                put("slotId", slot.id)
                put("name", habit.name)
                put("hour", slot.hour)
                put("minute", slot.minute)
                put("slotHour", slot.hour)
                put("slotMinute", slot.minute)
                put("slotTime", HabitStore.formatTime(slot.hour, slot.minute))
                put("isSnooze", isSnooze)
                // 测试提醒只验证链路：手环/手机都不能把它当成真实完成来写状态。
                if (isTest) put("test", true)
                put("date", HabitStore.dateKey(Date()))
                put("triggerAt", System.currentTimeMillis())
            }
        )
        save(context, list)
    }

    fun load(context: Context): MutableList<JSONObject> {
        val prefs = prefs(context)
        val raw = prefs.getString(KEY, null)
        val list = mutableListOf<JSONObject>()
        if (raw != null) {
            try {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    list.add(arr.getJSONObject(i))
                }
            } catch (e: Exception) {
                // Corrupt storage: treat as empty.
            }
        } else {
            // 0.4.7 及以前只有一个 pending_reminder 对象，迁移一次。
            val legacy = prefs.getString(LEGACY_KEY, null)
            if (legacy != null) {
                try {
                    list.add(JSONObject(legacy))
                } catch (e: Exception) {
                    // Ignore corrupt legacy value.
                }
            }
        }
        return list
    }

    fun getNewest(context: Context): JSONObject? =
        load(context).maxByOrNull { it.optLong("triggerAt", 0L) }

    /** 删除习惯时清掉它的所有 pending。 */
    fun remove(context: Context, habitId: String) {
        val list = load(context)
        val before = list.size
        list.removeAll { it.optString("habitId") == habitId }
        if (list.size != before) save(context, list)
    }

    fun removeSlot(context: Context, habitId: String, slotId: String) {
        val list = load(context)
        val before = list.size
        list.removeAll {
            it.optString("habitId") == habitId &&
                it.optString("slotId") == slotId
        }
        if (list.size != before) save(context, list)
    }

    /**
     * done / snooze 事件只清「事件发生时已经存在」的那条 pending。
     * 延迟补发的旧事件不能把之后重新触发的同一时段清掉。
     * slotId 为空表示旧手环事件，按习惯清理所有时段。
     */
    fun removeTriggeredBefore(
        context: Context,
        habitId: String,
        slotId: String,
        cutoff: Long
    ) {
        val list = load(context)
        val before = list.size
        // 手环和手机的时钟可能有几秒偏差，给一点余量，避免 done 事件
        // 清不掉刚刚触发的那条 pending。
        val effectiveCutoff =
            (if (cutoff > 0L) cutoff else System.currentTimeMillis()) + 5_000L
        list.removeAll {
            if (it.optString("habitId") != habitId) return@removeAll false
            val sameSlot = slotId.isBlank() ||
                it.optString("slotId") == slotId ||
                it.optString("slotId").isBlank()
            sameSlot && it.optLong("triggerAt", 0L) <= effectiveCutoff
        }
        if (list.size != before) save(context, list)
    }

    fun save(context: Context, list: List<JSONObject>) {
        val arr = JSONArray()
        for (item in list) arr.put(item)
        prefs(context).edit()
            .putString(KEY, arr.toString())
            .remove(LEGACY_KEY)
            .apply()
    }

    fun clear(context: Context) {
        prefs(context).edit()
            .remove(KEY)
            .remove(LEGACY_KEY)
            .apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
