package com.tickoff.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import com.xiaomi.xms.wearable.Wearable
import java.util.Date
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 到点后：手机本地通知 + 直接拉起手环 Tickoff。
 * 正常路径不再先发穿戴通知；只有拉起失败或迟迟没有回调时，
 * 才补发穿戴通知兜底。
 * 手环的入口页已经改成提醒页，所以拉起应用就会直接看到当前时段。
 */
class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val appContext = context.applicationContext
        val habitId = intent.getStringExtra(AlarmScheduler.EXTRA_HABIT_ID)
        val rawSlotId = intent.getStringExtra(AlarmScheduler.EXTRA_SLOT_ID) ?: ""
        val isSnooze = intent.getBooleanExtra(AlarmScheduler.EXTRA_IS_SNOOZE, false)
        val isTest = intent.getBooleanExtra(AlarmScheduler.EXTRA_IS_TEST, false)

        if (habitId == null) {
            pending.finish()
            return
        }
        val habit = HabitStore.get(appContext, habitId)
        if (habit == null || !habit.enabled) {
            bgLog(appContext, "到点但习惯不存在或已关闭: $habitId")
            pending.finish()
            return
        }
        val scheduledAt = intent.getLongExtra("triggerAt", System.currentTimeMillis())
        val rescheduleFrom = maxOf(System.currentTimeMillis(), scheduledAt) + 1000L
        val slot = resolveSlot(habit, rawSlotId, scheduledAt)
        if (slot == null) {
            bgLog(appContext, "到点但找不到对应时段，跳过: ${habit.name} slot=$rawSlotId")
            if (!isSnooze && !isTest) AlarmScheduler.scheduleNext(appContext, habit, rescheduleFrom)
            pending.finish()
            return
        }
        // 这条闹钟已经消费掉，清掉旧的稍后记录；后面如果仍未完成会重新写入。
        if (!isTest) SnoozeStore.removeSlot(appContext, habit.id, slot.id)
        // 测试提醒用来验证「到点 -> 手机通知 -> 拉起手环」整条链路，
        // 必须无视今天的完成状态，否则完成过一次真实提醒后就再也测不出来。
        if (!isTest && HabitStore.isDoneToday(appContext, habit)) {
            bgLog(appContext, "到点但今天已完成，跳过: ${habit.name}")
            if (!isSnooze) {
                AlarmScheduler.scheduleNext(appContext, habit, rescheduleFrom)
            }
            pending.finish()
            return
        }
        if (!isTest && HabitStore.isSlotDone(habit, Date(), slot.id)) {
            bgLog(appContext, "到点但这个时段已完成，跳过: ${habit.name} ${slot.hour}:${slot.minute}")
            if (!isSnooze) {
                AlarmScheduler.scheduleNext(appContext, habit, rescheduleFrom)
            }
            pending.finish()
            return
        }

        if (!isTest && HabitStore.isSlotSkipped(habit, Date(), slot.id)) {
            bgLog(appContext, "到点但这个时段已跳过，跳过: ${habit.name} ${slot.hour}:${slot.minute}")
            if (!isSnooze) {
                AlarmScheduler.scheduleNext(appContext, habit, rescheduleFrom)
            }
            pending.finish()
            return
        }

        // 追加/更新，不覆盖：同一习惯其他时段的提醒必须保留。
        ReminderState.upsert(appContext, habit, slot, isSnooze, isTest)
        val time = HabitStore.formatTime(slot.hour, slot.minute)
        bgLog(
            appContext,
            "到点${if (isTest) "（测试）" else ""}: ${habit.name} $time" +
                if (isSnooze) "（稍后提醒）" else ""
        )
        // 手环可能已经在后台运行，launchWearApp 不一定会触发 onShow；
        // 通过后台服务再推一次配置，让手环立刻拿到新的 pendingReminder。
        try {
            TickoffService.requestSendConfig(appContext)
        } catch (e: Throwable) {
            bgLog(appContext, "请求后台推送配置失败: ${e.message}")
        }
        Notifications.showReminderOrVibrate(appContext, habit, slot, isSnooze, isTest)

        // 先排下一次，避免发送手环失败导致后面的时段不再提醒。
        // 测试提醒是一次性的，绝不能顺带排真实下一条。
        if (!isSnooze && !isTest) {
            AlarmScheduler.scheduleNext(appContext, habit, rescheduleFrom)
        }

        // 0.4.50：没完成就自动重复，直到完成 / 停用 / 当天 24:00。
        // 复用稍后闹钟槽：用户在手环点稍后（含进阶 60 分钟）会用同一个
        // PendingIntent 覆盖掉这条，不会出现两条闹钟同时响。
        if (!isTest) {
            val nowMs = System.currentTimeMillis()
            val todayKey = HabitStore.dateKey(Date())
            // 跨天触发（例如 23:50 点稍后 60 分钟）不再启动新的重复链。
            val slotDate = intent.getStringExtra(AlarmScheduler.EXTRA_SLOT_DATE) ?: todayKey
            val nextAt = nowMs + AlarmScheduler.AUTO_REPEAT_MINUTES * 60_000L
            if (slotDate == todayKey && HabitStore.dateKey(Date(nextAt)) == todayKey) {
                AlarmScheduler.scheduleSnoozeAt(appContext, habit, slot, nextAt)
                SnoozeStore.set(appContext, habit.id, slot.id, nextAt, slotDate)
                bgLog(
                    appContext,
                    "未完成，已安排 ${AlarmScheduler.AUTO_REPEAT_MINUTES} 分钟后重复提醒: " +
                        "${habit.name} $time"
                )
            }
        }

        sendToBand(appContext, habit, slot, pending)
    }

    private fun resolveSlot(habit: Habit, rawSlotId: String, scheduledAt: Long): ReminderSlot? {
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
        // 旧版闹钟没有 slotId：优先取今天还没完成的时段。
        val today = HabitStore.nextIncompleteSlotToday(habit)
        if (today != null) return today
        // 跨天稍后兜底：按闹钟触发时间找最接近的时段。
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = scheduledAt
        val minuteOfDay = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 +
            cal.get(java.util.Calendar.MINUTE)
        return HabitStore.slotsForDate(habit, Date())
            .minByOrNull { Math.abs(it.hour * 60 + it.minute - minuteOfDay) }
            ?: HabitStore.slotsForDay(habit, habit.days.firstOrNull() ?: 0).firstOrNull()
    }

    private fun sendToBand(
        context: Context,
        habit: Habit,
        slot: ReminderSlot,
        pending: BroadcastReceiver.PendingResult
    ) {
        val finished = AtomicBoolean(false)
        val handler = Handler(Looper.getMainLooper())
        val time = HabitStore.formatTime(slot.hour, slot.minute)

        fun finish() {
            if (finished.compareAndSet(false, true)) {
                handler.removeCallbacksAndMessages(null)
                pending.finish()
            }
        }

        // 无论卡在 connectedNodes、launchWearApp 还是兜底通知，9 秒后
        // 都强制收尾，避免广播一直挂着。
        handler.postDelayed({
            if (!finished.get()) {
                bgLog(context, "到点处理超时，结束本次广播")
                finish()
            }
        }, 9000)

        try {
            val nodeApi = Wearable.getNodeApi(context)
            val notifyApi = Wearable.getNotifyApi(context)
            nodeApi.connectedNodes
                .addOnSuccessListener { nodes ->
                    val node = nodes.firstOrNull()
                    if (node == null) {
                        bgLog(context, "到点: 未找到手环，只发了手机通知")
                        finish()
                        return@addOnSuccessListener
                    }
                    bgLog(context, "到点: 手环 ${node.name}")

                    val launchSucceeded = AtomicBoolean(false)
                    val fallbackSent = AtomicBoolean(false)

                    fun sendWearFallback(reason: String) {
                        if (launchSucceeded.get() ||
                            !fallbackSent.compareAndSet(false, true)
                        ) {
                            return
                        }
                        bgLog(context, "拉起手环未确认，补发穿戴通知: $reason")
                        try {
                            notifyApi.sendNotify(
                                node.id,
                                habit.name,
                                "$time 该完成「${habit.name}」了"
                            )
                                .addOnSuccessListener {
                                    bgLog(context, "兜底穿戴通知已发送")
                                    finish()
                                }
                                .addOnFailureListener { e ->
                                    bgLog(context, "兜底穿戴通知失败: ${e.message}")
                                    finish()
                                }
                        } catch (e: Throwable) {
                            bgLog(context, "兜底穿戴通知异常: ${e.message}")
                            finish()
                        }
                    }

                    fun scheduleFallback(reason: String, delayMs: Long) {
                        // 失败回调和「5 秒无回调」可能各排一个定时器；
                        // 谁先到谁发，sendWearFallback 内部保证只发一次。
                        handler.postDelayed({
                            if (!launchSucceeded.get()) sendWearFallback(reason)
                        }, delayMs)
                    }

                    // 正常路径只拉起应用，不再先发穿戴通知：通知会挡在
                    // 应用前面，还会顶掉应用自己的震动。只有拉起失败或
                    // 迟迟没有回调时，才补发通知兜底。
                    try {
                        nodeApi.launchWearApp(node.id, "pages/focus")
                            .addOnSuccessListener {
                                launchSucceeded.set(true)
                                // 记一笔：这条 pending 已经送到手环了，重连时
                                // 不用再自动拉起一次（0.4.46）。
                                TickoffService.markPendingLaunched(context)
                                bgLog(context, "已拉起手环 tiktik")
                                // 冷启动时页面还没绑定 onmessage，拉起前那次
                                // 配置很可能丢。拉起成功后由后台服务再补推
                                // 几次，覆盖页面初始化和首帧的时间。
                                TickoffService.requestSendConfig(context, 1000L)
                                TickoffService.requestSendConfig(context, 3000L)
                                TickoffService.requestSendConfig(context, 6000L)
                                finish()
                            }
                            .addOnFailureListener { e ->
                                bgLog(context, "拉起手环失败: ${e.message}")
                                scheduleFallback(e.message ?: "launchWearApp 失败", 3000)
                            }
                    } catch (e: Throwable) {
                        bgLog(context, "拉起手环异常: ${e.message}")
                        scheduleFallback(e.message ?: "launchWearApp 异常", 3000)
                    }

                    // launchWearApp 的成功回调理论上会先到；如果 5 秒内
                    // 没有任何回调，也按失败处理，避免手环这次完全没提示。
                    scheduleFallback("5 秒内没有拉起回调", 5000)
                }
                .addOnFailureListener { e ->
                    bgLog(context, "获取手环失败: ${e.message}")
                    finish()
                }
        } catch (e: Throwable) {
            bgLog(context, "到点处理异常: ${e.message}")
            finish()
        }
    }
}
