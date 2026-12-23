package com.tickoff.app

import android.content.Context
import java.util.Locale

/**
 * 手机端的全局提醒设置。0.4.8 新增「震动时长」：
 * 0 = 不自动停止，直到用户点「完成 / 稍后 / 退出」。
 * 0.4.109 新增「表盘字体」：表盘时间的数字字体，随 config 下发到手环。
 * 0.4.30 新增「色带颜色」：上拉/下拉露出的色带，任意 #RRGGBB。
 * 0.4.33 新增「震动模式」：提醒震动的手感，随 config 下发到手环。
 */
data class AppSettings(
    val vibrateMinutes: Int = 0,
    val vibrateMode: String = SettingsStore.DEFAULT_VIBRATE_MODE,
    val offlineBannerEnabled: Boolean = true,
    val offlineVibrateEnabled: Boolean = true,
    val watchFont: String = SettingsStore.DEFAULT_FONT,
    val watchFontSize: Int = SettingsStore.DEFAULT_FONT_SIZE,
    val watchFontGap: Int = SettingsStore.DEFAULT_FONT_GAP,
    val watchDateOffset: Int = SettingsStore.DEFAULT_DATE_OFFSET,
    val bandColor: String = SettingsStore.DEFAULT_BAND_COLOR
)

object SettingsStore {

    private const val PREFS = "tickoff"
    private const val KEY_VIBRATE_MINUTES = "vibrate_minutes"
    private const val KEY_VIBRATE_MODE = "vibrate_mode"
    private const val KEY_OFFLINE_BANNER = "offline_banner_enabled"
    private const val KEY_OFFLINE_VIBRATE = "offline_vibrate_enabled"
    private const val KEY_WATCH_FONT = "watch_font"
    private const val KEY_WATCH_FONT_SIZE = "watch_font_size"
    private const val KEY_WATCH_FONT_GAP = "watch_font_gap"
    private const val KEY_WATCH_DATE_OFFSET = "watch_date_offset"
    private const val KEY_BAND_COLOR = "band_color"

    /** 允许的选项：不停止 / 3 / 10 / 30 分钟。 */
    val VIBRATE_OPTIONS = intArrayOf(0, 3, 10, 30)

    /** 震动模式 id 必须和手环 store.VIBRATE_MODES 完全一致。 */
    const val VIBRATE_MODE_STRONG = "strong"
    const val VIBRATE_MODE_GENTLE = "gentle"
    const val VIBRATE_MODE_PULSE = "pulse"
    const val DEFAULT_VIBRATE_MODE = VIBRATE_MODE_STRONG
    val VIBRATE_MODES =
        listOf(VIBRATE_MODE_STRONG, VIBRATE_MODE_GENTLE, VIBRATE_MODE_PULSE)

    // 表盘字体 id 必须和手环 store.WATCH_FONTS 完全一致。
    const val FONT_DEFAULT = "default"
    const val FONT_CHILLAX = "chillax"
    const val FONT_SPACE = "space"
    const val FONT_OUTFIT = "outfit"
    const val FONT_PALLY = "pally"
    const val DEFAULT_FONT = FONT_PALLY
    val WATCH_FONT_OPTIONS =
        listOf(FONT_PALLY, FONT_DEFAULT, FONT_CHILLAX, FONT_SPACE, FONT_OUTFIT)

    // 字号上限 155：再大 Chillax 的两个数字会顶满 212px 屏幕宽。
    val WATCH_FONT_SIZE_OPTIONS = intArrayOf(110, 120, 130, 140, 150, 155)
    const val DEFAULT_FONT_SIZE = 155
    // 行距：正数拉远、负数拉近（px）。
    val WATCH_FONT_GAP_OPTIONS = intArrayOf(-40, -30, -20, -10, 0, 10, 20)
    const val DEFAULT_FONT_GAP = -10

    // 日期位置：负数上移、正数下移（px）。
    val WATCH_DATE_OFFSET_OPTIONS = intArrayOf(-30, -20, -10, 0, 10, 20, 30, 40)
    const val DEFAULT_DATE_OFFSET = -20

    // 上拉/下拉色带颜色（任意 #RRGGBB）。默认沿用开发者当前使用的深灰。
    const val DEFAULT_BAND_COLOR = "#202020"
    private val BAND_COLOR_RE = Regex("^#[0-9A-F]{6}$")

    /** 只接受 #RRGGBB，其它一律回落默认值。手环端 store.normalizeBandColor 同口径。 */
    fun normalizeBandColor(value: String?): String {
        val v = value?.trim()?.uppercase(Locale.US) ?: return DEFAULT_BAND_COLOR
        return if (BAND_COLOR_RE.matches(v)) v else DEFAULT_BAND_COLOR
    }

    fun load(context: Context): AppSettings {
        val prefs = prefs(context)
        val minutes = prefs.getInt(KEY_VIBRATE_MINUTES, 0)
        val valid = VIBRATE_OPTIONS.contains(minutes)
        val vibrateMode = prefs.getString(KEY_VIBRATE_MODE, DEFAULT_VIBRATE_MODE)
            ?: DEFAULT_VIBRATE_MODE
        val offlineBannerEnabled = prefs.getBoolean(KEY_OFFLINE_BANNER, true)
        val offlineVibrateEnabled = prefs.getBoolean(KEY_OFFLINE_VIBRATE, true)
        val font = prefs.getString(KEY_WATCH_FONT, DEFAULT_FONT) ?: DEFAULT_FONT
        val fontSize = prefs.getInt(KEY_WATCH_FONT_SIZE, DEFAULT_FONT_SIZE)
        val fontGap = prefs.getInt(KEY_WATCH_FONT_GAP, DEFAULT_FONT_GAP)
        val dateOffset = prefs.getInt(KEY_WATCH_DATE_OFFSET, DEFAULT_DATE_OFFSET)
        val bandColor = normalizeBandColor(prefs.getString(KEY_BAND_COLOR, DEFAULT_BAND_COLOR))
        return AppSettings(
            vibrateMinutes = if (valid) minutes else 0,
            vibrateMode = if (VIBRATE_MODES.contains(vibrateMode)) {
                vibrateMode
            } else {
                DEFAULT_VIBRATE_MODE
            },
            offlineBannerEnabled = offlineBannerEnabled,
            offlineVibrateEnabled = offlineVibrateEnabled,
            watchFont = if (WATCH_FONT_OPTIONS.contains(font)) font else DEFAULT_FONT,
            watchFontSize = if (WATCH_FONT_SIZE_OPTIONS.contains(fontSize)) {
                fontSize
            } else {
                DEFAULT_FONT_SIZE
            },
            watchFontGap = if (WATCH_FONT_GAP_OPTIONS.contains(fontGap)) {
                fontGap
            } else {
                DEFAULT_FONT_GAP
            },
            watchDateOffset = if (WATCH_DATE_OFFSET_OPTIONS.contains(dateOffset)) {
                dateOffset
            } else {
                DEFAULT_DATE_OFFSET
            },
            bandColor = bandColor
        )
    }

    fun save(context: Context, settings: AppSettings) {
        val minutes = if (VIBRATE_OPTIONS.contains(settings.vibrateMinutes)) {
            settings.vibrateMinutes
        } else {
            0
        }
        val vibrateMode = if (VIBRATE_MODES.contains(settings.vibrateMode)) {
            settings.vibrateMode
        } else {
            DEFAULT_VIBRATE_MODE
        }
        val font = if (WATCH_FONT_OPTIONS.contains(settings.watchFont)) {
            settings.watchFont
        } else {
            DEFAULT_FONT
        }
        val fontSize = if (WATCH_FONT_SIZE_OPTIONS.contains(settings.watchFontSize)) {
            settings.watchFontSize
        } else {
            DEFAULT_FONT_SIZE
        }
        val fontGap = if (WATCH_FONT_GAP_OPTIONS.contains(settings.watchFontGap)) {
            settings.watchFontGap
        } else {
            DEFAULT_FONT_GAP
        }
        val dateOffset = if (WATCH_DATE_OFFSET_OPTIONS.contains(settings.watchDateOffset)) {
            settings.watchDateOffset
        } else {
            DEFAULT_DATE_OFFSET
        }
        val bandColor = normalizeBandColor(settings.bandColor)
        prefs(context).edit()
            .putInt(KEY_VIBRATE_MINUTES, minutes)
            .putString(KEY_VIBRATE_MODE, vibrateMode)
            .putBoolean(KEY_OFFLINE_BANNER, settings.offlineBannerEnabled)
            .putBoolean(KEY_OFFLINE_VIBRATE, settings.offlineVibrateEnabled)
            .putString(KEY_WATCH_FONT, font)
            .putInt(KEY_WATCH_FONT_SIZE, fontSize)
            .putInt(KEY_WATCH_FONT_GAP, fontGap)
            .putInt(KEY_WATCH_DATE_OFFSET, dateOffset)
            .putString(KEY_BAND_COLOR, bandColor)
            .apply()
    }

    fun label(minutes: Int): String =
        if (minutes <= 0) "不停止" else "$minutes 分钟"

    fun vibrateModeLabel(mode: String): String = when (mode) {
        VIBRATE_MODE_GENTLE -> "轻柔"
        VIBRATE_MODE_PULSE -> "间歇（震一下停一会）"
        else -> "强（默认）"
    }

    fun fontLabel(font: String): String = when (font) {
        FONT_DEFAULT -> "系统默认"
        FONT_SPACE -> "Space Grotesk"
        FONT_OUTFIT -> "Outfit"
        FONT_PALLY -> "Pally"
        else -> "Chillax"
    }

    fun fontSizeLabel(px: Int): String = "${px}px"

    fun fontGapLabel(gap: Int): String = when {
        gap < 0 -> "更近 ${-gap}px"
        gap > 0 -> "更远 ${gap}px"
        else -> "标准"
    }

    fun dateOffsetLabel(offset: Int): String = when {
        offset < 0 -> "上移 ${-offset}px"
        offset > 0 -> "下移 ${offset}px"
        else -> "标准"
    }

    /** 用于对话框预览的字体文件；系统默认返回 null（用 Typeface.DEFAULT_BOLD）。 */
    fun fontAsset(font: String): String? = when (font) {
        FONT_CHILLAX -> "fonts/ChillaxClockTabular-Bold.ttf"
        FONT_SPACE -> "fonts/SpaceGroteskClock-Bold.ttf"
        FONT_OUTFIT -> "fonts/OutfitClock-Bold.ttf"
        FONT_PALLY -> "fonts/PallyClockTabular-Bold.ttf"
        else -> null
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
