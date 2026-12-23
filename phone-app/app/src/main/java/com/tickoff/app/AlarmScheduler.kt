package com.tickoff.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.Calendar

data class NextTrigger(
    val at: Long,
    val slot: ReminderSlot
)

/**
 * 每个启用的习惯各自排一个精确闹钟；触发后由 ReminderReceiver 通知手环并排下一次。
 * 下一次触发会带 slotId，手环/手机据此区分同一天的不同时段。
 * 稍后提醒按 habitId + slotId 使用独立的 PendingIntent，不会覆盖常规闹钟，
 * 也不会覆盖同习惯其他时段的稍后。
 */
object AlarmScheduler {

    const val ACTION_REMIND = "com.tickoff.app.action.REMIND"
    const val EXTRA_HABIT_ID = "habitId"
    const val EXTRA_SLOT_ID = "slotId"
    const val EXTRA_IS_SNOOZE = "isSnooze"
    const val EXTRA_IS_TEST = "isTest"
    /** 这条稍后闹钟对应的时段属于哪一天（yyyy-MM-dd），用来阻止跨天启动重复链。 */
    const val EXTRA_SLOT_DATE = "slotDate"
    /** 0.4.50：未完成时自动重复提醒的间隔（分钟）。 */
    const val AUTO_REPEAT_MINUTES = 30

    fun rescheduleAll(context: Context) {
        val habits = HabitStore.load(context)
        for (habit in habits) {
            // 只重排常规闹钟，保留正在进行的「稍后」闹钟。
            // rescheduleAll 会在 App 启动、后台服务重建、开机/改时间时
            // 调用；用 cancel() 会把同习惯的 snooze 一起取消。
            cancelRegular(context, habit.id)
            if (habit.enabled) scheduleNext(context, habit)
        }
    }

    fun scheduleNext(context: Context, habit: Habit, from: Long = System.currentTimeMillis()) {
        if (!habit.enabled) return
        val trigger = nextTrigger(habit, from) ?: return
        val pi = pendingIntent(
            context,
            habit.id,
            trigger.slot.id,
            snooze = false,
            triggerAt = trigger.at
        )
        setAlarmClock(context, trigger.at, pi)
    }

    fun scheduleSnooze(
        context: Context,
        habit: Habit,
        slot: ReminderSlot,
        minutes: Int,
        isTest: Boolean = false
    ) {
        val triggerAt = System.currentTimeMillis() + minutes.coerceIn(1, 120) * 60_000L
        scheduleSnoozeAt(context, habit, slot, triggerAt, isTest)
    }

    /**
     * 0.4.47：按绝对时间排稍后闹钟。手环的 snooze 事件带 `until`
     * （它自己本地倒计时的终点），补发/延迟送达时不能再从「收到事件的
     * 时刻」重新加 N 分钟，否则会比手环本地晚几分钟多响一次。
     */
    fun scheduleSnoozeAt(
        context: Context,
        habit: Habit,
        slot: ReminderSlot,
        triggerAt: Long,
        isTest: Boolean = false,
        slotDate: String = HabitStore.dateKey(java.util.Date())
    ) {
        val at = maxOf(triggerAt, System.currentTimeMillis() + 1_000L)
        val pi = pendingIntent(
            context,
            habit.id,
            slot.id,
            snooze = true,
            triggerAt = at,
            isTest = isTest,
            slotDate = slotDate
        )
        setAlarmClock(context, at, pi)
    }

    fun cancel(context: Context, habit: Habit) {
        cancelRegular(context, habit.id)
        cancelAllSnoozes(context, habit)
    }

    fun cancelRegular(context: Context, habitId: String) {
        val am = context.getSystemService(AlarmManager::class.java)
        am.cancel(pendingIntent(context, habitId, "", snooze = false, triggerAt = 0))
    }

    fun cancelSnooze(context: Context, habitId: String, slotId: String) {
        val am = context.getSystemService(AlarmManager::class.java)
        am.cancel(pendingIntent(context, habitId, slotId, snooze = true, triggerAt = 0))
    }

    /** 测试提醒用独立的 PendingIntent，不会覆盖真实稍后闹钟。 */
    fun cancelTestSnooze(context: Context, habitId: String, slotId: String) {
        val am = context.getSystemService(AlarmManager::class.java)
        am.cancel(
            pendingIntent(
                context,
                habitId,
                slotId,
                snooze = true,
                triggerAt = 0,
                isTest = true
            )
        )
    }

    fun cancelAllSnoozes(context: Context, habit: Habit) {
        val am = context.getSystemService(AlarmManager::class.java)
        val slotIds = LinkedHashSet<String>()
        for (day in habit.days) {
            for (slot in HabitStore.slotsForDay(habit, day)) slotIds.add(slot.id)
        }
        for (slotId in slotIds) {
            am.cancel(pendingIntent(context, habit.id, slotId, snooze = true, triggerAt = 0))
            // 测试提醒的闹钟也一并清掉，避免删除/停用后还弹出测试提醒。
            am.cancel(
                pendingIntent(
                    context,
                    habit.id,
                    slotId,
                    snooze = true,
                    triggerAt = 0,
                    isTest = true
                )
            )
        }
        // 0.4.56 及以前每个习惯只有一条稍后闹钟，升级后顺手清掉。
        am.cancel(legacySnoozeIntent(context, habit.id))
    }

    fun nextTrigger(habit: Habit, from: Long): NextTrigger? {
        if (habit.days.isEmpty()) return null
        val cal = Calendar.getInstance()
        for (offset in 0..8) {
            cal.timeInMillis = from
            cal.add(Calendar.DAY_OF_YEAR, offset)
            val dayIndex = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7
            if (!habit.days.contains(dayIndex)) continue
            val slots = HabitStore.slotsForDay(habit, dayIndex)
            for (slot in slots) {
                cal.set(Calendar.HOUR_OF_DAY, slot.hour)
                cal.set(Calendar.MINUTE, slot.minute)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
                if (HabitStore.isSlotSkipped(habit, cal.time, slot.id)) continue
                if (cal.timeInMillis > from + 1000L) {
                    return NextTrigger(cal.timeInMillis, slot)
                }
            }
        }
        return null
    }

    private fun pendingIntent(
        context: Context,
        habitId: String,
        slotId: String,
        snooze: Boolean,
        triggerAt: Long,
        isTest: Boolean = false,
        slotDate: String? = null
    ): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_REMIND
            putExtra(EXTRA_HABIT_ID, habitId)
            putExtra(EXTRA_SLOT_ID, slotId)
            putExtra(EXTRA_IS_SNOOZE, snooze)
            putExtra(EXTRA_IS_TEST, isTest)
            if (triggerAt > 0) putExtra("triggerAt", triggerAt)
            // 只在排稍后/重复时带日期；取消用的 PendingIntent 不比较 extras，
            // 所以这里不影响 cancel。
            if (slotDate != null) putExtra(EXTRA_SLOT_DATE, slotDate)
        }
        val key = when {
            isTest -> "test_${habitId}_$slotId"
            snooze -> "snooze_${habitId}_$slotId"
            else -> habitId
        }
        return PendingIntent.getBroadcast(
            context,
            key.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun legacySnoozeIntent(context: Context, habitId: String): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_REMIND
            putExtra(EXTRA_HABIT_ID, habitId)
            putExtra(EXTRA_IS_SNOOZE, true)
        }
        return PendingIntent.getBroadcast(
            context,
            "snooze_$habitId".hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun setAlarmClock(context: Context, triggerAt: Long, pi: PendingIntent) {
        val alarmManager = context.getSystemService(AlarmManager::class.java)
        val showIntent = PendingIntent.getActivity(
            context,
            9000,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            alarmManager.setAlarmClock(
                AlarmManager.AlarmClockInfo(triggerAt, showIntent),
                pi
            )
        } catch (e: SecurityException) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
        }
    }
}
