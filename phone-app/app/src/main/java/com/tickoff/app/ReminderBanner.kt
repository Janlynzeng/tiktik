package com.tickoff.app

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Date

/**
 * 0.4.90：常驻悬浮横幅。
 *
 * 系统横幅通知（heads-up）几秒后一定会自动收起，且没有 API 可以让它常驻。
 * 这里用「显示在其他应用上层」权限，在屏幕顶部自己画一条和横幅通知同样样式的
 * 常驻卡片，带「已完成 / 稍后 / 不再提醒」三个按钮，直到用户点按钮处理。
 * 锁屏/息屏时由 ReminderLockActivity（全屏通知）亮屏显示同样的卡片。
 */
object ReminderBanner {

    // 0.5.05：去掉每习惯默认稍后间隔后，滑块每次打开固定停在 10 分钟档。
    private const val DEFAULT_SLIDER_MINUTES = 10

    data class ActiveReminder(
        val habitId: String,
        val slotId: String,
        val isTest: Boolean,
        val title: String,
        val text: String
    ) {
        val key: String get() = "$habitId#$slotId#$isTest"
    }

    data class AdjustState(val open: Boolean, val minutes: Int)

    private val mainHandler = Handler(Looper.getMainLooper())
    private val active = LinkedHashMap<String, ActiveReminder>()
    private val adjustStates = HashMap<String, AdjustState>()
    private var overlayRoot: LinearLayout? = null
    private var overlayAdded = false
    private var lockListener: (() -> Unit)? = null

    fun activeList(): List<ActiveReminder> = active.values.toList()

    fun setLockListener(listener: () -> Unit) {
        runOnMain {
            lockListener = listener
            listener()
        }
    }

    fun clearLockListener(listener: () -> Unit) {
        runOnMain {
            if (lockListener === listener) lockListener = null
        }
    }

    fun canDrawOverlay(context: Context): Boolean = Settings.canDrawOverlays(context)

    fun show(
        context: Context,
        habit: Habit,
        slot: ReminderSlot,
        isSnooze: Boolean,
        isTest: Boolean = false
    ) {
        val appContext = context.applicationContext
        val time = HabitStore.formatTime(slot.hour, slot.minute)
        val (done, total) = HabitStore.progressToday(habit)
        val progress = if (total > 1) "（$done/$total）" else ""
        val text = if (isSnooze) {
            "稍后提醒：该完成「${habit.name}」$time 这一次了$progress"
        } else {
            "该完成「${habit.name}」$time 这一次了$progress"
        }
        val reminder = ActiveReminder(
            habitId = habit.id,
            slotId = slot.id,
            isTest = isTest,
            title = "${habit.name} · $time",
            text = text
        )
        runOnMain {
            active.remove(reminder.key)
            active[reminder.key] = reminder
            adjustStates.remove(reminder.key)
            refreshAll(appContext)
        }
    }

    fun getAdjustState(key: String): AdjustState =
        adjustStates[key] ?: AdjustState(
            open = false,
            minutes = SnoozeSliderView.nearestPreset(DEFAULT_SLIDER_MINUTES)
        )

    fun setAdjustState(key: String, open: Boolean, minutes: Int) {
        runOnMain {
            if (!active.containsKey(key)) return@runOnMain
            if (open) {
                adjustStates[key] = AdjustState(true, minutes)
            } else {
                adjustStates.remove(key)
            }
        }
    }

    /** 全屏通知拉起锁屏页时，如果进程重建导致内存列表为空，从 extras 补建一条。 */
    fun ensureFromExtras(
        context: Context,
        habitId: String,
        slotId: String,
        isSnooze: Boolean,
        isTest: Boolean
    ) {
        if (habitId.isBlank()) return
        val key = "$habitId#$slotId#$isTest"
        if (active.containsKey(key)) return
        val habit = HabitStore.get(context, habitId) ?: return
        val slot = resolveSlot(habit, slotId) ?: return
        show(context, habit, slot, isSnooze, isTest)
    }

    private fun resolveSlot(habit: Habit, slotId: String): ReminderSlot? {
        if (slotId.isNotBlank()) {
            HabitStore.slotsForDate(habit, Date()).firstOrNull { it.id == slotId }
                ?.let { return it }
            for (day in habit.days) {
                HabitStore.slotsForDay(habit, day).firstOrNull { it.id == slotId }
                    ?.let { return it }
            }
        }
        return HabitStore.nextIncompleteSlotToday(habit)
            ?: HabitStore.slotsForDay(habit, habit.days.firstOrNull() ?: 0).firstOrNull()
    }

    fun hide(context: Context, habitId: String, slotId: String, isTest: Boolean) {
        val appContext = context.applicationContext
        runOnMain {
            val keys = active.values.filter {
                it.habitId == habitId &&
                    (slotId.isBlank() || it.slotId == slotId) &&
                    it.isTest == isTest
            }.map { it.key }
            if (keys.isEmpty()) return@runOnMain
            for (key in keys) {
                active.remove(key)
                adjustStates.remove(key)
            }
            refreshAll(appContext)
        }
    }

    fun hideHabit(context: Context, habitId: String) {
        val appContext = context.applicationContext
        runOnMain {
            val keys = active.values.filter { it.habitId == habitId }.map { it.key }
            if (keys.isEmpty()) return@runOnMain
            for (key in keys) {
                active.remove(key)
                adjustStates.remove(key)
            }
            refreshAll(appContext)
        }
    }

    /** 0.4.95：设置里关闭悬浮横幅时立即收起所有正在显示的悬浮横幅/锁屏卡片。 */
    fun hideAll(context: Context) {
        val appContext = context.applicationContext
        runOnMain {
            active.clear()
            adjustStates.clear()
            refreshAll(appContext)
        }
    }

    private fun refreshAll(context: Context) {
        refreshOverlay(context.applicationContext)
        lockListener?.invoke()
    }

    private fun refreshOverlay(context: Context) {
        val wm = context.getSystemService(WindowManager::class.java) ?: return
        if (active.isEmpty() || !Settings.canDrawOverlays(context)) {
            removeOverlay(wm)
            return
        }
        val root = overlayRoot ?: createOverlayRoot(context, wm) ?: return
        root.removeAllViews()
        val inflater = LayoutInflater.from(context)
        for (item in active.values) {
            val card = inflater.inflate(R.layout.reminder_banner_card, root, false)
            bindCard(context, card, item)
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.bottomMargin = dp(context, 8)
            root.addView(card, lp)
        }
    }

    private fun createOverlayRoot(context: Context, wm: WindowManager): LinearLayout? {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 10), dp(context, 4), dp(context, 10), 0)
            setBackgroundColor(Color.TRANSPARENT)
        }
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            y = dp(context, 8)
        }
        return try {
            wm.addView(root, params)
            overlayRoot = root
            overlayAdded = true
            root
        } catch (e: Throwable) {
            bgLog(context, "悬浮横幅添加失败: ${e.message}")
            null
        }
    }

    private fun removeOverlay(wm: WindowManager) {
        val root = overlayRoot ?: return
        if (overlayAdded) {
            try {
                wm.removeView(root)
            } catch (e: Throwable) {
                // 窗口可能已随进程/系统回收，忽略。
            }
        }
        overlayRoot = null
        overlayAdded = false
    }

    private fun bindCard(context: Context, card: View, item: ActiveReminder) {
        card.findViewById<TextView>(R.id.bannerTitle).text = item.title
        val body = card.findViewById<View>(R.id.bannerBody)
        val textView = card.findViewById<TextView>(R.id.bannerText)
        textView.text = item.text
        val adjustBox = card.findViewById<View>(R.id.bannerAdjustBox)
        val adjustValue = card.findViewById<TextView>(R.id.bannerAdjustValue)
        val slider = card.findViewById<SnoozeSliderView>(R.id.bannerSlider)
        val confirm = card.findViewById<View>(R.id.bannerBtnConfirm)
        val done = card.findViewById<TextView>(R.id.bannerBtnDone)
        val snooze = card.findViewById<TextView>(R.id.bannerBtnSnooze)
        val mute = card.findViewById<TextView>(R.id.bannerBtnMute)

        val saved = getAdjustState(item.key)
        var adjustOpen = saved.open
        var currentMinutes = if (saved.open) {
            saved.minutes
        } else {
            SnoozeSliderView.nearestPreset(DEFAULT_SLIDER_MINUTES)
        }
        var bodyAnimator: ValueAnimator? = null

        fun updateSnoozeLabel() {
            // 0.4.94：滑块展开时按钮显示「收起」，收起后恢复「稍后」。
            snooze.text = if (adjustOpen) "收起" else "稍后"
        }

        fun alphaReset() {
            textView.alpha = 1f
            adjustBox.alpha = 1f
        }

        fun renderInstant(open: Boolean) {
            bodyAnimator?.cancel()
            bodyAnimator = null
            textView.visibility = if (open) View.GONE else View.VISIBLE
            adjustBox.visibility = if (open) View.VISIBLE else View.GONE
            alphaReset()
            val lp = body.layoutParams
            if (lp.height != ViewGroup.LayoutParams.WRAP_CONTENT) {
                lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
                body.layoutParams = lp
            }
            if (open) {
                slider.setMinutes(currentMinutes, notify = false)
                adjustValue.text = "稍后 $currentMinutes 分钟"
            }
        }

        fun measureHeight(view: View, width: Int): Int {
            if (width <= 0) return view.measuredHeight
            val widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
            val heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            view.measure(widthSpec, heightSpec)
            return view.measuredHeight
        }

        fun finishInstant(open: Boolean) {
            textView.visibility = if (open) View.GONE else View.VISIBLE
            adjustBox.visibility = if (open) View.VISIBLE else View.GONE
            alphaReset()
            val lp = body.layoutParams
            if (lp.height != ViewGroup.LayoutParams.WRAP_CONTENT) {
                lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
                body.layoutParams = lp
            }
        }

        fun animateBodyTo(open: Boolean) {
            bodyAnimator?.cancel()
            bodyAnimator = null
            val width = body.width
            val startH = body.height
            val targetH = if (open) measureHeight(adjustBox, width) else measureHeight(textView, width)
            if (width <= 0 || startH <= 0 || targetH <= 0) {
                finishInstant(open)
                return
            }
            if (open) {
                if (adjustBox.visibility != View.VISIBLE) {
                    adjustBox.visibility = View.VISIBLE
                    adjustBox.alpha = 0f
                }
                if (textView.visibility != View.VISIBLE) {
                    textView.visibility = View.VISIBLE
                    textView.alpha = 1f
                }
                slider.setMinutes(currentMinutes, notify = false)
                adjustValue.text = "稍后 $currentMinutes 分钟"
            } else {
                if (textView.visibility != View.VISIBLE) {
                    textView.visibility = View.VISIBLE
                    textView.alpha = 0f
                }
                if (adjustBox.visibility != View.VISIBLE) {
                    adjustBox.visibility = View.VISIBLE
                    adjustBox.alpha = 1f
                }
            }
            val startTextAlpha = textView.alpha
            val startAdjustAlpha = adjustBox.alpha
            val targetTextAlpha = if (open) 0f else 1f
            val targetAdjustAlpha = if (open) 1f else 0f
            val lp = body.layoutParams
            lp.height = startH
            body.layoutParams = lp
            val animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 220L
                interpolator = DecelerateInterpolator()
                addUpdateListener { anim ->
                    val f = anim.animatedValue as Float
                    val h = (startH + (targetH - startH) * f).toInt()
                    val curLp = body.layoutParams
                    if (curLp.height != h) {
                        curLp.height = h
                        body.layoutParams = curLp
                    }
                    textView.alpha = startTextAlpha + (targetTextAlpha - startTextAlpha) * f
                    adjustBox.alpha = startAdjustAlpha + (targetAdjustAlpha - startAdjustAlpha) * f
                }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        if (bodyAnimator !== animation) return
                        bodyAnimator = null
                        finishInstant(open)
                    }

                    override fun onAnimationCancel(animation: Animator) {
                        if (bodyAnimator === animation) bodyAnimator = null
                    }
                })
            }
            bodyAnimator = animator
            animator.start()
        }

        slider.onMinutesChanged = { minutes ->
            currentMinutes = minutes
            adjustValue.text = "稍后 $minutes 分钟"
            if (adjustOpen) setAdjustState(item.key, true, minutes)
        }
        snooze.setOnClickListener {
            adjustOpen = !adjustOpen
            currentMinutes = SnoozeSliderView.nearestPreset(DEFAULT_SLIDER_MINUTES)
            setAdjustState(item.key, adjustOpen, currentMinutes)
            updateSnoozeLabel()
            animateBodyTo(adjustOpen)
        }
        confirm.setOnClickListener {
            if (adjustOpen) {
                sendAction(
                    context,
                    ReminderActionReceiver.ACTION_SNOOZE,
                    item,
                    slider.getMinutes()
                )
            }
        }
        done.setOnClickListener {
            sendAction(context, ReminderActionReceiver.ACTION_DONE, item)
        }
        mute.setOnClickListener {
            sendAction(context, ReminderActionReceiver.ACTION_MUTE, item)
        }
        updateSnoozeLabel()
        renderInstant(adjustOpen)
    }

    private fun sendAction(
        context: Context,
        action: String,
        item: ActiveReminder,
        minutes: Int? = null
    ) {
        val intent = Intent(context, ReminderActionReceiver::class.java).apply {
            this.action = action
            putExtra(ReminderActionReceiver.EXTRA_HABIT_ID, item.habitId)
            putExtra(ReminderActionReceiver.EXTRA_SLOT_ID, item.slotId)
            putExtra(ReminderActionReceiver.EXTRA_IS_TEST, item.isTest)
            putExtra(ReminderActionReceiver.EXTRA_DATE, HabitStore.dateKey(Date()))
            if (minutes != null) putExtra(ReminderActionReceiver.EXTRA_MINUTES, minutes)
        }
        context.sendBroadcast(intent)
    }

    fun buildCard(context: Context, parent: android.view.ViewGroup, item: ActiveReminder): View =
        LayoutInflater.from(context).inflate(R.layout.reminder_banner_card, parent, false).also {
            bindCard(context, it, item)
        }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()
}
