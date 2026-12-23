package com.tickoff.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * 0.4.70/0.4.71：后台守护被系统清掉后的自动拉起入口。
 *
 * - [ACTION_RESTART_SERVICE]：onTaskRemoved 里排的 2 秒闹钟（部分系统
 *   会走这个回调，能更快恢复）。
 * - [ServiceWatchdog.ACTION_CHECK]：看门狗自检。ColorOS 上滑清进程不会
 *   触发 onTaskRemoved，靠这个 60 秒 / 退后台 3 秒的闹钟兜底。
 */
class ServiceRestartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_RESTART_SERVICE -> {
                bgLog(context, "后台守护被从最近任务移除，正在自动拉起")
                startBackgroundService(context)
            }
            ServiceWatchdog.ACTION_CHECK -> {
                if (!TickoffService.running) {
                    bgLog(context, "看门狗发现后台守护不在运行，自动拉起")
                    startBackgroundService(context)
                }
                // 继续排下一次；服务拉起后 onCreate 也会排，同一个
                // PendingIntent 覆盖排程，不会叠加。
                ServiceWatchdog.schedule(context)
            }
        }
    }

    private fun startBackgroundService(context: Context) {
        try {
            TickoffService.start(context)
        } catch (e: Exception) {
            // Android 12+ 后台启动前台服务可能被限制；日志留给排查。
            bgLog(context, "自动拉起后台守护失败: ${e.message}")
        }
    }

    companion object {
        const val ACTION_RESTART_SERVICE = "com.tickoff.app.action.RESTART_SERVICE"
    }
}
