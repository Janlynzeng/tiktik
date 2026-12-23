package com.tickoff.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock

/**
 * 0.4.71：ColorOS 从最近任务上滑清掉 App 时是直接按 PID 杀进程
 * （12-11 实测 `onTaskRemoved` 没有触发），所以不能只靠「被移除那一刻
 * 排闹钟」。
 *
 * 这里改成看门狗：
 * - 后台守护活着时，每 60 秒排一次自检；
 * - App 退到后台时（MainActivity.onPause）额外排一次 3 秒后的快速自检。
 *
 * 闹钟由系统保管，进程被杀后仍会触发 ServiceRestartReceiver；收到自检
 * 时如果 [TickoffService.running] 为 false，就把服务重新拉起。同一个
 * PendingIntent 覆盖排程，不会堆叠多个闹钟。
 */
object ServiceWatchdog {
    const val ACTION_CHECK = "com.tickoff.app.action.WATCHDOG_CHECK"
    private const val REQUEST_CODE = 7101
    private const val INTERVAL_MS = 60_000L

    /** App 退到后台后先快速查一次，覆盖「进最近任务 → 上滑」这条路径。 */
    const val FAST_DELAY_MS = 3_000L

    fun schedule(context: Context, delayMs: Long = INTERVAL_MS) {
        val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
        val triggerAt = SystemClock.elapsedRealtime() + delayMs
        val pendingIntent = pendingIntent(context)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                !alarmManager.canScheduleExactAlarms()
            ) {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    triggerAt,
                    pendingIntent
                )
            } else {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    triggerAt,
                    pendingIntent
                )
            }
        } catch (e: Exception) {
            // 个别厂商策略会拒绝精确闹钟，退回普通闹钟，晚一点也要查。
            try {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    triggerAt,
                    pendingIntent
                )
            } catch (e2: Exception) {
                bgLog(context, "看门狗排程失败: ${e2.message}")
            }
        }
    }

    private fun pendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, ServiceRestartReceiver::class.java)
            .setAction(ACTION_CHECK)
        return PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
