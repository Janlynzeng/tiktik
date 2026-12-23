package com.tickoff.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.util.Date

/**
 * 0.4.87：悬浮横幅/锁屏卡片上「已完成 / 稍后 / 不再提醒」三个按钮的接收器。
 *
 * - 已完成：和手环上报 done 走同一套逻辑，标记当天这个时段完成并清理提醒链。
 * - 稍后：按悬浮横幅滑块选的分钟数（未带时兜底 10 分钟）排稍后闹钟，清掉当前通知。
 * - 不再提醒：只在手机端静音今天这条提醒（不再震动/不再重复发通知），
 *   通知保留在通知栏，pending 与手环提醒不动，手环连上后照常提醒。
 */
class ReminderActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        // 任何按钮操作 / 划掉通知都停掉当前提醒震动。
        Notifications.stopReminderVibration(appContext)
        val habitId = intent.getStringExtra(EXTRA_HABIT_ID) ?: return
        val slotId = intent.getStringExtra(EXTRA_SLOT_ID) ?: ""
        val isTest = intent.getBooleanExtra(EXTRA_IS_TEST, false)
        val minutesOverride = intent.getIntExtra(EXTRA_MINUTES, 0)
        if (intent.action == ACTION_DISMISSED) {
            ReminderBanner.hide(appContext, habitId, slotId, isTest)
            return
        }
        val date = intent.getStringExtra(EXTRA_DATE) ?: HabitStore.dateKey(Date())
        val habit = HabitStore.get(appContext, habitId)
        if (habit == null) {
            Notifications.cancelReminder(appContext, habitId, slotId)
            Notifications.cancelTestReminder(appContext, habitId, slotId)
            ReminderBanner.hide(appContext, habitId, slotId, isTest)
            bgLog(appContext, "通知按钮找不到习惯: $habitId")
            return
        }
        when (intent.action) {
            ACTION_DONE -> handleDone(appContext, habit, slotId, isTest, date)
            ACTION_SNOOZE -> handleSnooze(appContext, habit, slotId, isTest, minutesOverride)
            ACTION_MUTE -> handleMute(appContext, habit, slotId, isTest)
            else -> return
        }
        // 点按钮后对应悬浮横幅/锁屏卡片一律收起；「不再提醒」通知仍保留在通知栏。
        ReminderBanner.hide(appContext, habitId, slotId, isTest)
    }

    private fun handleDone(
        context: Context,
        habit: Habit,
        slotId: String,
        isTest: Boolean,
        date: String
    ) {
        PhoneMuteStore.clear(context, habit.id, slotId, isTest)
        if (isTest) {
            if (slotId.isBlank()) {
                ReminderState.remove(context, habit.id)
            } else {
                ReminderState.removeSlot(context, habit.id, slotId)
                AlarmScheduler.cancelTestSnooze(context, habit.id, slotId)
                Notifications.cancelTestReminder(context, habit.id, slotId)
            }
            bgLog(context, "测试提醒已完成（通知按钮，不写真实状态）: ${habit.name}")
            requestSync(context)
            return
        }
        val updated = HabitStore.markSlotDone(context, habit.id, slotId, date)
        if (slotId.isBlank()) {
            SnoozeStore.removeHabit(context, habit.id)
        } else {
            SnoozeStore.removeSlot(context, habit.id, slotId)
        }
        if (updated == null) {
            bgLog(context, "通知完成找不到习惯: ${habit.id}")
        } else if (slotId.isBlank()) {
            ReminderState.remove(context, habit.id)
            AlarmScheduler.cancelAllSnoozes(context, updated)
            Notifications.cancelHabitReminders(context, updated)
        } else if (HabitStore.isDoneToday(context, updated)) {
            ReminderState.remove(context, habit.id)
            AlarmScheduler.cancelAllSnoozes(context, updated)
            Notifications.cancelHabitReminders(context, updated)
        } else {
            ReminderState.removeTriggeredBefore(
                context,
                habit.id,
                slotId,
                System.currentTimeMillis()
            )
            AlarmScheduler.cancelSnooze(context, habit.id, slotId)
            Notifications.cancelReminder(context, habit.id, slotId)
        }
        bgLog(context, "通知完成: ${habit.name} slot=$slotId")
        requestSync(context)
    }

    private fun handleSnooze(
        context: Context,
        habit: Habit,
        rawSlotId: String,
        isTest: Boolean,
        minutesOverride: Int = 0
    ) {
        val slot = resolveSlot(habit, rawSlotId)
        if (slot == null) {
            bgLog(context, "通知稍后找不到时段: ${habit.name} slot=$rawSlotId")
            Notifications.cancelReminder(context, habit.id, rawSlotId)
            Notifications.cancelTestReminder(context, habit.id, rawSlotId)
            return
        }
        // 0.4.92：悬浮横幅滑块里选好的分钟数优先；没带时兜底 10 分钟。
        val minutes = if (minutesOverride > 0) {
            minutesOverride.coerceIn(1, 120)
        } else {
            DEFAULT_SNOOZE_MINUTES
        }
        PhoneMuteStore.clear(context, habit.id, slot.id, isTest)
        if (isTest) {
            AlarmScheduler.scheduleSnooze(context, habit, slot, minutes, isTest = true)
            ReminderState.removeSlot(context, habit.id, slot.id)
            Notifications.cancelTestReminder(context, habit.id, slot.id)
            bgLog(context, "通知测试稍后: ${habit.name} +$minutes 分钟")
            requestSync(context)
            return
        }
        val now = System.currentTimeMillis()
        val triggerAt = now + minutes * 60_000L
        AlarmScheduler.scheduleSnoozeAt(context, habit, slot, triggerAt)
        SnoozeStore.set(
            context,
            habit.id,
            slot.id,
            triggerAt,
            HabitStore.dateKey(Date())
        )
        ReminderState.removeTriggeredBefore(context, habit.id, slot.id, now)
        Notifications.cancelReminder(context, habit.id, slot.id)
        val time = HabitStore.formatTime(slot.hour, slot.minute)
        bgLog(context, "通知稍后: ${habit.name} $time +$minutes 分钟")
        requestSync(context)
    }

    private fun handleMute(
        context: Context,
        habit: Habit,
        slotId: String,
        isTest: Boolean
    ) {
        PhoneMuteStore.mute(context, habit.id, slotId, isTest)
        // 通知、pending、自动重复链和手环提醒都不动：
        // 只在手机端停掉今天这条提醒的震动和重复通知。
        bgLog(context, "通知不再提醒（仅静音手机震动）: ${habit.name} slot=$slotId")
    }

    private fun resolveSlot(habit: Habit, rawSlotId: String): ReminderSlot? {
        if (rawSlotId.isNotBlank()) {
            for (slot in HabitStore.slotsForDate(habit, Date())) {
                if (slot.id == rawSlotId) return slot
            }
            for (day in habit.days) {
                for (slot in HabitStore.slotsForDay(habit, day)) {
                    if (slot.id == rawSlotId) return slot
                }
            }
        }
        return HabitStore.nextIncompleteSlotToday(habit)
    }

    private fun requestSync(context: Context) {
        try {
            TickoffService.requestSendConfig(context)
        } catch (e: Throwable) {
            bgLog(context, "通知按钮请求后台推送配置失败: ${e.message}")
        }
    }

    companion object {
        const val ACTION_DONE = "com.tickoff.app.action.NOTIF_DONE"
        const val ACTION_SNOOZE = "com.tickoff.app.action.NOTIF_SNOOZE"
        const val ACTION_MUTE = "com.tickoff.app.action.NOTIF_MUTE"
        const val ACTION_DISMISSED = "com.tickoff.app.action.NOTIF_DISMISSED"
        const val EXTRA_HABIT_ID = "habitId"
        const val EXTRA_SLOT_ID = "slotId"
        const val EXTRA_IS_TEST = "isTest"
        const val EXTRA_DATE = "date"
        const val EXTRA_MINUTES = "minutes"
        private const val DEFAULT_SNOOZE_MINUTES = 10
    }
}
