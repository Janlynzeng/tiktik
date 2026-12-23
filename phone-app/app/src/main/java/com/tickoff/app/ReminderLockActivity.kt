package com.tickoff.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

/**
 * 0.4.90：锁屏/息屏时亮屏弹出的常驻提醒页。
 *
 * 由提醒通知的 fullScreenIntent 拉起，setShowWhenLocked + setTurnScreenOn
 * 让它在锁屏上直接显示，内容与顶部悬浮横幅一致，只通过三个按钮处理。
 * 用户解锁后自动关闭本页，未处理的提醒交回悬浮横幅/通知继续显示。
 */
class ReminderLockActivity : AppCompatActivity() {

    private lateinit var container: LinearLayout
    private var receiverRegistered = false

    private val bannerListener: () -> Unit = { renderCards() }

    private val userPresentReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_USER_PRESENT) {
                // 用户已解锁：锁屏页让位，悬浮横幅（顶部常驻）接手显示。
                if (!isFinishing) finish()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyLockScreenFlags()
        setContentView(R.layout.activity_reminder_lock)
        container = findViewById(R.id.lockBannerContainer)
        val top = statusBarHeight(this) + dp(12)
        container.setPadding(dp(10), top, dp(10), dp(24))
        ensureFromIntent(intent)
        renderCards()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        ensureFromIntent(intent)
        renderCards()
    }

    override fun onStart() {
        super.onStart()
        ReminderBanner.setLockListener(bannerListener)
        if (!receiverRegistered) {
            ContextCompat.registerReceiver(
                this,
                userPresentReceiver,
                IntentFilter(Intent.ACTION_USER_PRESENT),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            receiverRegistered = true
        }
    }

    override fun onStop() {
        ReminderBanner.clearLockListener(bannerListener)
        if (receiverRegistered) {
            try {
                unregisterReceiver(userPresentReceiver)
            } catch (e: Throwable) {
                // 忽略
            }
            receiverRegistered = false
        }
        super.onStop()
    }

    @Deprecated("锁屏提醒只能通过三个按钮处理，阻止返回键关闭页面")
    override fun onBackPressed() {
        // 不处理：必须点「已完成 / 稍后 / 不再提醒」。
    }

    private fun applyLockScreenFlags() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
    }

    private fun ensureFromIntent(intent: Intent?) {
        if (intent == null) return
        val habitId = intent.getStringExtra(EXTRA_HABIT_ID) ?: return
        val slotId = intent.getStringExtra(EXTRA_SLOT_ID) ?: ""
        val isTest = intent.getBooleanExtra(EXTRA_IS_TEST, false)
        val isSnooze = intent.getBooleanExtra(EXTRA_IS_SNOOZE, false)
        ReminderBanner.ensureFromExtras(applicationContext, habitId, slotId, isSnooze, isTest)
    }

    private fun renderCards() {
        container.removeAllViews()
        val items = ReminderBanner.activeList()
        if (items.isEmpty()) {
            if (!isFinishing) finish()
            return
        }
        for (item in items) {
            val card = ReminderBanner.buildCard(this, container, item)
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            lp.bottomMargin = dp(8)
            container.addView(card, lp)
        }
    }

    private fun statusBarHeight(context: Context): Int {
        val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) context.resources.getDimensionPixelSize(id) else dp(24)
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_HABIT_ID = "habitId"
        const val EXTRA_SLOT_ID = "slotId"
        const val EXTRA_IS_TEST = "isTest"
        const val EXTRA_IS_SNOOZE = "isSnooze"
    }
}
