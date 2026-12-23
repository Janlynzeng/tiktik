package com.tickoff.app

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.xiaomi.xms.wearable.Wearable
import java.util.Date
import java.util.concurrent.atomic.AtomicBoolean

object Notifications {

    // 0.4.87：通道震动必须关掉——通道设置创建后代码改不了，而震动现在
    // 要按「手环是否连接」条件触发，改由 vibrateReminder() 用 Vibrator 控制。
    // 换新通道 ID 才能让老用户也拿到关闭通道震动的配置。
    const val CHANNEL_REMINDER = "tickoff_reminders_v2"
    // 0.4.93：悬浮横幅已显示时，通知只留在通知栏，不再弹系统横幅（避免重叠）。
    const val CHANNEL_REMINDER_QUIET = "tickoff_reminders_quiet"
    private const val OLD_CHANNEL_REMINDER = "tickoff_reminders"
    const val CHANNEL_SERVICE = "tickoff_service"
    const val SERVICE_NOTIFICATION_ID = 100

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        val reminder = NotificationChannel(
            CHANNEL_REMINDER,
            "习惯提醒",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "到点提醒你完成习惯"
            enableVibration(false)
        }
        val quiet = NotificationChannel(
            CHANNEL_REMINDER_QUIET,
            "习惯提醒（通知栏）",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "在通知栏显示提醒，不弹出顶部横幅"
            setSound(null, null)
            enableVibration(false)
        }
        val service = NotificationChannel(
            CHANNEL_SERVICE,
            "后台守护",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "保持与手环的连接，接收已完成/稍后事件"
        }
        manager.createNotificationChannel(reminder)
        manager.createNotificationChannel(quiet)
        manager.createNotificationChannel(service)
        // 旧提醒通道已不再使用，删掉避免设置里出现两个同名通道。
        try {
            manager.deleteNotificationChannel(OLD_CHANNEL_REMINDER)
        } catch (e: Throwable) {
            // 忽略清理失败
        }
    }

    private fun getVibrator(context: Context): Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(VibratorManager::class.java)
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)
        }

    /**
     * 0.4.88：手环未连接时持续循环震动，节奏跟随设置页的「震动模式」，
     * 和手环端 store.js 的 VIBRATE_PATTERNS 对齐：
     * - 强：一直连续震
     * - 轻柔：震 200 → 停 200 → 震 200 → 停 1000，循环
     * - 间歇：震 250 → 停 3000，循环
     * 直到用户点按钮 / 划掉通知 / 手环端处理，由 stopReminderVibration() 停掉。
     */
    fun vibrateReminder(context: Context) {
        try {
            val vibrator = getVibrator(context) ?: return
            if (!vibrator.hasVibrator()) return
            val mode = SettingsStore.load(context).vibrateMode
            val pattern = when (mode) {
                SettingsStore.VIBRATE_MODE_GENTLE -> longArrayOf(0, 200, 200, 200, 1000)
                SettingsStore.VIBRATE_MODE_PULSE -> longArrayOf(0, 250, 3000)
                else -> longArrayOf(0, 1000)
            }
            vibrator.cancel()
            vibrator.vibrate(VibrationEffect.createWaveform(pattern, 1))
        } catch (e: Throwable) {
            // 没有震动马达或系统限制时忽略，通知仍然显示。
        }
    }

    /** 停止当前提醒震动（按钮处理、划掉通知、手环完成/稍后时调用）。 */
    fun stopReminderVibration(context: Context) {
        try {
            getVibrator(context)?.cancel()
        } catch (e: Throwable) {
            // 忽略
        }
    }

    fun reminderId(habitId: String, slotId: String): Int =
        (habitId + "#" + slotId).hashCode()

    /** 测试提醒用独立 id，避免覆盖同一时段的真实提醒通知。 */
    fun testReminderId(habitId: String, slotId: String): Int =
        (habitId + "#" + slotId + "#test").hashCode()

    /**
     * 到点提醒入口：
     * - 今天这条已在通知上点过「不再提醒」→ 跳过手机端通知更新与震动
     *   （原通知仍留在通知栏；手环提醒由 ReminderReceiver 照常处理）。
     * - 通知始终静默留在通知栏，任何情况都不弹系统横幅通知。
     * - 手环未连接（或后台守护没在跑）→ 按设置显示常驻悬浮横幅，
     *   并按设置开启手机震动；锁屏/息屏时用全屏通知亮屏弹出。
     * - 手环已连接 → 只保留通知栏通知，由手环负责提醒。
     */
    fun showReminderOrVibrate(
        context: Context,
        habit: Habit,
        slot: ReminderSlot,
        isSnooze: Boolean,
        isTest: Boolean = false
    ) {
        val appContext = context.applicationContext
        if (PhoneMuteStore.isMuted(appContext, habit.id, slot.id, isTest)) {
            return
        }
        // 锁屏/息屏且开启了悬浮横幅时，先等在线状态判断再发通知，
        // 避免先发普通通知再更新成全屏亮屏通知。
        val deferNotification = shouldWakeForLockScreen(appContext) &&
            SettingsStore.load(appContext).offlineBannerEnabled
        if (!deferNotification) {
            showReminderNotification(
                appContext,
                habit,
                slot,
                isSnooze,
                isTest,
                fullScreen = false
            )
        }
        val handler = Handler(Looper.getMainLooper())
        val decided = AtomicBoolean(false)
        fun decide(connected: Boolean) {
            if (!decided.compareAndSet(false, true)) return
            // 查询期间用户可能已经点了「不再提醒 / 已完成」。
            if (PhoneMuteStore.isMuted(appContext, habit.id, slot.id, isTest)) return
            if (!connected && !isTest) {
                val fresh = HabitStore.get(appContext, habit.id)
                val skip = fresh == null ||
                    !fresh.enabled ||
                    HabitStore.isDoneToday(appContext, fresh) ||
                    HabitStore.isSlotDone(fresh, Date(), slot.id) ||
                    HabitStore.isSlotSkipped(fresh, Date(), slot.id)
                if (skip) {
                    if (deferNotification) {
                        showReminderNotification(
                            appContext,
                            habit,
                            slot,
                            isSnooze,
                            isTest,
                            fullScreen = false
                        )
                    }
                    return
                }
            }
            val settings = SettingsStore.load(appContext)
            var fullScreen = false
            // 0.4.95：悬浮横幅只在手环离线时出现，默认开启、可在设置里关闭。
            if (!connected && settings.offlineBannerEnabled) {
                ReminderBanner.show(appContext, habit, slot, isSnooze, isTest)
                fullScreen = shouldWakeForLockScreen(appContext) &&
                    canUseFullScreenIntent(appContext)
            }
            if (deferNotification) {
                showReminderNotification(
                    appContext,
                    habit,
                    slot,
                    isSnooze,
                    isTest,
                    fullScreen = fullScreen
                )
            }
            if (!connected && settings.offlineVibrateEnabled) {
                // 0.4.95：离线震动单独开关，默认开启。
                vibrateReminder(appContext)
            }
        }
        // 0.4.89：到点决定震动/悬浮横幅前实时查一次手环节点，不只信可能过期的后台状态。
        // SDK 1.5 秒不回调时退回后台状态判断。
        val fallback = Runnable {
            decide(TickoffService.running && TickoffService.connected)
        }
        handler.postDelayed(fallback, 1500L)
        try {
            Wearable.getNodeApi(appContext).connectedNodes
                .addOnSuccessListener { nodes ->
                    handler.removeCallbacks(fallback)
                    decide(!nodes.isNullOrEmpty())
                }
                .addOnFailureListener {
                    handler.removeCallbacks(fallback)
                    decide(!(TickoffService.running && TickoffService.connected))
                }
        } catch (e: Throwable) {
            handler.removeCallbacks(fallback)
            decide(!(TickoffService.running && TickoffService.connected))
        }
    }

    private fun showReminderNotification(
        context: Context,
        habit: Habit,
        slot: ReminderSlot,
        isSnooze: Boolean,
        isTest: Boolean,
        fullScreen: Boolean
    ) {
        ensureChannels(context)
        val time = HabitStore.formatTime(slot.hour, slot.minute)
        val (done, total) = HabitStore.progressToday(habit)
        val progress = if (total > 1) "（$done/$total）" else ""
        val id = if (isTest) testReminderId(habit.id, slot.id) else reminderId(habit.id, slot.id)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val text = if (isSnooze) {
            "稍后提醒：该完成「${habit.name}」$time 这一次了$progress"
        } else {
            "该完成「${habit.name}」$time 这一次了$progress"
        }
        val deleteIntent = actionIntent(
            context,
            ReminderActionReceiver.ACTION_DISMISSED,
            habit.id,
            slot.id,
            isTest
        )
        val title = "${habit.name} · $time"
        // 0.5.05：通知栏提醒只保留标题 + 正文（点通知进 App、划掉停震），
        // 三个操作按钮只在悬浮横幅/锁屏卡片上提供。
        // 0.4.95：提醒通知一律走静默通道，任何情况下都不弹系统横幅通知，
        // 只安静地留在通知栏；常驻悬浮横幅由设置开关单独控制。
        val builder = NotificationCompat.Builder(context, CHANNEL_REMINDER_QUIET)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentIntent)
            .setDeleteIntent(deleteIntent)
        // 0.4.95：手环离线且开启悬浮横幅、锁屏/息屏时，用全屏通知亮屏拉起常驻提醒页。
        if (fullScreen && shouldWakeForLockScreen(context) && canUseFullScreenIntent(context)) {
            val lockIntent = Intent(context, ReminderLockActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(ReminderLockActivity.EXTRA_HABIT_ID, habit.id)
                putExtra(ReminderLockActivity.EXTRA_SLOT_ID, slot.id)
                putExtra(ReminderLockActivity.EXTRA_IS_TEST, isTest)
                putExtra(ReminderLockActivity.EXTRA_IS_SNOOZE, isSnooze)
            }
            val lockPending = PendingIntent.getActivity(
                context,
                20000 + id,
                lockIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.setFullScreenIntent(lockPending, true)
        }
        val notification = builder.build()
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (e: SecurityException) {
            // POST_NOTIFICATIONS not granted; the Wear notification still works.
        }
    }

    /** 锁屏或息屏时才用全屏通知亮屏弹出；亮屏解锁时用悬浮横幅/普通通知。 */
    private fun shouldWakeForLockScreen(context: Context): Boolean {
        val pm = context.getSystemService(PowerManager::class.java)
        val km = context.getSystemService(KeyguardManager::class.java)
        val screenOff = pm?.isInteractive == false
        val locked = km?.isKeyguardLocked == true
        return screenOff || locked
    }

    /** Android 14+ 全屏通知需要用户单独允许；更低版本默认可用。 */
    fun canUseFullScreenIntent(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val nm = context.getSystemService(NotificationManager::class.java)
            return nm?.canUseFullScreenIntent() == true
        }
        return true
    }

    private fun actionIntent(
        context: Context,
        action: String,
        habitId: String,
        slotId: String,
        isTest: Boolean
    ): PendingIntent {
        val intent = Intent(context, ReminderActionReceiver::class.java).apply {
            this.action = action
            putExtra(ReminderActionReceiver.EXTRA_HABIT_ID, habitId)
            putExtra(ReminderActionReceiver.EXTRA_SLOT_ID, slotId)
            putExtra(ReminderActionReceiver.EXTRA_IS_TEST, isTest)
            putExtra(ReminderActionReceiver.EXTRA_DATE, HabitStore.dateKey(Date()))
        }
        val requestCode = "$action#$habitId#$slotId#$isTest".hashCode()
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun cancelReminder(context: Context, habitId: String, slotId: String) {
        NotificationManagerCompat.from(context).cancel(reminderId(habitId, slotId))
        ReminderBanner.hide(context, habitId, slotId, isTest = false)
        stopReminderVibration(context)
    }

    fun cancelTestReminder(context: Context, habitId: String, slotId: String) {
        NotificationManagerCompat.from(context).cancel(testReminderId(habitId, slotId))
        ReminderBanner.hide(context, habitId, slotId, isTest = true)
        stopReminderVibration(context)
    }

    fun cancelHabitReminders(context: Context, habit: Habit) {
        val manager = NotificationManagerCompat.from(context)
        val ids = LinkedHashSet<String>()
        for (day in habit.days) {
            for (slot in HabitStore.slotsForDay(habit, day)) ids.add(slot.id)
        }
        for (slotId in ids) {
            manager.cancel(reminderId(habit.id, slotId))
            manager.cancel(testReminderId(habit.id, slotId))
        }
        // 0.4.56 及以前按 habitId 生成通知 id。
        manager.cancel(habit.id.hashCode())
        ReminderBanner.hideHabit(context, habit.id)
        stopReminderVibration(context)
    }

    /**
     * 常驻的「后台守护」通知：收起时一行摘要，展开显示三行明细
     * （手环状态 / 下一条提醒 / 正在守护）。低优先级、静默更新。
     */
    fun serviceNotification(
        context: Context,
        summary: String,
        detail: List<String>
    ): Notification {
        ensureChannels(context)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            9100,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(context, CHANNEL_SERVICE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("tiktik")
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(detail.joinToString("\n")))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setContentIntent(contentIntent)
            .build()
    }
}
