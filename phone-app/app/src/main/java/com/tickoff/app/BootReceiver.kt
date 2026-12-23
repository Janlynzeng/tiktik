package com.tickoff.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * 重启、改时间、改时区后重新排所有习惯的闹钟。
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED -> {
                AlarmScheduler.rescheduleAll(context)
                bgLog(context, "系统时间/重启变化，已重排闹钟")
                try {
                    TickoffService.start(context)
                } catch (e: Exception) {
                    bgLog(context, "重启后启动后台守护失败: ${e.message}")
                }
            }
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                // 0.4.72：覆盖安装后系统会清掉闹钟并停掉进程，用户不打开
                // App 就没有后台守护。这里收到「本应用被替换」后立即拉起。
                AlarmScheduler.rescheduleAll(context)
                bgLog(context, "应用已更新，重新启动后台守护")
                try {
                    TickoffService.start(context)
                } catch (e: Exception) {
                    bgLog(context, "更新后启动后台守护失败: ${e.message}")
                }
            }
        }
    }
}
