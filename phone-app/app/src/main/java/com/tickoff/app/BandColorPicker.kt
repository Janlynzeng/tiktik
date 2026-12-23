package com.tickoff.app

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import java.util.Locale
import kotlin.math.min

/**
 * 0.4.31：全屏专业取色器。
 *
 * 取代原来的「三个滑杆 + 6 个预设」：现在是饱和度/明度二维取色板 + 色相条 +
 * HEX 输入 + 分组预设色板（基础色 / 深色 / 灰阶）。仍然是纯 Android 控件自绘，
 * 不引入第三方库；颜色格式和手环端保持一致，只接受不透明 #RRGGBB。
 *
 * 保存逻辑不在这里：调用方拿到 hex 后自己写 SettingsStore 并请求下发 config。
 */
class BandColorPicker(
    private val activity: AppCompatActivity,
    initialHex: String,
    private val onSave: (String) -> Unit
) {

    private val context: Context = activity
    private val density = activity.resources.displayMetrics.density

    // 当前颜色：h/s/v 三个分量和取色板、色相条、HEX 输入共用。
    private val hsv = FloatArray(3).also { arr ->
        try {
            Color.colorToHSV(
                Color.parseColor(SettingsStore.normalizeBandColor(initialHex)),
                arr
            )
        } catch (e: Exception) {
            Color.colorToHSV(Color.parseColor(SettingsStore.DEFAULT_BAND_COLOR), arr)
        }
    }

    private lateinit var svPanel: SvPanel
    private lateinit var hueBar: HueBar
    private lateinit var preview: View
    private lateinit var hexValue: TextView
    private lateinit var hexInput: EditText

    // HEX 输入框和取色板互相回写时，用一个标志防止死循环。
    private var syncingHex = false
    private val swatches = mutableListOf<Swatch>()

    private data class Swatch(val color: Int, val drawable: GradientDrawable)

    fun show() {
        val dialog = ColorPickerDialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = buildRoot(dialog)
        dialog.setContentView(root)
        dialog.setCanceledOnTouchOutside(false)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            // 进出场由 ColorPickerDialog 自己驱动，关闭系统默认弹窗动画，与底部抽屉一致。
            setWindowAnimations(R.style.TickoffSheetAnimation)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            setDimAmount(0f)
            setStatusBarColor(Color.TRANSPARENT)
            setNavigationBarColor(Color.TRANSPARENT)
            WindowInsetsControllerCompat(this, decorView).apply {
                isAppearanceLightStatusBars = true
                isAppearanceLightNavigationBars = true
            }
        }
        dialog.prepareSheet(root)
        dialog.show()
        dialog.window?.apply {
            setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT
            )
        }
        syncHexField()
        updatePreview()
    }

    /**
     * 全屏取色器窗口：外观保持全屏，但进出场沿用底部抽屉的动画逻辑——
     * 打开 280ms 从底部滑入（Decelerate）+ 遮罩渐显，关闭 220ms 向下滑出（Accelerate）+ 遮罩渐隐。
     */
    private inner class ColorPickerDialog(context: Context) : Dialog(context) {
        private lateinit var sheet: View
        private var dismissing = false
        private var animator: ValueAnimator? = null
        private var currentDim = 0f
        private val targetDim = 0.42f

        fun prepareSheet(root: View) {
            sheet = root
            sheet.translationY = activity.resources.displayMetrics.heightPixels.toFloat()
            applyDim(0f)
            sheet.viewTreeObserver.addOnPreDrawListener(
                object : ViewTreeObserver.OnPreDrawListener {
                    override fun onPreDraw(): Boolean {
                        if (sheet.viewTreeObserver.isAlive) {
                            sheet.viewTreeObserver.removeOnPreDrawListener(this)
                        }
                        startEnterAnimation()
                        return true
                    }
                }
            )
        }

        private fun startEnterAnimation() {
            if (dismissing) return
            val h = sheet.height.coerceAtLeast(1).toFloat()
            sheet.translationY = h
            animateSheet(0f, targetDim, 280L, DecelerateInterpolator(2f))
        }

        override fun dismiss() {
            if (dismissing) return
            if (!isShowing || sheet.height <= 0 || !sheet.isAttachedToWindow ||
                activity.isFinishing || activity.isDestroyed
            ) {
                cancelAnimator()
                dismissing = true
                finishDismiss()
                return
            }
            startDismissAnimation()
        }

        private fun startDismissAnimation() {
            if (dismissing) return
            dismissing = true
            cancelAnimator()
            val h = sheet.height.coerceAtLeast(1).toFloat()
            animateSheet(h, 0f, 220L, AccelerateInterpolator(1.6f)) {
                finishDismiss()
            }
        }

        private fun finishDismiss() {
            super.dismiss()
        }

        private fun animateSheet(
            targetY: Float,
            targetDimValue: Float,
            duration: Long,
            interpolator: TimeInterpolator,
            onEnd: (() -> Unit)? = null
        ) {
            cancelAnimator()
            val startY = sheet.translationY
            val startDim = currentDim
            val va = ValueAnimator.ofFloat(0f, 1f).apply {
                this.duration = duration
                this.interpolator = interpolator
                addUpdateListener { anim ->
                    val f = anim.animatedValue as Float
                    sheet.translationY = startY + (targetY - startY) * f
                    applyDim(startDim + (targetDimValue - startDim) * f)
                }
            }
            va.addListener(object : AnimatorListenerAdapter() {
                private var canceled = false

                override fun onAnimationCancel(animation: Animator) {
                    canceled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (animator === animation) animator = null
                    if (!canceled) onEnd?.invoke()
                }
            })
            animator = va
            va.start()
        }

        private fun cancelAnimator() {
            val a = animator
            if (a != null) {
                animator = null
                a.cancel()
            }
        }

        private fun applyDim(value: Float) {
            currentDim = value.coerceIn(0f, 1f)
            window?.setDimAmount(currentDim)
        }
    }

    private fun buildRoot(dialog: Dialog): View {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(COLOR_BG)
                val r = dp(28).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(top = bars.top, bottom = bars.bottom)
            insets
        }

        // ===== 顶栏：取消 / 标题 / 保存 =====
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(10), dp(8), dp(10))
        }
        val cancel = TextView(context).apply {
            text = "取消"
            textSize = 15f
            setTextColor(COLOR_TEXT_SECONDARY)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setOnClickListener { dialog.dismiss() }
        }
        header.addView(cancel)

        val title = TextView(context).apply {
            text = "色带颜色"
            textSize = 18f
            setTextColor(COLOR_TEXT)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        header.addView(
            title,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )

        val save = TextView(context).apply {
            text = "保存"
            textSize = 15f
            setTextColor(COLOR_PRIMARY)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setOnClickListener { saveAndClose(dialog) }
        }
        header.addView(save)
        root.addView(
            header,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        root.addView(divider())

        // ===== 可滚动内容 =====
        val scroll = ScrollView(context).apply {
            isFillViewport = true
            clipToPadding = false
        }
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(28))
        }

        // 预览色块 + HEX 文本
        preview = View(context)
        content.addView(
            preview,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(92)
            )
        )

        hexValue = TextView(context).apply {
            gravity = Gravity.CENTER
            textSize = 16f
            setTextColor(COLOR_TEXT)
            typeface = Typeface.MONOSPACE
            setPadding(0, dp(10), 0, 0)
        }
        content.addView(hexValue)

        content.addView(
            hint("手环上的色带文字会按底色亮度自动切黑/白。")
        )

        // 二维取色板
        content.addView(sectionLabel("取色板"))
        svPanel = SvPanel(context)
        content.addView(
            svPanel,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(210)
            )
        )

        // 色相条
        hueBar = HueBar(context)
        val hueParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(30)
        )
        hueParams.topMargin = dp(12)
        content.addView(hueBar, hueParams)

        // HEX 输入
        content.addView(sectionLabel("HEX"))
        hexInput = EditText(context).apply {
            setTextColor(COLOR_TEXT)
            setHintTextColor(COLOR_TEXT_SECONDARY)
            hint = "#17252B"
            textSize = 16f
            typeface = Typeface.MONOSPACE
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_DONE
            maxLines = 1
            setSingleLine(true)
            setPadding(dp(14), 0, dp(14), 0)
            setBackgroundResource(R.drawable.input_bg)
            filters = arrayOf(InputFilter.LengthFilter(7), hexCharFilter)
        }
        content.addView(
            hexInput,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(50)
            )
        )
        hexInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(
                s: CharSequence?,
                start: Int,
                count: Int,
                after: Int
            ) {
            }

            override fun onTextChanged(
                s: CharSequence?,
                start: Int,
                before: Int,
                count: Int
            ) {
            }

            override fun afterTextChanged(s: Editable?) {
                if (syncingHex) return
                val color = parseHex(s?.toString() ?: "") ?: return
                Color.colorToHSV(color, hsv)
                svPanel.invalidate()
                hueBar.invalidate()
                updatePreview()
            }
        })
        hexInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                if (parseHex(hexInput.text.toString()) == null) {
                    toast("颜色格式应为 #RRGGBB")
                    true
                } else {
                    syncHexField()
                    false
                }
            } else {
                false
            }
        }
        hexInput.setOnFocusChangeListener { _, hasFocus ->
            // 离开输入框时仍不是合法颜色：恢复成当前取色结果，避免显示
            // 一个和预览不一致的无效值。
            if (!hasFocus && parseHex(hexInput.text.toString()) == null) {
                syncHexField()
            }
        }

        // 分组预设色板
        content.addView(sectionLabel("预设色板"))
        for ((groupName, colors) in PRESET_GROUPS) {
            content.addView(groupLabel(groupName))
            var index = 0
            while (index < colors.size) {
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.START
                }
                val end = min(index + PRESETS_PER_ROW, colors.size)
                for (i in index until end) {
                    row.addView(buildSwatch(colors[i]), swatchParams())
                }
                val rowParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                rowParams.bottomMargin = dp(8)
                content.addView(row, rowParams)
                index = end
            }
        }

        content.addView(
            hint("保存后随下一次配置同步到手环；断连时手环沿用上次的颜色。")
        )

        scroll.addView(
            content,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )
        return root
    }

    // ===== 预设色板 =====

    private fun buildSwatch(color: Int): View {
        val drawable = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            setStroke(0, COLOR_PRIMARY)
        }
        val view = View(context).apply {
            background = drawable
            setOnClickListener { applyColor(color) }
        }
        swatches.add(Swatch(color, drawable))
        return view
    }

    private fun swatchParams(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(dp(40), dp(40)).apply {
            marginEnd = dp(8)
        }

    private fun applyColor(color: Int) {
        Color.colorToHSV(color, hsv)
        svPanel.invalidate()
        hueBar.invalidate()
        syncHexField()
        updatePreview()
    }

    private fun refreshSwatchSelection() {
        val current = currentColor()
        for (swatch in swatches) {
            swatch.drawable.setStroke(
                if (swatch.color == current) dp(3) else 0,
                COLOR_PRIMARY
            )
        }
    }

    // ===== 颜色 / 预览 / HEX 同步 =====

    private fun currentColor(): Int = Color.HSVToColor(hsv)

    private fun currentHex(): String =
        String.format(Locale.US, "#%06X", 0xFFFFFF and currentColor())

    private fun updatePreview() {
        preview.background = GradientDrawable().apply {
            cornerRadius = dpF(16)
            setColor(currentColor())
            setStroke(dp(1), COLOR_PREVIEW_STROKE)
        }
        hexValue.text = currentHex()
        refreshSwatchSelection()
    }

    private fun syncHexField() {
        val hex = currentHex()
        if (hexInput.text.toString() == hex) return
        syncingHex = true
        hexInput.setText(hex)
        hexInput.setSelection(hex.length)
        syncingHex = false
    }

    private fun saveAndClose(dialog: Dialog) {
        val typed = hexInput.text.toString().trim()
        if (typed.isNotEmpty() && parseHex(typed) == null) {
            toast("颜色格式应为 #RRGGBB")
            return
        }
        onSave(currentHex())
        dialog.dismiss()
    }

    private fun parseHex(value: String): Int? {
        val text = value.trim()
        if (text.isEmpty()) return null
        val normalized = if (text.startsWith("#")) text else "#$text"
        if (!HEX_PATTERN.matches(normalized)) return null
        return try {
            Color.parseColor(normalized)
        } catch (e: Exception) {
            null
        }
    }

    // ===== 小控件 =====

    private fun sectionLabel(text: String): TextView =
        TextView(context).apply {
            this.text = text
            textSize = 13f
            setTextColor(COLOR_TEXT)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(22), 0, dp(8))
        }

    private fun groupLabel(text: String): TextView =
        TextView(context).apply {
            this.text = text
            textSize = 12f
            setTextColor(COLOR_TEXT_SECONDARY)
            setPadding(0, dp(4), 0, dp(8))
        }

    private fun hint(text: String): TextView =
        TextView(context).apply {
            this.text = text
            textSize = 11f
            setTextColor(COLOR_TEXT_SECONDARY)
            setPadding(0, dp(6), 0, 0)
            setLineSpacing(dpF(2), 1f)
        }

    private fun divider(): View =
        View(context).apply {
            setBackgroundColor(COLOR_DIVIDER)
        }.also {
            it.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(1)
            )
        }

    private fun toast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int): Int = (value * density).toInt()

    private fun dpF(value: Int): Float = value * density

    // ===== 二维取色板：横轴饱和度、纵轴明度 =====

    private inner class SvPanel(context: Context) : View(context) {

        private val gradientPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dpF(1)
            color = COLOR_GRADIENT_STROKE
        }
        private val thumbOutline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dpF(1)
            color = COLOR_THUMB_OUTLINE
        }
        private val thumbStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dpF(3)
            color = Color.WHITE
        }
        private val clipPath = Path()
        private val rect = RectF()

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return

            val radius = dpF(12)
            rect.set(0f, 0f, w, h)
            clipPath.reset()
            clipPath.addRoundRect(rect, radius, radius, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(clipPath)

            val hueColor = Color.HSVToColor(floatArrayOf(hsv[0], 1f, 1f))
            gradientPaint.shader = LinearGradient(
                0f, 0f, w, 0f,
                Color.WHITE, hueColor,
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(rect, gradientPaint)
            gradientPaint.shader = LinearGradient(
                0f, 0f, 0f, h,
                Color.TRANSPARENT, Color.BLACK,
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(rect, gradientPaint)
            gradientPaint.shader = null
            canvas.restore()

            canvas.drawRoundRect(rect, radius, radius, borderPaint)

            val inset = dpF(10)
            val cx = inset + (w - inset * 2) * hsv[1]
            val cy = inset + (h - inset * 2) * (1f - hsv[2])
            canvas.drawCircle(cx, cy, dpF(9), thumbOutline)
            canvas.drawCircle(cx, cy, dpF(9), thumbStroke)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    val inset = dpF(10)
                    val w = (width - inset * 2).coerceAtLeast(1f)
                    val h = (height - inset * 2).coerceAtLeast(1f)
                    val x = (event.x - inset).coerceIn(0f, w)
                    val y = (event.y - inset).coerceIn(0f, h)
                    hsv[1] = x / w
                    hsv[2] = 1f - y / h
                    invalidate()
                    syncHexField()
                    updatePreview()
                    return true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    parent?.requestDisallowInterceptTouchEvent(false)
                    performClick()
                    return true
                }
            }
            return true
        }

        override fun performClick(): Boolean {
            super.performClick()
            return true
        }
    }

    // ===== 色相条 =====

    private inner class HueBar(context: Context) : View(context) {

        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dpF(1)
            color = COLOR_GRADIENT_STROKE
        }
        private val thumbOutline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dpF(1)
            color = COLOR_THUMB_OUTLINE
        }
        private val thumbStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dpF(3)
            color = Color.WHITE
        }
        private val clipPath = Path()
        private val rect = RectF()

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return

            val radius = h / 2f
            rect.set(0f, 0f, w, h)
            clipPath.reset()
            clipPath.addRoundRect(rect, radius, radius, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(clipPath)
            paint.shader = LinearGradient(
                0f, 0f, w, 0f,
                HUE_COLORS, null,
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(rect, paint)
            paint.shader = null
            canvas.restore()

            canvas.drawRoundRect(rect, radius, radius, borderPaint)

            val thumbRadius = dpF(9)
            val cx = (hsv[0] / 360f).coerceIn(0f, 1f) * w
            val safeX = cx.coerceIn(thumbRadius, w - thumbRadius)
            val cy = h / 2f
            canvas.drawCircle(safeX, cy, thumbRadius, thumbOutline)
            canvas.drawCircle(safeX, cy, thumbRadius, thumbStroke)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    val w = width.coerceAtLeast(1).toFloat()
                    val hue = (event.x / w) * 360f
                    hsv[0] = hue.coerceIn(0f, 359.99f)
                    invalidate()
                    syncHexField()
                    updatePreview()
                    return true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    parent?.requestDisallowInterceptTouchEvent(false)
                    performClick()
                    return true
                }
            }
            return true
        }

        override fun performClick(): Boolean {
            super.performClick()
            return true
        }
    }

    companion object {
        private val COLOR_BG = Color.parseColor("#F5F5F5")
        private val COLOR_TEXT = Color.parseColor("#0A0A0A")
        private val COLOR_TEXT_SECONDARY = Color.parseColor("#5F5F5F")
        private val COLOR_PRIMARY = Color.parseColor("#0A0A0A")
        private val COLOR_DIVIDER = Color.parseColor("#E8E8E8")
        private val COLOR_GRADIENT_STROKE = Color.parseColor("#33000000")
        private val COLOR_THUMB_OUTLINE = Color.parseColor("#66000000")
        private val COLOR_PREVIEW_STROKE = Color.parseColor("#33000000")

        private const val PRESETS_PER_ROW = 6
        private val HEX_PATTERN = Regex("^#[0-9A-Fa-f]{6}$")

        // 输入框只收十六进制字符和 #，避免键盘输入字母后提示格式错误。
        private val hexCharFilter = InputFilter { source, start, end, _, _, _ ->
            var dropped = false
            for (i in start until end) {
                val c = source[i]
                if (c == '#' || c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F') {
                    continue
                }
                dropped = true
                break
            }
            if (!dropped) null else ""
        }

        private val HUE_COLORS = intArrayOf(
            0xFFFF0000.toInt(),
            0xFFFFFF00.toInt(),
            0xFF00FF00.toInt(),
            0xFF00FFFF.toInt(),
            0xFF0000FF.toInt(),
            0xFFFF00FF.toInt(),
            0xFFFF0000.toInt()
        )

        // 基础色覆盖主要色相；深色沿用老版本那 6 个并补到 12 个；灰阶 8 档。
        private val PRESET_GROUPS: List<Pair<String, IntArray>> = listOf(
            "基础色" to intArrayOf(
                Color.parseColor("#E53935"),
                Color.parseColor("#D81B60"),
                Color.parseColor("#8E24AA"),
                Color.parseColor("#5E35B1"),
                Color.parseColor("#3949AB"),
                Color.parseColor("#1E88E5"),
                Color.parseColor("#00ACC1"),
                Color.parseColor("#00897B"),
                Color.parseColor("#43A047"),
                Color.parseColor("#7CB342"),
                Color.parseColor("#F4511E"),
                Color.parseColor("#FB8C00")
            ),
            "深色" to intArrayOf(
                Color.parseColor("#17252B"),
                Color.parseColor("#161616"),
                Color.parseColor("#0D1117"),
                Color.parseColor("#1E3A5F"),
                Color.parseColor("#1F3D2B"),
                Color.parseColor("#4A1F2B"),
                Color.parseColor("#3B2450"),
                Color.parseColor("#1B3A4B"),
                Color.parseColor("#2E2A24"),
                Color.parseColor("#263238"),
                Color.parseColor("#3A1E1E"),
                Color.parseColor("#1A1A2E")
            ),
            "灰阶" to intArrayOf(
                Color.parseColor("#000000"),
                Color.parseColor("#1A1A1A"),
                Color.parseColor("#333333"),
                Color.parseColor("#555555"),
                Color.parseColor("#777777"),
                Color.parseColor("#999999"),
                Color.parseColor("#BBBBBB"),
                Color.parseColor("#FFFFFF")
            )
        )
    }
}
