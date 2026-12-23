package com.tickoff.app

import android.Manifest
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.app.AlarmManager
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.text.InputFilter
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.xiaomi.xms.wearable.Wearable
import com.xiaomi.xms.wearable.auth.AuthApi
import com.xiaomi.xms.wearable.auth.Permission
import com.xiaomi.xms.wearable.node.Node
import com.xiaomi.xms.wearable.node.NodeApi
import com.xiaomi.xms.wearable.notify.NotifyApi
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

private const val FONT_SETTING_REVEAL_HOLD_MS = 5000L
private const val PREF_FONT_SETTING_REVEALED = "font_setting_revealed"
private const val PREF_UPDATE_IGNORED_VERSION = "update_ignored_version"
private const val REQ_WRITE_STORAGE = 101
private const val UPDATE_AUTO_CHECK_MIN_MS = 60_000L
private const val MANUAL_OK_VISIBLE_MS = 3000L
private const val MANUAL_WAIT_STALE_MS = 20000L
private const val MANUAL_FAILED_VISIBLE_MS = 5 * 60_000L

class MainActivity : AppCompatActivity() {

    private var nodeApi: NodeApi? = null
    private var authApi: AuthApi? = null
    private var notifyApi: NotifyApi? = null
    private var node: Node? = null
    private var connecting = false
    // 0.4.89：跟踪后台服务连接状态的变化，断开/恢复时同步刷新界面。
    private var lastServiceConnected: Boolean? = null

    private lateinit var pageStatus: LinearLayout
    private lateinit var pageHabits: LinearLayout
    private lateinit var pageSettings: LinearLayout
    private lateinit var statusScroll: ScrollView
    private lateinit var settingsScroll: ScrollView
    private lateinit var tabStatus: LinearLayout
    private lateinit var tabHabits: LinearLayout
    private lateinit var tabSettings: LinearLayout
    private lateinit var tvConnection: TextView
    private lateinit var tvNode: TextView
    private lateinit var tvPermissionSummary: TextView
    private lateinit var ivPermissionChevron: ImageView
    private lateinit var cardSync: LinearLayout
    private lateinit var viewSyncDot: View
    private lateinit var tvSyncStatus: TextView
    private lateinit var tvSyncTime: TextView
    private lateinit var tvConfigVersion: TextView
    private lateinit var tvSyncBand: TextView
    private lateinit var rowPermissions: LinearLayout
    private var permissionSheet: Dialog? = null
    private var connState: Conn = Conn.PENDING
    private var bandPermissionKnown = false
    private var bandPermissionFailed = false
    private var bandPermissionMissing = 0
    private var phonePermissionMissing = 0
    private lateinit var tvPermNotifyState: TextView
    private lateinit var tvPermExactAlarmState: TextView
    private lateinit var tvPermBatteryState: TextView
    private lateinit var tvPermOverlayState: TextView
    private lateinit var tvPermFullScreenState: TextView
    private lateinit var tvPermAutostartState: TextView
    private lateinit var tvPermDeviceManagerState: TextView
    private lateinit var tvPermBandNotifyState: TextView
    private lateinit var chevPermNotify: ImageView
    private lateinit var chevPermExactAlarm: ImageView
    private lateinit var chevPermBattery: ImageView
    private lateinit var chevPermOverlay: ImageView
    private lateinit var chevPermFullScreen: ImageView
    private lateinit var chevPermDeviceManager: ImageView
    private lateinit var chevPermBandNotify: ImageView
    private lateinit var tvLog: TextView
    private lateinit var todayBarFill: View
    private lateinit var todayBarRest: View
    private lateinit var tvHabitEmpty: TextView
    private lateinit var habitList: LinearLayout
    private lateinit var btnConnect: Button
    private lateinit var btnSendConfig: Button
    private lateinit var syncBusyView: LinearLayout
    private lateinit var tvSyncFeedback: TextView
    private lateinit var btnVibrateDuration: LinearLayout
    private lateinit var btnVibrateMode: LinearLayout
    private lateinit var switchOfflineBanner: SwitchCompat
    private lateinit var switchOfflineVibrate: SwitchCompat
    private lateinit var btnWatchFont: LinearLayout
    private lateinit var btnWatchFontSize: LinearLayout
    private lateinit var btnWatchFontGap: LinearLayout
    private lateinit var btnWatchDate: LinearLayout
    private lateinit var btnBandColor: LinearLayout
    private lateinit var tvVibrateDurationValue: TextView
    private lateinit var tvVibrateModeValue: TextView
    private lateinit var tvWatchFontValue: TextView
    private lateinit var tvWatchFontSizeValue: TextView
    private lateinit var tvWatchFontGapValue: TextView
    private lateinit var tvWatchDateValue: TextView
    private lateinit var tvBandColorValue: TextView
    private lateinit var bandColorDot: View
    private lateinit var logCard: LinearLayout
    private lateinit var logScroll: ScrollView
    private lateinit var tvLogSummary: TextView
    private lateinit var tvLogChevron: TextView
    private lateinit var reminderCard: LinearLayout
    private lateinit var watchCard: LinearLayout
    private lateinit var diagCard: LinearLayout
    private lateinit var settingsHomeRoot: LinearLayout
    private lateinit var settingsDetailRoot: LinearLayout
    private lateinit var settingsDetailTitle: TextView
    private lateinit var settingsDetailScroll: MaxHeightScrollView
    private lateinit var detailPermissions: LinearLayout
    private lateinit var detailReminder: LinearLayout
    private lateinit var detailWatch: LinearLayout
    private lateinit var detailDiag: LinearLayout
    private lateinit var tvSettingsReminderSummary: TextView
    private lateinit var tvSettingsWatchSummary: TextView
    private lateinit var tvSettingsPermissionSummary: TextView
    private lateinit var tvSettingsDiagSummary: TextView
    private lateinit var tvPermPhoneHeaderState: TextView
    private lateinit var tvPermBandHeaderState: TextView
    private var settingsSubpage = "home"
    private var settingsSheetDialog: Dialog? = null
    private lateinit var habitCard: FrameLayout
    private lateinit var habitScroll: ScrollView
    private lateinit var habitScrollTrack: View
    private lateinit var habitScrollThumb: View
    private val habitRowViews = mutableListOf<HabitRowViews>()
    private var lastHabitListDateKey = ""
    private var lastHabitListMinute = -1
    private val habitScrollHideRunnable = Runnable {
        if (::habitScrollTrack.isInitialized) habitScrollTrack.visibility = View.INVISIBLE
        if (::habitScrollThumb.isInitialized) habitScrollThumb.visibility = View.INVISIBLE
    }
    private lateinit var tvHabitSummary: TextView
    private lateinit var tvVersion: TextView
    private var logExpanded = false
    private var bandPermissionChecking = false
    private var bandDmGranted = false
    private var bandNotifyGranted = false
    private var currentTab = 0

    // 0.4.76 统计页
    private lateinit var pageStats: StatsPagerLayout
    private lateinit var tabStats: LinearLayout
    private lateinit var monthCalendar: MonthCalendarView
    private lateinit var tvStatsTodayMonth: TextView
    private lateinit var tvStatsTodayDay: TextView
    private lateinit var tvStatsMonth: TextView
    private lateinit var btnStatsPrev: TextView
    private lateinit var btnStatsNext: TextView
    private lateinit var btnStatsToday: TextView
    private lateinit var segCalendar: TextView
    private lateinit var segHabits: TextView
    private lateinit var statsChips: LinearLayout
    private lateinit var statsChipsScroll: HorizontalScrollView
    // 0.4.84：习惯统计页的外层改成不滚动的容器，列表在卡片内的 ScrollView 里滚。
    private lateinit var statsHabitScroll: View
    private lateinit var statsScroll: ScrollView
    private lateinit var statsHabitList: LinearLayout
    private lateinit var tvStatsDayTitle: TextView
    private lateinit var statsDayList: LinearLayout
    private var statsYear = 0
    private var statsMonth = 0
    private var statsPage = 0
    private var statsSelectedKey: String? = null
    private var statsFilterHabitId: String? = null
    private var lastStatsDateKey = ""

    private lateinit var statusTitleHeader: LinearLayout
    private var bouncyWordmark: BouncyWordmarkView? = null
    private lateinit var dividerFont: View
    private lateinit var tvWatchHint: TextView
    private var fontSettingRevealed = false
    private lateinit var entryCheckUpdate: View

    // 0.5.37：启动自动检查 GitHub Releases 更新。
    private val currentVersionName: String by lazy {
        runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrNull().orEmpty()
    }
    private var latestRelease: UpdateChecker.Release? = null
    private var ignoredUpdateVersion: String = ""
    private var updateChecking = false
    private var lastUpdateCheckAt = 0L
    private var updateAttentionStopped = false
    private var updateSheet: Dialog? = null
    private var updateSheetVersion = ""
    private var updateDownloading: String? = null
    private var phoneDownloadProgress = -1
    private var phoneDownloadStatus: String? = null
    private var phoneDownloadFailed = false
    private var bandDownloadProgress = -1
    private var bandDownloadStatus: String? = null
    private var bandDownloadFailed = false
    private var pendingApkInstall = false
    private var pendingBandDownload = false
    private var phoneRowRefs: UpdateRowRefs? = null
    private var bandRowRefs: UpdateRowRefs? = null

    private data class UpdateRowRefs(
        val button: TextView,
        val progress: ProgressBar,
        val status: TextView
    )

    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    private val hmFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
    private var syncCardWarnBorder: Boolean? = null
    private val bgTimestamp = Regex("^\\[\\d{2}:\\d{2}:\\d{2}\\]\\s*")
    private val handler = Handler(Looper.getMainLooper())
    private val revealRunnable = Runnable { onFontSettingRevealHeld() }

    private val uiRefresher = object : Runnable {
        override fun run() {
            syncConnectionFromService()
            updateServiceState()
            updateManualSyncUi()
            // 应用在前台时也要实时显示后台服务收到的事件（done/snooze），
            // 否则只有切出去再回来才会刷新日志。
            val bg = drainBgLog(this@MainActivity)
            if (bg.isNotEmpty()) {
                for (line in bg.split("\n")) {
                    if (line.isNotBlank()) appendBackgroundLog(line)
                }
                renderHabits()
            }
            // 习惯列表左侧的「最近时段」随时间推进自动刷新；跨天时整表刷新状态。
            val habitNow = Date()
            val habitDateKey = HabitStore.dateKey(habitNow)
            if (habitDateKey != lastHabitListDateKey) {
                renderHabits()
            } else {
                val habitCal = Calendar.getInstance().apply { time = habitNow }
                val minute = habitCal.get(Calendar.HOUR_OF_DAY) * 60 +
                    habitCal.get(Calendar.MINUTE)
                if (minute != lastHabitListMinute) {
                    lastHabitListMinute = minute
                    refreshHabitListTimes(habitNow)
                }
            }
            // 统计页跨过零点时重算「今天」相关数字。
            val todayKey = habitDateKey
            if (todayKey != lastStatsDateKey) {
                lastStatsDateKey = todayKey
                if (currentTab == 2) renderStats()
            }
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)

        pageStatus = findViewById(R.id.pageStatus)
        pageHabits = findViewById(R.id.pageHabits)
        pageStats = findViewById(R.id.pageStats)
        pageSettings = findViewById(R.id.pageSettings)
        statusScroll = findViewById(R.id.statusScroll)
        tabStatus = findViewById(R.id.tabStatus)
        tabHabits = findViewById(R.id.tabHabits)
        tabStats = findViewById(R.id.tabStats)
        tabSettings = findViewById(R.id.tabSettings)
        tvConnection = findViewById(R.id.tvConnection)
        tvNode = findViewById(R.id.tvNode)
        tvPermissionSummary = findViewById(R.id.tvPermissionSummary)
        ivPermissionChevron = findViewById(R.id.ivPermissionChevron)
        cardSync = findViewById(R.id.cardSync)
        viewSyncDot = findViewById(R.id.viewSyncDot)
        tvSyncStatus = findViewById(R.id.tvSyncStatus)
        tvSyncTime = findViewById(R.id.tvSyncTime)
        tvConfigVersion = findViewById(R.id.tvConfigVersion)
        tvSyncBand = findViewById(R.id.tvSyncBand)
        rowPermissions = findViewById(R.id.rowPermissions)
        settingsScroll = findViewById(R.id.settingsScroll)
        settingsHomeRoot = findViewById(R.id.settingsHomeRoot)
        settingsDetailRoot = findViewById(R.id.settingsDetailRoot)
        settingsDetailTitle = findViewById(R.id.tvSettingsDetailTitle)
        settingsDetailScroll = findViewById(R.id.settingsDetailScroll)
        detailPermissions = findViewById(R.id.detailPermissions)
        detailReminder = findViewById(R.id.detailReminder)
        detailWatch = findViewById(R.id.detailWatch)
        detailDiag = findViewById(R.id.detailDiag)
        tvSettingsReminderSummary = findViewById(R.id.tvSettingsReminderSummary)
        tvSettingsWatchSummary = findViewById(R.id.tvSettingsWatchSummary)
        tvSettingsPermissionSummary = findViewById(R.id.tvSettingsPermissionSummary)
        tvSettingsDiagSummary = findViewById(R.id.tvSettingsDiagSummary)
        tvPermPhoneHeaderState = findViewById(R.id.tvPermPhoneHeaderState)
        tvPermBandHeaderState = findViewById(R.id.tvPermBandHeaderState)
        tvPermNotifyState = findViewById(R.id.tvPermNotifyState)
        tvPermExactAlarmState = findViewById(R.id.tvPermExactAlarmState)
        tvPermBatteryState = findViewById(R.id.tvPermBatteryState)
        tvPermOverlayState = findViewById(R.id.tvPermOverlayState)
        tvPermFullScreenState = findViewById(R.id.tvPermFullScreenState)
        tvPermAutostartState = findViewById(R.id.tvPermAutostartState)
        tvPermDeviceManagerState = findViewById(R.id.tvPermDeviceManagerState)
        tvPermBandNotifyState = findViewById(R.id.tvPermBandNotifyState)
        chevPermNotify = findViewById(R.id.chevPermNotify)
        chevPermExactAlarm = findViewById(R.id.chevPermExactAlarm)
        chevPermBattery = findViewById(R.id.chevPermBattery)
        chevPermOverlay = findViewById(R.id.chevPermOverlay)
        chevPermFullScreen = findViewById(R.id.chevPermFullScreen)
        chevPermDeviceManager = findViewById(R.id.chevPermDeviceManager)
        chevPermBandNotify = findViewById(R.id.chevPermBandNotify)
        tvLog = findViewById(R.id.tvLog)
        todayBarFill = findViewById(R.id.todayBarFill)
        todayBarRest = findViewById(R.id.todayBarRest)
        tvHabitEmpty = findViewById(R.id.tvHabitEmpty)
        habitList = findViewById(R.id.habitList)
        btnVibrateDuration = findViewById(R.id.btnVibrateDuration)
        btnVibrateMode = findViewById(R.id.btnVibrateMode)
        switchOfflineBanner = findViewById(R.id.switchOfflineBanner)
        switchOfflineVibrate = findViewById(R.id.switchOfflineVibrate)
        btnWatchFont = findViewById(R.id.btnWatchFont)
        btnWatchFontSize = findViewById(R.id.btnWatchFontSize)
        btnWatchFontGap = findViewById(R.id.btnWatchFontGap)
        btnWatchDate = findViewById(R.id.btnWatchDate)
        btnBandColor = findViewById(R.id.btnBandColor)
        tvVibrateDurationValue = findViewById(R.id.tvVibrateDurationValue)
        tvVibrateModeValue = findViewById(R.id.tvVibrateModeValue)
        tvWatchFontValue = findViewById(R.id.tvWatchFontValue)
        tvWatchFontSizeValue = findViewById(R.id.tvWatchFontSizeValue)
        tvWatchFontGapValue = findViewById(R.id.tvWatchFontGapValue)
        tvWatchDateValue = findViewById(R.id.tvWatchDateValue)
        tvBandColorValue = findViewById(R.id.tvBandColorValue)
        bandColorDot = findViewById(R.id.bandColorDot)
        logCard = findViewById(R.id.logCard)
        logScroll = findViewById(R.id.logScroll)
        tvLogSummary = findViewById(R.id.tvLogSummary)
        tvLogChevron = findViewById(R.id.tvLogChevron)
        reminderCard = findViewById(R.id.reminderCard)
        watchCard = findViewById(R.id.watchCard)
        statusTitleHeader = findViewById(R.id.statusTitleHeader)
        dividerFont = findViewById(R.id.dividerFont)
        tvWatchHint = findViewById(R.id.tvWatchHint)
        diagCard = findViewById(R.id.diagCard)
        habitCard = findViewById(R.id.habitCard)
        habitScroll = findViewById(R.id.habitScroll)
        habitScrollTrack = findViewById(R.id.habitScrollTrack)
        habitScrollThumb = findViewById(R.id.habitScrollThumb)
        habitScroll.setOnScrollChangeListener { _, _, _, _, _ -> updateHabitScrollbar(show = true) }
        habitScroll.viewTreeObserver.addOnGlobalLayoutListener { updateHabitScrollbar() }
        tvHabitSummary = findViewById(R.id.tvHabitSummary)
        tvVersion = findViewById(R.id.tvVersion)
        entryCheckUpdate = findViewById(R.id.entryCheckUpdate)
        monthCalendar = findViewById(R.id.monthCalendar)
        tvStatsTodayMonth = findViewById(R.id.tvStatsTodayMonth)
        tvStatsTodayDay = findViewById(R.id.tvStatsTodayDay)
        tvStatsMonth = findViewById(R.id.tvStatsMonth)
        btnStatsPrev = findViewById(R.id.btnStatsPrev)
        btnStatsNext = findViewById(R.id.btnStatsNext)
        btnStatsToday = findViewById(R.id.btnStatsToday)
        segCalendar = findViewById(R.id.segCalendar)
        segHabits = findViewById(R.id.segHabits)
        statsChips = findViewById(R.id.statsChips)
        statsChipsScroll = findViewById(R.id.statsChipsScroll)
        statsHabitScroll = findViewById(R.id.statsHabitScroll)
        statsScroll = findViewById(R.id.statsScroll)
        statsHabitList = findViewById(R.id.statsHabitList)
        tvStatsDayTitle = findViewById(R.id.tvStatsDayTitle)
        statsDayList = findViewById(R.id.statsDayList)
        lastStatsDateKey = HabitStore.dateKey(Date())

        tabStatus.setOnClickListener { selectTab(0) }
        tabHabits.setOnClickListener { selectTab(1) }
        tabStats.setOnClickListener { selectTab(2) }
        tabSettings.setOnClickListener { selectTab(3) }
        selectTab(0)

        monthCalendar.onDayClick = { date ->
            statsSelectedKey = HabitStore.dateKey(date)
            renderStats()
        }
        btnStatsPrev.setOnClickListener { shiftStatsMonth(-1) }
        btnStatsNext.setOnClickListener { shiftStatsMonth(1) }
        btnStatsToday.setOnClickListener {
            val cal = Calendar.getInstance()
            statsYear = cal.get(Calendar.YEAR)
            statsMonth = cal.get(Calendar.MONTH)
            statsSelectedKey = HabitStore.dateKey(cal.time)
            renderStats()
        }
        // 0.4.83：打卡日历 / 习惯统计 两个子页面
        // 0.4.84：左右滑动也能切页（日历上横滑也切页，翻月改用 ‹ › 按钮）
        segCalendar.setOnClickListener { setStatsPage(0) }
        segHabits.setOnClickListener { setStatsPage(1) }
        pageStats.bindPages(statsScroll, statsHabitScroll)
        pageStats.excludedView = statsChipsScroll
        pageStats.onPageSelected = { page ->
            if (statsPage != page) {
                statsPage = page
                applySegmentStyles()
                if (page == 1) renderStats()
            }
        }
        pageStats.onSettled = { refreshStatsTodayButton() }
        pageStats.onDragStarted = { btnStatsToday.visibility = View.GONE }
        applySegmentStyles()
        applyWindowInsets()
        tvVersion.text = "tiktik · $currentVersionName"
        ignoredUpdateVersion = getSharedPreferences("tickoff", MODE_PRIVATE)
            .getString(PREF_UPDATE_IGNORED_VERSION, "").orEmpty()

        fontSettingRevealed = getSharedPreferences("tickoff", MODE_PRIVATE)
            .getBoolean(PREF_FONT_SETTING_REVEALED, false)
        applyFontSettingVisibility()
        statusTitleHeader.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    handler.removeCallbacks(revealRunnable)
                    handler.postDelayed(revealRunnable, FONT_SETTING_REVEAL_HOLD_MS)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(revealRunnable)
                }
            }
            // 必须消费事件，否则 View 在 ACTION_DOWN 返回 false 后收不到后续 UP，
            // 轻点一下也会在 5 秒后误触发。
            true
        }
        setupBouncyWordmark()

        btnConnect = findViewById(R.id.btnConnect)
        btnConnect.setOnClickListener { connectToBand() }
        btnSendConfig = findViewById(R.id.btnSendConfig)
        syncBusyView = findViewById(R.id.syncBusyView)
        tvSyncFeedback = findViewById(R.id.tvSyncFeedback)
        btnSendConfig.setOnClickListener { startManualSync() }
        rowPermissions.setOnClickListener {
            if (connState == Conn.OK && node != null) {
                showPermissionSheet()
            } else if (connState == Conn.PENDING) {
                toast("正在连接手环，请稍候")
            } else {
                toast("请先连接手环")
            }
        }
        findViewById<LinearLayout>(R.id.rowSync).setOnClickListener {
            if (!logExpanded) setLogExpanded(true)
            statusScroll.post { statusScroll.fullScroll(View.FOCUS_DOWN) }
        }
        findViewById<LinearLayout>(R.id.btnPermNotify).setOnClickListener {
            onNotificationPermissionTap()
        }
        findViewById<LinearLayout>(R.id.btnPermExactAlarm).setOnClickListener {
            if (!canScheduleExactAlarms()) ensureExactAlarmPermission()
        }
        findViewById<LinearLayout>(R.id.btnPermBattery).setOnClickListener {
            if (!isBatteryExempt()) requestBatteryExemption()
        }
        findViewById<LinearLayout>(R.id.btnPermOverlay).setOnClickListener {
            if (!canDrawOverlays()) openOverlaySettings()
        }
        findViewById<LinearLayout>(R.id.btnPermFullScreen).setOnClickListener {
            if (!canUseFullScreenIntent()) openFullScreenIntentSettings()
        }
        findViewById<LinearLayout>(R.id.btnPermAutostart).setOnClickListener {
            // 0.4.74：系统不提供自启动状态读取，只能提示用户到设置里手动确认。
            toast("系统不提供读取，请在设置里手动确认「自启动」已开启")
            openAppDetails()
        }
        findViewById<LinearLayout>(R.id.btnPermDeviceManager).setOnClickListener {
            requestBandPermission(Permission.DEVICE_MANAGER)
        }
        findViewById<LinearLayout>(R.id.btnPermBandNotify).setOnClickListener {
            requestBandPermission(Permission.NOTIFY)
        }
        findViewById<Button>(R.id.btnAddHabit).setOnClickListener { showHabitDialog(null) }
        btnVibrateDuration.setOnClickListener { showVibrateDurationDialog() }
        btnVibrateMode.setOnClickListener { showVibrateModeDialog() }
        switchOfflineBanner.setOnCheckedChangeListener { _, checked ->
            val current = SettingsStore.load(this)
            if (current.offlineBannerEnabled != checked) {
                SettingsStore.save(this, current.copy(offlineBannerEnabled = checked))
                if (!checked) ReminderBanner.hideAll(this)
                updateSettingsHomeSummaries()
            }
        }
        findViewById<LinearLayout>(R.id.rowOfflineBanner).setOnClickListener {
            switchOfflineBanner.toggle()
        }
        switchOfflineVibrate.setOnCheckedChangeListener { _, checked ->
            val current = SettingsStore.load(this)
            if (current.offlineVibrateEnabled != checked) {
                SettingsStore.save(this, current.copy(offlineVibrateEnabled = checked))
                if (!checked) Notifications.stopReminderVibration(this)
                updateSettingsHomeSummaries()
            }
        }
        findViewById<LinearLayout>(R.id.rowOfflineVibrate).setOnClickListener {
            switchOfflineVibrate.toggle()
        }
        updateReminderSwitches()
        btnWatchFont.setOnClickListener { showWatchFontDialog() }
        btnWatchFontSize.setOnClickListener { showWatchFontSizeDialog() }
        btnWatchFontGap.setOnClickListener { showWatchFontGapDialog() }
        btnWatchDate.setOnClickListener { showWatchDateDialog() }
        btnBandColor.setOnClickListener { showBandColorDialog() }
        findViewById<View>(R.id.btnWearNotify).setOnClickListener { sendWearNotify() }
        findViewById<View>(R.id.btnScheduledNotify).setOnClickListener { scheduleTestReminder() }
        findViewById<View>(R.id.btnLaunchTest).setOnClickListener { testLaunchWearApp() }
        findViewById<View>(R.id.btnDiagClock).setOnClickListener { diagnoseClock() }
        findViewById<Button>(R.id.btnCopyLog).setOnClickListener { copyLog() }
        findViewById<LinearLayout>(R.id.headerLog).setOnClickListener {
            setLogExpanded(!logExpanded)
        }
        findViewById<LinearLayout>(R.id.entryReminder).setOnClickListener {
            openSettingsSubpage("reminder")
        }
        findViewById<LinearLayout>(R.id.entryWatch).setOnClickListener {
            openSettingsSubpage("watch")
        }
        findViewById<LinearLayout>(R.id.entryPermissions).setOnClickListener {
            openSettingsSubpage("permissions")
        }
        findViewById<LinearLayout>(R.id.entryDiag).setOnClickListener {
            openSettingsSubpage("diag")
        }
        entryCheckUpdate.setOnClickListener { manualCheckForUpdate() }
        findViewById<TextView>(R.id.btnSettingsClose).setOnClickListener {
            closeSettingsSubpage()
        }
        updateSettingsHomeSummaries()
        // 内层日志滚动时阻止外层 ScrollView 抢走手势，否则页面只会整体滚动。
        logScroll.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN,
                MotionEvent.ACTION_MOVE ->
                    statusScroll.requestDisallowInterceptTouchEvent(true)
                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL ->
                    statusScroll.requestDisallowInterceptTouchEvent(false)
            }
            false
        }
        setLogExpanded(false)

        initSdk()
        // 稍等一下再探，避免 Wear 服务还没就绪就判成「未连接」。
        pageStatus.postDelayed({ autoDetect() }, 600)
        requestNotificationPermission()
        refreshPhonePermissionUi()
        appendLog("tiktik 手机端已启动")
        appendLog("精确闹钟权限: " + if (canScheduleExactAlarms()) "已授予" else "未授予")
        renderHabits()
        updateVibrateDurationButton()
        updateVibrateModeButton()
        updateWatchFontButton()
        AlarmScheduler.rescheduleAll(this)
        connectToBand()
    }

    override fun onStart() {
        super.onStart()
        // 后台守护没有关闭入口：每次回到 App 都确保服务在跑。
        if (!TickoffService.running) TickoffService.start(this)
    }

    override fun onResume() {
        super.onResume()
        val bg = drainBgLog(this)
        if (bg.isNotEmpty()) {
            for (line in bg.split("\n")) {
                if (line.isNotBlank()) appendBackgroundLog(line)
            }
        }
        renderHabits()
        updateServiceState()
        updateManualSyncUi()
        updateVibrateDurationButton()
        updateVibrateModeButton()
        updateReminderSwitches()
        updateWatchFontButton()
        refreshPhonePermissionUi()
        handler.removeCallbacks(uiRefresher)
        handler.post(uiRefresher)
        // 0.4.89：回到前台时主动查一次手环是否还在线，不再只信旧缓存。
        if (!connecting) refreshConnectionStatus(silent = true)
        handlePendingApkInstallOnResume()
        syncUpdateBounce()
        maybeAutoCheckUpdate()
    }

    /** 后台服务报告断开/恢复时，同步更新状态页、按钮和权限摘要。 */
    private fun syncConnectionFromService() {
        val serviceConnected = TickoffService.running && TickoffService.connected
        val prev = lastServiceConnected
        lastServiceConnected = serviceConnected
        if (prev == null) return
        if (prev && !serviceConnected) {
            node = null
            connecting = false
            setConnection(Conn.ERROR, "未连接")
            tvNode.text = "--"
            clearBandPermissionUi()
            appendLog("手环已断开")
        } else if (!prev && serviceConnected) {
            appendLog("手环连接已恢复")
            refreshConnectionStatus(silent = true)
        }
    }

    /** 主动向穿戴 SDK 查一次节点，按结果刷新连接卡片和手环权限。 */
    private fun refreshConnectionStatus(silent: Boolean = true) {
        val api = nodeApi ?: return
        api.connectedNodes
            .addOnSuccessListener { nodes ->
                val found = nodes.firstOrNull()
                if (found != null) {
                    node = found
                    connecting = false
                    setConnection(Conn.OK, "已连接")
                    tvNode.text = found.name
                    checkPermissions(silent = silent)
                } else {
                    node = null
                    connecting = false
                    setConnection(Conn.ERROR, "未连接")
                    tvNode.text = "--"
                    clearBandPermissionUi()
                    if (TickoffService.running) TickoffService.requestConnect(this)
                }
            }
            .addOnFailureListener { e ->
                if (!silent) appendLog("刷新连接状态失败: ${e.message}")
            }
    }

    override fun onPause() {
        handler.removeCallbacks(uiRefresher)
        handler.removeCallbacks(revealRunnable)
        bouncyWordmark?.settleImmediately()
        // 0.4.71：进最近任务 / 按 Home 后先排一次 3 秒自检。ColorOS 上滑
        // 清掉进程不会触发 onTaskRemoved，靠这个快速看门狗把服务拉回来。
        ServiceWatchdog.schedule(this, ServiceWatchdog.FAST_DELAY_MS)
        super.onPause()
    }

    private fun initSdk() {
        try {
            nodeApi = Wearable.getNodeApi(applicationContext)
            authApi = Wearable.getAuthApi(applicationContext)
            notifyApi = Wearable.getNotifyApi(applicationContext)
            appendLog("穿戴 SDK 初始化成功")
        } catch (e: Throwable) {
            appendLog("穿戴 SDK 初始化失败: ${e.message}")
            setConnection(Conn.ERROR, "SDK 不可用")
        }
    }

    /**
     * 冷启动静默检测：不点按钮也能看到真实状态。
     * 空结果先延迟重试一次（Wear 服务刚起来时容易拿不到节点），
     * 两次都空才显示「未连接」。
     */
    private fun autoDetect(attempt: Int = 0) {
        val api = nodeApi ?: return
        if (connecting || node != null) return
        api.connectedNodes
            .addOnSuccessListener { nodes ->
                if (connecting || node != null) return@addOnSuccessListener
                val found = nodes.firstOrNull()
                if (found != null) {
                    node = found
                    setConnection(Conn.OK, "已连接")
                    tvNode.text = found.name
                    appendLog("启动检测: 已连接 ${found.name}")
                    checkPermissions(silent = true)
                } else if (attempt < 1) {
                    pageStatus.postDelayed({ autoDetect(attempt + 1) }, 1500)
                } else {
                    setConnection(Conn.ERROR, "未连接")
                    tvNode.text = "--"
                    appendLog("启动检测: 未找到已连接的手环")
                }
            }
            .addOnFailureListener { e ->
                appendLog("启动检测失败: ${e.message}")
            }
    }

    private fun connectToBand() {
        val api = nodeApi
        if (api == null) {
            appendLog("穿戴 SDK 未就绪，无法连接手环")
            return
        }
        TickoffService.requestConnect(this)
        if (connecting) return
        connecting = true
        setConnection(Conn.PENDING, "连接中…")

        pageStatus.postDelayed({
            if (connecting) {
                connecting = false
                setConnection(Conn.ERROR, "连接超时")
                appendLog("连接手环超时。请确认小米运动健康正在运行、手环已连接，然后点「连接手环」重试。")
            }
        }, 6000)

        api.connectedNodes
            .addOnSuccessListener { nodes ->
                connecting = false
                val found = nodes.firstOrNull()
                if (found == null) {
                    node = null
                    setConnection(Conn.ERROR, "未连接")
                    tvNode.text = "未找到手环"
                    appendLog("未找到手环。请确认小米运动健康已连接手环，并已安装 tiktik 手环端。")
                    return@addOnSuccessListener
                }
                node = found
                setConnection(Conn.OK, "已连接")
                tvNode.text = found.name
                appendLog("找到手环: ${found.name}")
                checkPermissions()
            }
            .addOnFailureListener { e ->
                connecting = false
                node = null
                setConnection(Conn.ERROR, "连接失败")
                tvNode.text = "--"
                appendLog("获取手环列表失败: ${e.message}")
            }
    }

    /**
     * 手环端授权检查。silent=true 只刷新状态，不主动弹手环授权框。
     */
    private fun checkPermissions(silent: Boolean = false) {
        val api = authApi
        val n = node
        if (api == null || n == null) {
            bandPermissionChecking = false
            clearBandPermissionUi()
            if (!silent) toast("请先连接手环")
            return
        }
        if (bandPermissionChecking) return
        bandPermissionChecking = true
        bandPermissionFailed = false
        updatePermissionSummary()
        val permissions = arrayOf(Permission.DEVICE_MANAGER, Permission.NOTIFY)
        api.checkPermissions(n.id, permissions)
            .addOnSuccessListener { result ->
                bandPermissionChecking = false
                val dm = result?.getOrNull(0) == true
                val notify = result?.getOrNull(1) == true
                applyBandPermissionState(dm, notify)
                appendLog("权限检查: 设备管理=$dm, 通知=$notify")
                // 启动自动检测只显示状态，不主动弹权限申请框。
                if ((!dm || !notify) && !silent) requestPermissions(n)
            }
            .addOnFailureListener { e ->
                bandPermissionChecking = false
                bandPermissionFailed = true
                setBandRowUnknown(tvPermDeviceManagerState, chevPermDeviceManager, "检查失败")
                setBandRowUnknown(tvPermBandNotifyState, chevPermBandNotify, "检查失败")
                updatePermissionSummary()
                updatePermissionSheetRows()
                if (!silent) toast("权限检查失败")
                appendLog("权限检查失败: ${e.message}")
            }
    }

    /** 手环端一次申请两项授权（连接成功后缺权限时调用）。 */
    private fun requestPermissions(n: Node) {
        val api = authApi ?: return
        api.requestPermission(n.id, Permission.DEVICE_MANAGER, Permission.NOTIFY)
            .addOnSuccessListener { granted ->
                val names = granted?.joinToString("、") { it.name } ?: "无"
                val namesSet = granted?.map { it.name }?.toSet().orEmpty()
                applyBandPermissionState(
                    namesSet.contains(Permission.DEVICE_MANAGER.name),
                    namesSet.contains(Permission.NOTIFY.name)
                )
                appendLog("权限申请结果: $names")
            }
            .addOnFailureListener { e ->
                toast("权限申请失败")
                appendLog("权限申请失败: ${e.message}")
                checkPermissions(silent = true)
            }
    }

    /** 点单条手环权限时只申请那一项。 */
    private fun requestBandPermission(permission: Permission) {
        val api = authApi
        val n = node
        if (api == null || n == null) {
            toast("请先连接手环")
            return
        }
        val already = when (permission) {
            Permission.DEVICE_MANAGER -> bandDmGranted
            Permission.NOTIFY -> bandNotifyGranted
            else -> false
        }
        if (already) return
        api.requestPermission(n.id, permission)
            .addOnSuccessListener { granted ->
                val names = granted?.joinToString("、") { it.name } ?: "无"
                appendLog("权限申请结果: $names")
                checkPermissions(silent = true)
            }
            .addOnFailureListener { e ->
                toast("权限申请失败")
                appendLog("权限申请失败: ${e.message}")
            }
    }

    private fun applyBandPermissionState(dm: Boolean, notify: Boolean) {
        bandDmGranted = dm
        bandNotifyGranted = notify
        bandPermissionKnown = true
        bandPermissionFailed = false
        bandPermissionMissing = (if (dm) 0 else 1) + (if (notify) 0 else 1)
        setPermissionRow(tvPermDeviceManagerState, chevPermDeviceManager, dm, "已授予", "去开启")
        setPermissionRow(tvPermBandNotifyState, chevPermBandNotify, notify, "已授予", "去开启")
        updatePermissionSummary()
        updatePermissionSheetRows()
    }

    private fun clearBandPermissionUi() {
        bandDmGranted = false
        bandNotifyGranted = false
        bandPermissionKnown = false
        bandPermissionFailed = false
        bandPermissionMissing = 0
        bandPermissionChecking = false
        setBandRowUnknown(tvPermDeviceManagerState, chevPermDeviceManager, "未连接手环")
        setBandRowUnknown(tvPermBandNotifyState, chevPermBandNotify, "未连接手环")
        updatePermissionSummary()
        updatePermissionSheetRows()
    }

    private fun setPermissionRow(
        state: TextView,
        chevron: ImageView,
        granted: Boolean,
        grantedText: String,
        missingText: String
    ) {
        state.text = if (granted) grantedText else missingText
        state.setTextColor(
            ContextCompat.getColor(this, if (granted) R.color.textSecondary else R.color.text)
        )
        chevron.visibility = if (granted) View.GONE else View.VISIBLE
    }

    private fun setBandRowUnknown(state: TextView, chevron: ImageView, text: String) {
        state.text = text
        state.setTextColor(ContextCompat.getColor(this, R.color.textSecondary))
        chevron.visibility = View.GONE
    }

    private fun notificationGranted(): Boolean {
        val manager = getSystemService(android.app.NotificationManager::class.java)
        val enabled = manager?.areNotificationsEnabled() == true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return enabled && ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        }
        return enabled
    }

    private fun isBatteryExempt(): Boolean =
        getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    private fun canDrawOverlays(): Boolean = Settings.canDrawOverlays(this)

    private fun canUseFullScreenIntent(): Boolean = Notifications.canUseFullScreenIntent(this)

    private fun refreshPhonePermissionUi() {
        val notify = notificationGranted()
        val alarm = canScheduleExactAlarms()
        val battery = isBatteryExempt()
        val overlay = canDrawOverlays()
        val fullScreen = canUseFullScreenIntent()
        setPermissionRow(tvPermNotifyState, chevPermNotify, notify, "已授予", "去开启")
        setPermissionRow(tvPermExactAlarmState, chevPermExactAlarm, alarm, "已授予", "去开启")
        setPermissionRow(tvPermBatteryState, chevPermBattery, battery, "已允许", "去开启")
        setPermissionRow(tvPermOverlayState, chevPermOverlay, overlay, "已授予", "去开启")
        setPermissionRow(tvPermFullScreenState, chevPermFullScreen, fullScreen, "已允许", "去开启")
        tvPermAutostartState.text = "去设置"
        tvPermAutostartState.setTextColor(ContextCompat.getColor(this, R.color.text))
        phonePermissionMissing =
            (if (notify) 0 else 1) + (if (alarm) 0 else 1) + (if (battery) 0 else 1) +
                (if (overlay) 0 else 1) + (if (fullScreen) 0 else 1)
        updatePermissionSummary()
        updatePermissionSheetRows()
    }

    private fun openOverlaySettings() {
        try {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
        } catch (e: Exception) {
            appendLog("打开悬浮窗权限设置失败: ${e.message}")
            openAppDetails()
        }
    }

    private fun openFullScreenIntentSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        try {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                    Uri.parse("package:$packageName")
                )
            )
        } catch (e: Exception) {
            appendLog("打开全屏通知设置失败: ${e.message}")
            openNotificationSettings()
        }
    }

    private fun onNotificationPermissionTap() {
        if (notificationGranted()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                val prefs = getSharedPreferences("tickoff", MODE_PRIVATE)
                val asked = prefs.getBoolean("asked_notification_permission", false)
                val rationale = ActivityCompat.shouldShowRequestPermissionRationale(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                )
                if (!asked || rationale) {
                    prefs.edit().putBoolean("asked_notification_permission", true).apply()
                    ActivityCompat.requestPermissions(
                        this,
                        arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                        100
                    )
                    return
                }
            }
        }
        openNotificationSettings()
    }

    private fun openNotificationSettings() {
        try {
            startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            )
        } catch (e: Exception) {
            appendLog("打开通知设置失败: ${e.message}")
            openAppDetails()
        }
    }

    private fun openAppDetails() {
        try {
            startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName")
                )
            )
        } catch (e: Exception) {
            appendLog("打开应用详情失败: ${e.message}")
        }
    }

    private fun openPermissionSettings() {
        selectTab(3)
        openSettingsSubpage("permissions")
    }

    /** 设置首页入口 → 底部抽屉（提醒 / 表盘 / 权限 / 测试与诊断），设置页留在背景里。 */
    private fun openSettingsSubpage(page: String) {
        settingsSheetDialog?.let { if (it.isShowing) it.dismiss() }
        settingsSubpage = page
        settingsDetailRoot.visibility = View.VISIBLE
        detailPermissions.visibility = if (page == "permissions") View.VISIBLE else View.GONE
        detailReminder.visibility = if (page == "reminder") View.VISIBLE else View.GONE
        detailWatch.visibility = if (page == "watch") View.VISIBLE else View.GONE
        detailDiag.visibility = if (page == "diag") View.VISIBLE else View.GONE
        settingsDetailTitle.text = when (page) {
            "permissions" -> "权限"
            "watch" -> "表盘"
            "diag" -> "测试与诊断"
            else -> "提醒"
        }
        settingsDetailScroll.maxHeight = (resources.displayMetrics.heightPixels * 0.78f).toInt()
        settingsDetailScroll.scrollTo(0, 0)
        if (page == "permissions") {
            refreshPhonePermissionUi()
            checkPermissions(silent = true)
        }
        updateSettingsHomeSummaries()
        (settingsDetailRoot.parent as? ViewGroup)?.removeView(settingsDetailRoot)
        val dialog = showBottomSheetDialog(settingsDetailRoot)
        dialog.setOnDismissListener {
            if (settingsSheetDialog === dialog) onSettingsSheetDismissed()
        }
        settingsSheetDialog = dialog
    }

    /** 关闭设置抽屉（✕ / 点遮罩 / 下拉 / 系统返回都走这里）。 */
    private fun closeSettingsSubpage() {
        val dialog = settingsSheetDialog
        if (dialog != null && dialog.isShowing) {
            dialog.dismiss()
        } else {
            onSettingsSheetDismissed()
        }
    }

    private fun onSettingsSheetDismissed() {
        settingsSheetDialog = null
        (settingsDetailRoot.parent as? ViewGroup)?.removeView(settingsDetailRoot)
        if (settingsSubpage != "home") {
            settingsSubpage = "home"
            updateSettingsHomeSummaries()
        }
    }

    private fun renderHabits() {
        // 手机列表只按今天最早提醒时间升序；手环 0.4.188 起会把
        // 「今天不提醒」的习惯整段排到最后，两端顺序可能不同。
        val habits = HabitStore.sortedByTime(HabitStore.load(this))
        habitList.removeAllViews()
        habitRowViews.clear()
        tvHabitEmpty.visibility = if (habits.isEmpty()) View.VISIBLE else View.GONE

        val today = Date()
        val todayCal = Calendar.getInstance().apply { time = today }
        lastHabitListDateKey = HabitStore.dateKey(today)
        lastHabitListMinute = todayCal.get(Calendar.HOUR_OF_DAY) * 60 +
            todayCal.get(Calendar.MINUTE)
        for (habit in habits) {
            val row = layoutInflater.inflate(R.layout.item_habit, habitList, false)
            val nameView = row.findViewById<TextView>(R.id.tvHabitName)
            val timeView = row.findViewById<TextView>(R.id.tvHabitTime)
            val sep1View = row.findViewById<TextView>(R.id.tvHabitSep1)
            val timesCountView = row.findViewById<TextView>(R.id.tvHabitTimesCount)
            val sep2View = row.findViewById<TextView>(R.id.tvHabitSep2)
            val daysView = row.findViewById<TextView>(R.id.tvHabitDays)
            val enabledSwitch = row.findViewById<androidx.appcompat.widget.SwitchCompat>(
                R.id.switchHabitEnabled
            )
            val holder = HabitRowViews(
                nameView, timeView, sep1View, timesCountView, sep2View, daysView,
                enabledSwitch, habit
            )
            habitRowViews.add(holder)
            fun bindRow(item: Habit) {
                holder.habit = item
                bindHabitRow(holder, item, Date())
            }
            bindRow(habit)
            row.setOnClickListener { showHabitDialog(holder.habit) }
            enabledSwitch.setOnCheckedChangeListener(null)
            enabledSwitch.isChecked = habit.enabled
            enabledSwitch.setOnCheckedChangeListener { _, checked ->
                // 只就地更新这一行和顶部统计，不重建列表，否则开关视图被替换、动画播不出来。
                val updated = setHabitEnabled(holder.habit, checked)
                    ?: return@setOnCheckedChangeListener
                bindRow(updated)
            }
            habitList.addView(row)
        }
        updateHabitHeader(habits)
        // 统计页正显示时，完成事件 / 习惯增删改后跟着刷新。
        if (currentTab == 2) renderStats()
        habitScroll.post { updateHabitScrollbar() }
    }

    /**
     * 刷新习惯列表右侧的滚动进度条：滑块高度按可见比例，位置按滚动进度。
     * 平时隐藏，只在 [show] = true（正在滚动）时显示，停手 900ms 后自动隐藏。
     */
    private fun updateHabitScrollbar(show: Boolean = false) {
        if (!::habitScroll.isInitialized || !::habitScrollTrack.isInitialized ||
            !::habitScrollThumb.isInitialized
        ) return
        val child = habitScroll.getChildAt(0)
        val viewport = habitScroll.height
        val content = child?.height ?: 0
        if (viewport <= 0 || content <= viewport + 1) {
            habitScroll.removeCallbacks(habitScrollHideRunnable)
            habitScrollTrack.visibility = View.INVISIBLE
            habitScrollThumb.visibility = View.INVISIBLE
            return
        }
        val trackH = habitScrollTrack.height
        if (trackH <= 0) return
        val minThumb = dp(32).coerceAtMost(trackH)
        val thumbH = ((viewport.toFloat() / content) * trackH)
            .toInt()
            .coerceIn(minThumb, trackH)
        val lp = habitScrollThumb.layoutParams
        if (lp.height != thumbH) {
            lp.height = thumbH
            habitScrollThumb.layoutParams = lp
        }
        val maxScroll = (content - viewport).coerceAtLeast(1)
        val maxTravel = (trackH - thumbH).coerceAtLeast(0)
        habitScrollThumb.translationY =
            habitScroll.scrollY.toFloat() / maxScroll * maxTravel
        if (show) {
            habitScrollTrack.visibility = View.VISIBLE
            habitScrollThumb.visibility = View.VISIBLE
            habitScroll.removeCallbacks(habitScrollHideRunnable)
            habitScroll.postDelayed(habitScrollHideRunnable, 900)
        }
    }

    private fun bindHabitRow(holder: HabitRowViews, item: Habit, today: Date) {
        val normalColor = ContextCompat.getColor(this, R.color.text)
        val disabledColor = ContextCompat.getColor(this, R.color.textDisabled)
        val itemColor = if (item.enabled) normalColor else disabledColor
        holder.nameView.text = if (item.enabled) item.name else item.name + "（已关闭）"
        holder.nameView.setTextColor(itemColor)
        holder.daysView.text = HabitStore.daysLabel(item.days).ifEmpty { "未设置" }
        holder.daysView.setTextColor(itemColor)
        bindHabitTime(holder, item, today)
    }

    private fun bindHabitTime(holder: HabitRowViews, item: Habit, today: Date) {
        val info = habitListTime(item, today)
        val itemColor = ContextCompat.getColor(
            this,
            if (item.enabled) R.color.text else R.color.textDisabled
        )
        holder.timeView.setTextColor(itemColor)
        holder.timesCountView.setTextColor(itemColor)
        holder.timeView.text = info.text
        if (info.count > 1) {
            holder.timesCountView.text = "共 ${info.count} 次"
            holder.timesCountView.visibility = View.VISIBLE
            holder.sep1View.visibility = View.VISIBLE
        } else {
            holder.timesCountView.visibility = View.GONE
            holder.sep1View.visibility = View.GONE
        }
    }

    private fun refreshHabitListTimes(now: Date) {
        for (holder in habitRowViews) {
            bindHabitTime(holder, holder.habit, now)
        }
    }

    /**
     * 列表左侧显示的时间：
     * 1. 今天当前时间之后最近的、未完成且未跳过的时段；
     * 2. 今天没有可显示的时段（全过/全完成/今天不提醒/已关闭）时，
     *    显示下一个提醒日的第一个时段。
     * count 是所显示那一天的总时段数，用于「共 N 次」。
     */
    private fun habitListTime(habit: Habit, today: Date): HabitListTime {
        val cal = Calendar.getInstance().apply { time = today }
        val nowMinutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        if (habit.enabled && HabitStore.isDueOn(habit, today)) {
            val slots = HabitStore.slotsForDate(habit, today)
            val upcoming = slots.firstOrNull { slot ->
                slot.hour * 60 + slot.minute >= nowMinutes &&
                    !HabitStore.isSlotDone(habit, today, slot.id) &&
                    !HabitStore.isSlotSkipped(habit, today, slot.id)
            }
            if (upcoming != null) {
                return HabitListTime(
                    HabitStore.formatTime(upcoming.hour, upcoming.minute),
                    slots.size
                )
            }
        }
        if (habit.days.isNotEmpty()) {
            for (offset in 1..7) {
                val nextCal = Calendar.getInstance().apply {
                    time = today
                    add(Calendar.DAY_OF_YEAR, offset)
                }
                val nextDate = nextCal.time
                val dayIdx = HabitStore.dayIndex(nextDate)
                if (!habit.days.contains(dayIdx)) continue
                val slots = HabitStore.slotsForDay(habit, dayIdx)
                val first = slots.firstOrNull() ?: continue
                return HabitListTime(
                    HabitStore.formatTime(first.hour, first.minute),
                    slots.size
                )
            }
        }
        return HabitListTime(HabitStore.formatTime(habit.hour, habit.minute), 1)
    }

    private fun updateHabitHeader(habits: List<Habit>) {
        var due = 0
        var done = 0
        val today = Date()
        for (habit in habits) {
            if (HabitStore.isDueOn(habit, today)) {
                due++
                if (HabitStore.isDoneToday(this, habit)) done++
            }
        }
        tvHabitSummary.text = when {
            habits.isEmpty() -> "还没有习惯"
            due > 0 -> "今天 $done/$due 已完成 · ${habits.size} 个习惯"
            else -> "今天没有安排 · ${habits.size} 个习惯"
        }
        // 进度条用两段 weight：完成一段白色，剩余一段留空露出轨道色。
        val fill = if (due > 0) done.coerceIn(0, due) else 0
        val rest = if (due > 0) due - fill else 1
        (todayBarFill.layoutParams as? LinearLayout.LayoutParams)?.let {
            it.weight = fill.toFloat()
            todayBarFill.layoutParams = it
        }
        (todayBarRest.layoutParams as? LinearLayout.LayoutParams)?.let {
            it.weight = rest.toFloat()
            todayBarRest.layoutParams = it
        }
    }

    // ==================== 统计页 ====================

    private fun shiftStatsMonth(delta: Int) {
        if (statsYear == 0) {
            val cal = Calendar.getInstance()
            statsYear = cal.get(Calendar.YEAR)
            statsMonth = cal.get(Calendar.MONTH)
        }
        var year = statsYear
        var month = statsMonth + delta
        if (month < 0) {
            month = 11
            year -= 1
        }
        if (month > 11) {
            month = 0
            year += 1
        }
        statsYear = year
        statsMonth = month
        statsSelectedKey = null
        renderStats()
    }

    private fun renderStats() {
        val habits = HabitStore.load(this)
        val today = Date()
        val todayKey = HabitStore.dateKey(today)
        val todayCal = Calendar.getInstance().apply { time = today }
        if (statsYear == 0) {
            statsYear = todayCal.get(Calendar.YEAR)
            statsMonth = todayCal.get(Calendar.MONTH)
            statsSelectedKey = todayKey
        }

        // 被筛选的习惯可能已经被删除。
        if (statsFilterHabitId != null && habits.none { it.id == statsFilterHabitId }) {
            statsFilterHabitId = null
        }
        val filterHabit = statsFilterHabitId?.let { id -> habits.firstOrNull { it.id == id } }

        tvStatsMonth.text = "${statsYear}年${statsMonth + 1}月"
        // 0.4.78：今天的日期挪到标题栏右上角，只显示「月 / 日」，日历里不再单独标记。
        tvStatsTodayMonth.text = (todayCal.get(Calendar.MONTH) + 1).toString()
        tvStatsTodayDay.text = todayCal.get(Calendar.DAY_OF_MONTH).toString()
        val isCurrentMonth = todayCal.get(Calendar.YEAR) == statsYear &&
            todayCal.get(Calendar.MONTH) == statsMonth
        // 0.4.80：只有「本月 + 选中今天」时隐藏；翻到别的月份或在本月点了别的日期都显示。
        // 0.4.83：习惯统计页不显示「今」按钮。
        btnStatsToday.visibility =
            if (statsPage == 0 && !(isCurrentMonth && statsSelectedKey == todayKey)) {
                View.VISIBLE
            } else {
                View.GONE
            }

        val cells = HashMap<String, Stats.DayCell>()
        val daysInMonth = Calendar.getInstance().apply {
            clear()
            set(statsYear, statsMonth, 1)
        }.getActualMaximum(Calendar.DAY_OF_MONTH)
        for (day in 1..daysInMonth) {
            val cal = Calendar.getInstance().apply {
                clear()
                set(statsYear, statsMonth, day)
            }
            val key = HabitStore.dateKey(cal.time)
            cells[key] = if (filterHabit != null) {
                Stats.DayCell(
                    Stats.habitState(filterHabit, cal.time),
                    Stats.displayRatio(filterHabit, cal.time)
                )
            } else {
                Stats.dayCell(habits, cal.time, todayKey)
            }
        }
        monthCalendar.setMonth(statsYear, statsMonth, todayKey, statsSelectedKey, cells)

        val sortedHabits = HabitStore.sortedByTime(habits)
        renderStatsChips(sortedHabits)
        renderHabitStats(sortedHabits)
        renderStatsDay(habits, filterHabit, todayKey)
    }

    /** 0.4.86：切换统计页的两个子页面（0 = 打卡日历，1 = 习惯统计），由 pager 做跟手/吸附。 */
    private fun setStatsPage(page: Int) {
        val clamped = page.coerceIn(0, 1)
        statsPage = clamped
        applySegmentStyles()
        btnStatsToday.visibility = View.GONE
        if (clamped == 1) renderStats()
        pageStats.setCurrentPage(clamped, animate = true)
    }

    /** 拖动/吸附结束：按当前页刷新「今」按钮。 */
    private fun refreshStatsTodayButton() {
        btnStatsToday.visibility =
            if (statsPage == 0 && shouldShowStatsTodayButton()) View.VISIBLE else View.GONE
    }

    private fun shouldShowStatsTodayButton(): Boolean {
        val cal = Calendar.getInstance()
        if (cal.get(Calendar.YEAR) != statsYear || cal.get(Calendar.MONTH) != statsMonth) return true
        return statsSelectedKey != HabitStore.dateKey(cal.time)
    }

    private fun applySegmentStyles() {
        styleSegment(segCalendar, statsPage == 0)
        styleSegment(segHabits, statsPage == 1)
    }

    private fun styleSegment(view: TextView, selected: Boolean) {
        if (selected) {
            view.setBackgroundResource(R.drawable.bg_segment_selected)
            view.setTextColor(ContextCompat.getColor(this, R.color.white))
            view.typeface = Typeface.DEFAULT_BOLD
        } else {
            view.setBackgroundResource(0)
            view.setTextColor(ContextCompat.getColor(this, R.color.textSecondary))
            view.typeface = Typeface.DEFAULT
        }
    }

    /** 0.4.83：习惯统计页；0.5.21：每个习惯改为三栏指标（当前连续 / 累计完成 / 最长连续）。 */
    private fun renderHabitStats(habits: List<Habit>) {
        statsHabitList.removeAllViews()
        if (habits.isEmpty()) {
            statsHabitList.addView(TextView(this).apply {
                text = "还没有习惯"
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(context, R.color.textSecondary))
                setPadding(0, dp(28), 0, dp(28))
            })
            return
        }
        val today = Date()
        val dimColor = Color.parseColor("#B8B8B8")
        val valueColor = ContextCompat.getColor(this, R.color.text)
        val labelColor = ContextCompat.getColor(this, R.color.textTertiary)
        val dividerColor = Color.parseColor("#EDEDED")
        for (habit in habits) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.habit_card_bg)
                setPadding(dp(16), dp(16), dp(16), dp(16))
            }
            row.addView(TextView(this).apply {
                text = habit.name
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text))
            })
            val current = Stats.currentStreak(habit, today)
            val longest = Stats.longestStreak(habit, today)
            val grid = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            fun addMetric(value: Int, unit: String, label: String, first: Boolean) {
                val colColor = if (current == 0) dimColor else valueColor
                val col = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    if (!first) setPadding(dp(12), 0, 0, 0)
                }
                val valueRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.BOTTOM
                }
                valueRow.addView(TextView(this).apply {
                    text = value.toString()
                    textSize = 22f
                    typeface = Typeface.DEFAULT_BOLD
                    letterSpacing = -0.01f
                    includeFontPadding = false
                    setTextColor(colColor)
                })
                val unitLp = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(2) }
                valueRow.addView(TextView(this).apply {
                    text = unit
                    textSize = 11.5f
                    typeface = Typeface.DEFAULT_BOLD
                    includeFontPadding = false
                    setTextColor(colColor)
                }, unitLp)
                col.addView(valueRow)
                val labelLp = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(3) }
                col.addView(TextView(this).apply {
                    text = label
                    textSize = 11f
                    setTextColor(labelColor)
                }, labelLp)
                grid.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            fun addDivider() {
                grid.addView(View(this).apply {
                    setBackgroundColor(dividerColor)
                }, LinearLayout.LayoutParams(dp(1), dp(28)).apply {
                    gravity = Gravity.CENTER_VERTICAL
                })
            }
            addMetric(current, "天", "当前连续", true)
            addDivider()
            addMetric(habit.totalDone, "次", "累计完成", false)
            addDivider()
            addMetric(longest, "天", "最长连续", false)
            val gridLp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
            row.addView(grid, gridLp)
            statsHabitList.addView(
                row,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(12) }
            )
        }
    }

    private fun renderStatsChips(habits: List<Habit>) {
        statsChips.removeAllViews()
        addStatsChip("全部", statsFilterHabitId == null) { setStatsFilter(null) }
        for (habit in habits) {
            addStatsChip(habit.name, statsFilterHabitId == habit.id) {
                setStatsFilter(habit.id)
            }
        }
    }

    private fun addStatsChip(label: String, selected: Boolean, onClick: () -> Unit) {
        val chip = TextView(this).apply {
            text = label
            textSize = 13f
            setTextColor(
                ContextCompat.getColor(
                    this@MainActivity,
                    if (selected) R.color.onPrimary else R.color.textSecondary
                )
            )
            setBackgroundResource(
                if (selected) R.drawable.chip_bg_selected else R.drawable.chip_bg
            )
            setPadding(dp(14), dp(7), dp(14), dp(7))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        if (statsChips.childCount > 0) lp.marginStart = dp(8)
        statsChips.addView(chip, lp)
    }

    private fun setStatsFilter(id: String?) {
        statsFilterHabitId = id
        renderStats()
    }

    private fun renderStatsDay(habits: List<Habit>, filterHabit: Habit?, todayKey: String) {
        statsDayList.removeAllViews()
        val key = statsSelectedKey
        if (key == null) {
            tvStatsDayTitle.text = "当天详情"
            addStatsDayRow("点上面的日期查看当天完成情况", null)
            return
        }
        val date = HabitStore.parseDateKey(key) ?: Date()
        val cal = Calendar.getInstance().apply { time = date }
        val weekdayNames = arrayOf("一", "二", "三", "四", "五", "六", "日")
        tvStatsDayTitle.text =
            "${cal.get(Calendar.MONTH) + 1}月${cal.get(Calendar.DAY_OF_MONTH)}日 · 周" +
            weekdayNames[HabitStore.dayIndex(date)]

        if (key > todayKey) {
            addStatsDayRow("还没到这一天", null)
            return
        }

        val entries = if (filterHabit != null) {
            if (!Stats.isScheduled(filterHabit, date)) {
                emptyList()
            } else {
                val slots = HabitStore.slotsForDay(filterHabit, HabitStore.dayIndex(date))
                val state = Stats.habitState(filterHabit, date)
                val doneIds = HabitStore.doneSlotIdsOn(filterHabit, date)
                val done = slots.count { doneIds.contains(it.id) }
                listOf(
                    Stats.DayEntry(
                        habit = filterHabit,
                        done = if (state == Stats.STATE_FULL) slots.size else done,
                        total = slots.size,
                        state = state
                    )
                )
            }
        } else {
            Stats.dayEntries(habits, date)
        }

        if (entries.isEmpty()) {
            addStatsDayRow("这天没有安排", null)
            return
        }
        for (entry in entries) {
            val status = when (entry.state) {
                Stats.STATE_FULL -> "已完成"
                Stats.STATE_PARTIAL -> "完成 ${entry.done}/${entry.total} 时段"
                else -> "未完成"
            }
            addStatsDayRow(entry.habit.name, status)
        }
    }

    private fun addStatsDayRow(name: String, status: String?) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(6))
        }
        val nameView = TextView(this).apply {
            text = name
            textSize = 14f
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
            )
        }
        row.addView(nameView)
        if (status != null) {
            val statusView = TextView(this).apply {
                text = status
                textSize = 13f
                setTextColor(
                    ContextCompat.getColor(this@MainActivity, R.color.textSecondary)
                )
            }
            row.addView(statusView)
        }
        statsDayList.addView(row)
    }

    // ===== 底部抽屉（习惯编辑 / 按天时间编辑）=====

    private fun sheetGrabber(): View = View(this).apply {
        background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_sheet_handle)
        layoutParams = LinearLayout.LayoutParams(dp(36), dp(4)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = dp(10)
            bottomMargin = dp(2)
        }
    }

    private fun sheetCloseButton(onClick: () -> Unit): TextView = TextView(this).apply {
        text = "✕"
        textSize = 13f
        gravity = Gravity.CENTER
        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.textSecondary))
        background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_icon_circle)
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    private fun sheetHeader(
        title: String,
        subtitle: String? = null,
        onClose: () -> Unit
    ): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(20), dp(8), dp(20), dp(12))
        val texts = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
        }
        texts.addView(TextView(this@MainActivity).apply {
            text = title
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text))
        })
        if (!subtitle.isNullOrEmpty()) {
            texts.addView(TextView(this@MainActivity).apply {
                text = subtitle
                textSize = 13f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.textSecondary))
            }, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(3) })
        }
        addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(sheetCloseButton(onClose), LinearLayout.LayoutParams(dp(30), dp(30)))
    }

    private fun sheetButton(
        text: String,
        primary: Boolean,
        onClick: () -> Unit
    ): TextView = TextView(this).apply {
        this.text = text
        textSize = 15f
        gravity = Gravity.CENTER
        if (primary) {
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.onPrimary))
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.btn_primary)
        } else {
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text))
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.btn_secondary)
        }
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
    }

    private fun sheetFooter(
        onCancel: () -> Unit,
        onSave: () -> Unit,
        saveText: String = "保存"
    ): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(View(this@MainActivity).apply {
                setBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.sheetDivider))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
            val row = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(18), dp(12), dp(18), dp(18))
            }
            row.addView(
                sheetButton("取消", false, onCancel),
                LinearLayout.LayoutParams(0, dp(46), 1f)
            )
            row.addView(
                sheetButton(saveText, true, onSave),
                LinearLayout.LayoutParams(0, dp(46), 1.5f).apply { leftMargin = dp(10) }
            )
            addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }

    private fun showBottomSheetDialog(root: View, dimAmount: Float = 0.42f): Dialog {
        val dialog = BottomSheetDialog(root, dimAmount)
        // 全屏透明容器：底部放弹窗本体，上面一层透明点击区负责点遮罩关闭，
        // 弹窗本体可以在容器内完整地从屏幕底部滑入 / 滑出，不会被窗口边界裁掉。
        val container = FrameLayout(this)
        val scrimTap = View(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            isClickable = true
            setOnClickListener { dialog.dismiss() }
        }
        container.addView(scrimTap, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ))
        container.addView(root, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        ))
        dialog.setContentView(container)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setGravity(Gravity.BOTTOM)
            // 关闭系统默认弹窗动画，进出场由 BottomSheetDialog 自己驱动；遮罩完全由代码控制。
            setWindowAnimations(R.style.TickoffSheetAnimation)
            setDimAmount(0f)
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bottom = insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom
            v.updatePadding(bottom = bottom)
            insets
        }
        dialog.prepareSheet()
        dialog.show()
        ViewCompat.requestApplyInsets(root)
        return dialog
    }

    /**
     * 底部抽屉对话框：
     * - 打开时从屏幕底部滑入、遮罩渐变；关闭（取消 / 保存 / ✕ / 点遮罩 / 返回）时向下滑出、遮罩淡出。
     * - 只有顶部拖拽条和标题区可以按住往下拖（内容区和按钮区不响应）；
     *   松手时下拉超过弹窗高度约 1/4 或快速下滑则关闭，否则平滑回弹。
     */
    private inner class BottomSheetDialog(
        private val sheet: View,
        private val targetDim: Float
    ) : Dialog(this@MainActivity) {
        private var dismissing = false
        private var dragging = false
        private var dragStartX = 0f
        private var dragStartY = 0f
        private var dragBaseTranslation = 0f
        private var animator: ValueAnimator? = null
        private var velocityTracker: VelocityTracker? = null
        private var currentDim = 0f
        private val touchSlop = ViewConfiguration.get(this@MainActivity).scaledTouchSlop
        private val dismissFlingPxPerSec = dp(800).toFloat()

        fun prepareSheet() {
            sheet.translationY = resources.displayMetrics.heightPixels.toFloat()
            applyDim(0f)
            val group = sheet as? ViewGroup
            if (group != null && group.childCount >= 2) {
                // child 0 = 拖拽条，child 1 = 标题区（含关闭按钮，按钮自身点击仍生效）。
                attachDrag(group.getChildAt(0))
                attachDrag(group.getChildAt(1))
            }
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

        private fun attachDrag(view: View) {
            view.setOnTouchListener { _, event -> handleDragTouch(event) }
        }

        private fun handleDragTouch(event: MotionEvent): Boolean {
            if (dismissing) return true
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    cancelAnimator()
                    dragStartX = event.rawX
                    dragStartY = event.rawY
                    dragBaseTranslation = sheet.translationY
                    dragging = false
                    velocityTracker?.recycle()
                    velocityTracker = VelocityTracker.obtain()
                    velocityTracker?.addMovement(event)
                }
                MotionEvent.ACTION_MOVE -> {
                    velocityTracker?.addMovement(event)
                    val dy = event.rawY - dragStartY
                    val dx = event.rawX - dragStartX
                    if (!dragging && dy > touchSlop && dy > abs(dx)) {
                        dragging = true
                    }
                    if (dragging) {
                        val h = sheet.height.coerceAtLeast(1).toFloat()
                        val ty = (dragBaseTranslation + dy).coerceAtLeast(0f)
                        sheet.translationY = ty
                        applyDim(targetDim * (1f - ty / h).coerceIn(0f, 1f))
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    velocityTracker?.addMovement(event)
                    var vY = 0f
                    if (event.actionMasked == MotionEvent.ACTION_UP) {
                        velocityTracker?.computeCurrentVelocity(1000)
                        vY = velocityTracker?.yVelocity ?: 0f
                    }
                    velocityTracker?.recycle()
                    velocityTracker = null
                    if (dragging) {
                        dragging = false
                        val h = sheet.height.coerceAtLeast(1).toFloat()
                        val dy = sheet.translationY
                        val shouldDismiss = event.actionMasked == MotionEvent.ACTION_UP &&
                            (dy > h * 0.25f || vY > dismissFlingPxPerSec)
                        if (shouldDismiss) {
                            startDismissAnimation()
                        } else {
                            animateSheet(0f, targetDim, 200L, DecelerateInterpolator(1.5f))
                        }
                    }
                }
                else -> return true
            }
            return true
        }

        override fun dismiss() {
            if (dismissing) return
            val activity = this@MainActivity
            if (!isShowing || sheet.height <= 0 || !sheet.isAttachedToWindow ||
                activity.isFinishing || activity.isDestroyed
            ) {
                cancelAnimator()
                velocityTracker?.recycle()
                velocityTracker = null
                dismissing = true
                finishDismiss()
                return
            }
            startDismissAnimation()
        }

        private fun startDismissAnimation() {
            if (dismissing) return
            dismissing = true
            dragging = false
            velocityTracker?.recycle()
            velocityTracker = null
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

    /**
     * 数字键盘时间选择器（T2）：大号 HH : MM + 九宫格。
     * 点小时 / 分钟切换输入位，输满两位自动跳到下一位；取消不改原值。
     */
    private fun showTimePickerSheet(
        subtitle: String,
        initialHour: Int,
        initialMinute: Int,
        onConfirm: (Int, Int) -> Unit
    ) {
        var hour = initialHour.coerceIn(0, 23)
        var minute = initialMinute.coerceIn(0, 59)
        var activeField = 0 // 0 = 小时，1 = 分钟
        var inputBuffer = ""

        lateinit var dialog: Dialog
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_bottom_sheet)
        }
        root.addView(sheetGrabber())
        root.addView(sheetHeader("选择时间", subtitle) { dialog.dismiss() })

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(2), dp(18), dp(18))
        }

        fun makeSegment(caption: String): Triple<LinearLayout, TextView, TextView> {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
            }
            val num = TextView(this).apply {
                textSize = 32f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                includeFontPadding = false
            }
            val cap = TextView(this).apply {
                text = caption
                textSize = 10f
                letterSpacing = 0.12f
                gravity = Gravity.CENTER
            }
            box.addView(num, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
            box.addView(cap, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2) })
            return Triple(box, num, cap)
        }

        val timeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(2), 0, dp(10))
        }
        val (hourBox, hourNum, hourCap) = makeSegment("小时")
        val (minuteBox, minuteNum, minuteCap) = makeSegment("分钟")
        val colon = TextView(this).apply {
            text = ":"
            textSize = 28f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text))
        }
        timeRow.addView(hourBox, LinearLayout.LayoutParams(dp(104), dp(64)))
        timeRow.addView(colon, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            leftMargin = dp(10)
            rightMargin = dp(10)
            bottomMargin = dp(8)
        })
        timeRow.addView(minuteBox, LinearLayout.LayoutParams(dp(104), dp(64)))
        body.addView(timeRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        val colorText = ContextCompat.getColor(this@MainActivity, R.color.text)
        val colorWhite = ContextCompat.getColor(this@MainActivity, R.color.white)
        val colorCapInactive = ContextCompat.getColor(this@MainActivity, R.color.textTertiary)
        val colorCapActive = ContextCompat.getColor(this@MainActivity, R.color.keySegCapActive)

        fun fieldDisplay(field: Int): String {
            if (field == activeField && inputBuffer.isNotEmpty()) return inputBuffer
            val value = if (field == 0) hour else minute
            return value.toString().padStart(2, '0')
        }

        fun refreshDisplay() {
            hourNum.text = fieldDisplay(0)
            minuteNum.text = fieldDisplay(1)
            val hourActive = activeField == 0
            hourBox.background = ContextCompat.getDrawable(
                this@MainActivity,
                if (hourActive) R.drawable.bg_key_seg_active else R.drawable.bg_key_seg
            )
            minuteBox.background = ContextCompat.getDrawable(
                this@MainActivity,
                if (hourActive) R.drawable.bg_key_seg else R.drawable.bg_key_seg_active
            )
            hourNum.setTextColor(if (hourActive) colorWhite else colorText)
            minuteNum.setTextColor(if (hourActive) colorText else colorWhite)
            hourCap.setTextColor(if (hourActive) colorCapActive else colorCapInactive)
            minuteCap.setTextColor(if (hourActive) colorCapInactive else colorCapActive)
        }

        fun commitBuffer() {
            if (inputBuffer.isEmpty()) return
            val value = inputBuffer.toIntOrNull() ?: 0
            if (activeField == 0) hour = value.coerceIn(0, 23) else minute = value.coerceIn(0, 59)
            inputBuffer = ""
        }

        fun pressDigit(digit: Int) {
            if (inputBuffer.isEmpty()) {
                if (activeField == 0) {
                    // 小时首位 3–9 时没有合法两位数，直接当作 03–09 并跳到分钟。
                    if (digit > 2) {
                        hour = digit.coerceIn(0, 23)
                        activeField = 1
                    } else {
                        inputBuffer = digit.toString()
                    }
                } else {
                    // 分钟首位 6–9 同理直接当作 06–09。
                    if (digit > 5) {
                        minute = digit
                    } else {
                        inputBuffer = digit.toString()
                    }
                }
                refreshDisplay()
                return
            }
            val candidate = (inputBuffer + digit.toString()).toIntOrNull() ?: 0
            if (activeField == 0) {
                hour = candidate.coerceIn(0, 23)
                inputBuffer = ""
                activeField = 1
            } else {
                minute = candidate.coerceIn(0, 59)
                inputBuffer = ""
            }
            refreshDisplay()
        }

        fun setActiveField(field: Int) {
            if (activeField == field) return
            commitBuffer()
            activeField = field
            inputBuffer = ""
            refreshDisplay()
        }

        hourBox.setOnClickListener { setActiveField(0) }
        minuteBox.setOnClickListener { setActiveField(1) }

        val pad = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val rows = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
            listOf("清空", "0", "✕")
        )
        for ((rowIndex, rowKeys) in rows.withIndex()) {
            // 关闭基线对齐：否则 清空 / ✕ 因为字号不同会被下移几像素，
            // 底边超出固定高度行被裁掉，看起来像被底部白色区域盖住。
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                isBaselineAligned = false
            }
            for ((colIndex, key) in rowKeys.withIndex()) {
                val isDelete = key == "✕"
                val isFn = key == "清空" || isDelete
                val keyView = TextView(this).apply {
                    text = key
                    textSize = when {
                        isDelete -> 17f
                        isFn -> 14f
                        else -> 20f
                    }
                    typeface = when {
                        isDelete -> Typeface.DEFAULT_BOLD
                        isFn -> Typeface.DEFAULT
                        else -> Typeface.DEFAULT_BOLD
                    }
                    gravity = Gravity.CENTER
                    setTextColor(
                        ContextCompat.getColor(
                            this@MainActivity,
                            if (isFn) R.color.textSecondary else R.color.text
                        )
                    )
                    background = ContextCompat.getDrawable(
                        this@MainActivity,
                        if (isFn) R.drawable.bg_time_key_fn else R.drawable.bg_time_key
                    )
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        when (key) {
                            "清空" -> {
                                inputBuffer = ""
                                if (activeField == 0) hour = 0 else minute = 0
                                refreshDisplay()
                            }
                            "✕" -> {
                                if (inputBuffer.isNotEmpty()) {
                                    inputBuffer = inputBuffer.dropLast(1)
                                } else if (activeField == 0) {
                                    hour = 0
                                } else {
                                    minute = 0
                                }
                                refreshDisplay()
                            }
                            else -> pressDigit(key.toInt())
                        }
                    }
                }
                row.addView(keyView, LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                    leftMargin = if (colIndex == 0) 0 else dp(4)
                    rightMargin = if (colIndex == 2) 0 else dp(4)
                })
            }
            pad.addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = if (rowIndex == 0) 0 else dp(7) })
        }
        body.addView(pad, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        // 去掉键盘下方提示文字；内容仍可滚动（矮屏 / 大字体时兜底），
        // 用 WRAP_CONTENT 让 ScrollView 自己按可用高度适配，不再手工限高导致底排被裁。
        val bodyScroll = ScrollView(this).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            addView(body, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        root.addView(bodyScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        val onConfirmClick = {
            commitBuffer()
            val h = hour
            val m = minute
            dialog.dismiss()
            onConfirm(h, m)
        }
        root.addView(sheetFooter({ dialog.dismiss() }, onConfirmClick, "确定"))
        refreshDisplay()
        dialog = showBottomSheetDialog(root)
    }

    private fun showHabitDialog(existing: Habit?) {
        fun timeText(hour: Int, minute: Int): String =
            HabitStore.formatTime(hour, minute)

        fun cloneSlot(slot: ReminderSlot): ReminderSlot =
            ReminderSlot(slot.id, slot.hour, slot.minute)

        fun cloneList(list: List<ReminderSlot>): MutableList<ReminderSlot> =
            list.map { cloneSlot(it) }.toMutableList()

        fun sorted(list: MutableList<ReminderSlot>): MutableList<ReminderSlot> {
            list.sortWith(compareBy({ it.hour * 60 + it.minute }, { it.id }))
            return list
        }

        fun summary(list: List<ReminderSlot>): String =
            list.sortedBy { it.hour * 60 + it.minute }
                .joinToString(" / ") { timeText(it.hour, it.minute) }

        fun hasDuplicate(list: List<ReminderSlot>): Boolean =
            list.groupBy { it.hour * 60 + it.minute }.any { it.value.size > 1 }

        fun slotsSame(a: List<ReminderSlot>, b: List<ReminderSlot>): Boolean {
            val aa = a.sortedBy { it.hour * 60 + it.minute }.map { it.hour to it.minute }
            val bb = b.sortedBy { it.hour * 60 + it.minute }.map { it.hour to it.minute }
            return aa == bb
        }

        val dayNames = arrayOf("一", "二", "三", "四", "五", "六", "日")
        val dayFullNames = arrayOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

        val selectedDays = BooleanArray(7) { day ->
            existing?.days?.contains(day) ?: true
        }
        val daySlots = mutableMapOf<Int, MutableList<ReminderSlot>>()
        val defaultSlots = mutableListOf<ReminderSlot>()
        var initialPerDay = false
        var initialMulti = false

        if (existing == null) {
            defaultSlots.add(ReminderSlot(HabitStore.newSlotId(), 13, 0))
            for (i in 0..6) {
                daySlots[i] = mutableListOf(ReminderSlot(HabitStore.newSlotId(), 13, 0))
            }
        } else {
            val selected = existing.days
                .filter { it in 0..6 }
                .sorted()
                .ifEmpty { (0..6).toList() }
            val existingLists = mutableMapOf<Int, MutableList<ReminderSlot>>()
            for (day in selected) {
                existingLists[day] = HabitStore.slotsForDay(existing, day)
                    .map { cloneSlot(it) }
                    .toMutableList()
            }
            val baseList = existingLists[selected.first()]
                ?: mutableListOf(ReminderSlot(HabitStore.newSlotId(), 13, 0))
            defaultSlots.addAll(baseList.map { cloneSlot(it) })
            for (i in 0..6) {
                val list = existingLists[i]
                if (list != null) {
                    daySlots[i] = list.map { cloneSlot(it) }.toMutableList()
                } else {
                    // 未选中的星期先不生成时间。用户后来勾选时再从当前
                    // 默认时间复制，避免拿到打开弹窗时的旧默认值。
                    daySlots.remove(i)
                }
            }
            initialPerDay = selected.size > 1 && selected.any { day ->
                !slotsSame(
                    existingLists[selected.first()].orEmpty(),
                    existingLists[day].orEmpty()
                )
            }
            // 任意一个勾选日原本就有多个时段，就默认打开「一天多次打卡」。
            initialMulti = selected.any { (existingLists[it]?.size ?: 0) > 1 }
        }

        var perDayMode = initialPerDay
        var renderDefaultTimes: () -> Unit = {}
        var renderDayRows: () -> Unit = {}
        var updateScrollHeight: () -> Unit = {}

        fun nextFreeSlot(list: List<ReminderSlot>): ReminderSlot {
            val last = list.sortedWith(
                compareBy({ it.hour * 60 + it.minute }, { it.id })
            ).lastOrNull()
            val used = mutableSetOf<Int>()
            for (slot in list) used.add(slot.hour * 60 + slot.minute)
            // 新时段默认接在最后一个时间后 1 小时；被占用时向后找空位。
            var minute = if (last == null) {
                13 * 60
            } else {
                last.hour * 60 + last.minute + 60
            }
            // 不绕回凌晨：否则新时段会排到最前面，减少次数时
            // 反而把原来最晚的时段删掉。
            if (minute > 23 * 60 + 59) minute = 23 * 60 + 59
            var guard = 0
            while (used.contains(minute) && guard < 1440) {
                minute = (minute + 1) % 1440
                guard += 1
            }
            return ReminderSlot(HabitStore.newSlotId(), minute / 60, minute % 60)
        }

        fun keepFirstSlot(list: MutableList<ReminderSlot>) {
            if (list.size <= 1) return
            val first = list.sortedWith(
                compareBy({ it.hour * 60 + it.minute }, { it.id })
            ).first()
            list.clear()
            list.add(cloneSlot(first))
        }

        fun firstSelectedDay(): Int? = (0..6).firstOrNull { selectedDays[it] }

        /**
         * 从统一时间切到按天时，把顶部时间复制到每个勾选日。
         * 相同时间复用该天原有的 slot id，避免今天已完成的记录丢失。
         */
        fun applyDefaultsToDays() {
            sorted(defaultSlots)
            for (i in 0..6) {
                if (!selectedDays[i]) continue
                val existingDay = daySlots.getOrPut(i) { mutableListOf() }
                val usedIds = mutableSetOf<String>()
                val merged = mutableListOf<ReminderSlot>()
                for (d in defaultSlots) {
                    val match = existingDay.firstOrNull {
                        it.hour == d.hour && it.minute == d.minute &&
                            !usedIds.contains(it.id)
                    }
                    var id = match?.id ?: HabitStore.newSlotId()
                    if (usedIds.contains(id)) id = HabitStore.newSlotId()
                    usedIds.add(id)
                    merged.add(ReminderSlot(id, d.hour, d.minute))
                }
                daySlots[i] = merged
            }
        }

        // ---- 底部抽屉外壳 ----
        lateinit var dialog: Dialog
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_bottom_sheet)
        }
        root.addView(sheetGrabber())
        root.addView(sheetHeader(if (existing == null) "添加习惯" else "编辑习惯") { dialog.dismiss() })

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), 0, dp(18), dp(12))
        }
        val scroll = ScrollView(this).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(body, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        fun label(text: String): TextView = TextView(this).apply {
            this.text = text
            textSize = 12f
            letterSpacing = 0.04f
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.textSecondary))
        }

        fun boldValue(text: String): TextView = TextView(this).apply {
            this.text = text
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text))
        }

        // 习惯名称
        val nameHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        nameHeader.addView(label("习惯名称"), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        body.addView(nameHeader, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        val etName = EditText(this).apply {
            hint = "例如：喝水"
            inputType = InputType.TYPE_CLASS_TEXT
            setText(existing?.name ?: "")
            textSize = 16f
            maxLines = 1
            minHeight = dp(48)
            gravity = Gravity.CENTER_VERTICAL
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_soft_input)
            setPadding(dp(14), 0, dp(14), 0)
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text))
            setHintTextColor(ContextCompat.getColor(this@MainActivity, R.color.textTertiary))
        }
        body.addView(etName, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(48)
        ).apply { topMargin = dp(6) })

        // 重复
        val daysHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        daysHeader.addView(label("重复"), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val tvDaysValue = boldValue("每天")
        daysHeader.addView(tvDaysValue)
        body.addView(daysHeader, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(14) })

        val daysRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val chips = arrayOfNulls<TextView>(7)
        for (i in 0..6) {
            val chip = TextView(this).apply {
                text = dayNames[i]
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColorStateList(this@MainActivity, R.color.day_chip_text))
                background = ContextCompat.getDrawable(this@MainActivity, R.drawable.day_chip_sheet_bg)
                isClickable = true
                isFocusable = true
                isSelected = selectedDays[i]
            }
            chips[i] = chip
            daysRow.addView(chip, LinearLayout.LayoutParams(0, dp(40), 1f).apply {
                leftMargin = if (i == 0) 0 else dp(3)
                rightMargin = if (i == 6) 0 else dp(3)
            })
        }
        body.addView(daysRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(7) })

        // 提醒时间
        val timeHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        timeHeader.addView(label("提醒时间"), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val tvTimeCount = boldValue("1 次")
        timeHeader.addView(tvTimeCount)
        body.addView(timeHeader, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(14) })

        val timeHint = TextView(this).apply {
            textSize = 12f
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.textSecondary))
            visibility = View.GONE
        }
        body.addView(timeHint, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(4) })

        val defaultTimesContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(defaultTimesContainer, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        val dayTimesContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(dayTimesContainer, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        // 更多设置
        body.addView(label("更多设置"), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(14) })

        fun optionRow(
            title: String,
            hint: String,
            checked: Boolean,
            onChange: (Boolean) -> Unit
        ): Pair<LinearLayout, SwitchCompat> {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(11), 0, dp(11))
            }
            val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(TextView(this).apply {
                text = title
                textSize = 15f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text))
            })
            texts.addView(TextView(this).apply {
                text = hint
                textSize = 12f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.textSecondary))
            }, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2) })
            row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val sw = SwitchCompat(this).apply {
                isChecked = checked
                thumbTintList = ContextCompat.getColorStateList(this@MainActivity, R.color.switch_thumb_tint)
                trackTintList = ContextCompat.getColorStateList(this@MainActivity, R.color.switch_track_tint)
            }
            row.addView(sw, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(10) })
            sw.setOnCheckedChangeListener { _, value -> onChange(value) }
            return row to sw
        }

        val moreCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_soft_card)
            setPadding(dp(14), 0, dp(14), 0)
        }
        val (multiRow, cbMulti) = optionRow(
            "一天多次打卡",
            "同一天可添加多个提醒时段",
            initialMulti
        ) { checked ->
            if (!checked) {
                // 关闭一天多次后只保留每天的第一次时间，避免保存时
                // 还带着已经被隐藏的旧时段。
                keepFirstSlot(defaultSlots)
                for (i in 0..6) {
                    daySlots[i]?.let { keepFirstSlot(it) }
                }
            }
            renderDefaultTimes()
            renderDayRows()
            updateScrollHeight()
        }
        moreCard.addView(multiRow)
        moreCard.addView(View(this).apply {
            setBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.optionDivider))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
        val (perDayRow, cbPerDay) = optionRow(
            "按天设置不同时间",
            "例如周三单独改为 20:00",
            initialPerDay
        ) { checked ->
            perDayMode = checked
            if (checked) {
                // 从统一时间切到按天时，把顶部时间复制到每个勾选日；
                // 相同时间复用各天原有的 slot id，保住今天的完成记录。
                applyDefaultsToDays()
            } else {
                // 取消按天后顶部恢复统一时间编辑；先取第一个勾选日
                // 当前的时间，避免顶部显示与即将保存的内容不一致。
                val first = firstSelectedDay()
                val list = first?.let { daySlots[it] }
                if (!list.isNullOrEmpty()) {
                    defaultSlots.clear()
                    defaultSlots.addAll(list.map { cloneSlot(it) })
                    sorted(defaultSlots)
                }
            }
            renderDefaultTimes()
            renderDayRows()
            updateScrollHeight()
        }
        moreCard.addView(perDayRow)
        body.addView(moreCard, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(7) })

        if (existing != null) {
            val deleteBtn = TextView(this).apply {
                text = "删除习惯"
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.textSecondary))
                background = ContextCompat.getDrawable(this@MainActivity, R.drawable.btn_outline)
                isClickable = true
                isFocusable = true
                setOnClickListener { confirmDelete(existing) { dialog.dismiss() } }
            }
            body.addView(deleteBtn, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44)
            ).apply { topMargin = dp(14) })
        }

        // ---- 动态渲染 ----
        fun refreshDaysValue() {
            val ds = (0..6).filter { selectedDays[it] }
            tvDaysValue.text = if (ds.isEmpty()) "未选择" else HabitStore.daysLabel(ds)
        }

        fun updateTimeHeader() {
            if (perDayMode) {
                tvTimeCount.text = "按天"
                val multiple = cbMulti.isChecked
                timeHint.visibility = if (multiple) View.GONE else View.VISIBLE
                timeHint.text = "具体时间请在下方每天行里编辑"
            } else {
                tvTimeCount.text = defaultSlots.size.toString() + " 次"
                timeHint.visibility = View.GONE
            }
        }

        fun pickDefaultTime(slotId: String) {
            val target = defaultSlots.firstOrNull { it.id == slotId } ?: return
            showTimePickerSheet("修改时间", target.hour, target.minute) { hour, minute ->
                if (defaultSlots.any {
                        it.id != slotId && it.hour == hour && it.minute == minute
                    }
                ) {
                    toast("这个时间已经添加过了")
                } else {
                    val index = defaultSlots.indexOfFirst { it.id == slotId }
                    if (index >= 0 && (target.hour != hour || target.minute != minute)) {
                        // 改时间等于换了一个时段：用新 id，避免沿用
                        // 旧时间今天已经写入的完成记录。
                        defaultSlots[index] = ReminderSlot(HabitStore.newSlotId(), hour, minute)
                    }
                    sorted(defaultSlots)
                    renderDefaultTimes()
                    updateTimeHeader()
                    updateScrollHeight()
                }
            }
        }

        fun openDayEditor(day: Int) {
            val current = daySlots.getOrPut(day) { cloneList(defaultSlots) }
            showSlotListEditor(
                dayFullNames[day] + "提醒时间",
                current,
                cbMulti.isChecked
            ) { updated ->
                daySlots[day] = updated
                renderDayRows()
                renderDefaultTimes()
                updateScrollHeight()
            }
        }

        renderDefaultTimes = {
            defaultTimesContainer.removeAllViews()
            if (!cbMulti.isChecked) keepFirstSlot(defaultSlots)
            if (defaultSlots.isEmpty()) {
                defaultSlots.add(ReminderSlot(HabitStore.newSlotId(), 13, 0))
            }
            sorted(defaultSlots)
            if (!perDayMode) {
                for (slot in defaultSlots) {
                    val currentId = slot.id
                    val showX = cbMulti.isChecked && defaultSlots.size > 1
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_time_row)
                        isClickable = true
                        isFocusable = true
                        setPadding(dp(14), 0, if (showX) dp(7) else dp(14), 0)
                        setOnClickListener { pickDefaultTime(currentId) }
                    }
                    row.addView(TextView(this).apply {
                        text = timeText(slot.hour, slot.minute)
                        textSize = 16f
                        typeface = Typeface.DEFAULT_BOLD
                        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text))
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    if (showX) {
                        val del = TextView(this).apply {
                            text = "✕"
                            textSize = 12f
                            gravity = Gravity.CENTER
                            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.textSecondary))
                            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_time_x)
                            isClickable = true
                            isFocusable = true
                            setOnClickListener {
                                defaultSlots.removeAll { it.id == currentId }
                                renderDefaultTimes()
                                updateTimeHeader()
                                updateScrollHeight()
                            }
                        }
                        row.addView(del, LinearLayout.LayoutParams(dp(34), dp(34)))
                    }
                    defaultTimesContainer.addView(row, LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(50)
                    ).apply { topMargin = dp(6) })
                }
                if (cbMulti.isChecked) {
                    val add = TextView(this).apply {
                        text = "＋ 添加时段"
                        textSize = 14f
                        typeface = Typeface.DEFAULT_BOLD
                        gravity = Gravity.CENTER
                        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text))
                        background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_add_time)
                        isClickable = true
                        isFocusable = true
                        setOnClickListener {
                            // 点添加先让用户选时间，确认后才加入，取消不加默认值。
                            val suggestion = nextFreeSlot(defaultSlots)
                            showTimePickerSheet(
                                "添加新时段",
                                suggestion.hour,
                                suggestion.minute
                            ) { hour, minute ->
                                if (defaultSlots.any { it.hour == hour && it.minute == minute }) {
                                    toast("这个时间已经添加过了")
                                } else {
                                    defaultSlots.add(ReminderSlot(HabitStore.newSlotId(), hour, minute))
                                    sorted(defaultSlots)
                                    renderDefaultTimes()
                                    updateTimeHeader()
                                    updateScrollHeight()
                                }
                            }
                        }
                    }
                    defaultTimesContainer.addView(add, LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(46)
                    ).apply { topMargin = dp(6) })
                }
            }
            updateTimeHeader()
        }

        renderDayRows = {
            dayTimesContainer.removeAllViews()
            if (!perDayMode || !cbPerDay.isChecked) {
                dayTimesContainer.visibility = View.GONE
            } else {
                dayTimesContainer.visibility = View.VISIBLE
                for (i in 0..6) {
                    if (!selectedDays[i]) continue
                    val list = daySlots.getOrPut(i) { cloneList(defaultSlots) }
                    if (!cbMulti.isChecked) keepFirstSlot(list)
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    val dayLabel = TextView(this).apply {
                        text = dayFullNames[i]
                        textSize = 14f
                        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.textSecondary))
                    }
                    row.addView(dayLabel, LinearLayout.LayoutParams(
                        dp(44), ViewGroup.LayoutParams.WRAP_CONTENT
                    ))
                    val summaryText = if (cbMulti.isChecked) {
                        list.size.toString() + " 次 · " + summary(list)
                    } else {
                        summary(list)
                    }
                    val box = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_time_box)
                        isClickable = true
                        isFocusable = true
                        setPadding(dp(14), 0, dp(12), 0)
                        setOnClickListener { openDayEditor(i) }
                    }
                    box.addView(TextView(this).apply {
                        text = summaryText
                        textSize = 15f
                        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text))
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    box.addView(TextView(this).apply {
                        text = "›"
                        textSize = 18f
                        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.chevronGray))
                    }, LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { leftMargin = dp(6) })
                    row.addView(box, LinearLayout.LayoutParams(0, dp(48), 1f))
                    dayTimesContainer.addView(row, LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = dp(6) })
                }
            }
            updateTimeHeader()
        }

        // 星期 chip 点击
        for (i in 0..6) {
            chips[i]?.setOnClickListener { v ->
                selectedDays[i] = !selectedDays[i]
                v.isSelected = selectedDays[i]
                if (selectedDays[i] && daySlots[i].isNullOrEmpty()) {
                    // 按天模式下，新勾选的星期沿用其他勾选日的时间，
                    // 避免它拿到顶部那份已经隐藏的旧模板。
                    val source = if (perDayMode) {
                        (0..6).firstOrNull { it != i && selectedDays[it] }
                            ?.let { daySlots[it] }
                    } else {
                        null
                    }
                    daySlots[i] = if (source.isNullOrEmpty()) {
                        cloneList(defaultSlots)
                    } else {
                        source.map {
                            ReminderSlot(HabitStore.newSlotId(), it.hour, it.minute)
                        }.toMutableList()
                    }
                }
                refreshDaysValue()
                renderDayRows()
                renderDefaultTimes()
                updateScrollHeight()
            }
        }

        val maxScroll = (resources.displayMetrics.heightPixels - dp(200)).coerceAtLeast(dp(200))
        val screenWidth = resources.displayMetrics.widthPixels
        updateScrollHeight = {
            body.measure(
                View.MeasureSpec.makeMeasureSpec(screenWidth, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            val h = body.measuredHeight.coerceIn(dp(120), maxScroll)
            val lp = scroll.layoutParams as LinearLayout.LayoutParams
            if (lp.height != h) {
                lp.height = h
                scroll.layoutParams = lp
            }
        }

        refreshDaysValue()
        renderDefaultTimes()
        renderDayRows()
        updateTimeHeader()
        updateScrollHeight()

        // ---- 底部按钮与保存 ----
        val onSave = save@{
            val name = etName.text.toString().trim()
            val days = mutableListOf<Int>()
            for (i in 0..6) {
                if (selectedDays[i]) days.add(i)
            }
            when {
                name.isEmpty() -> {
                    toast("请填写习惯名称")
                    return@save
                }
                days.isEmpty() -> {
                    toast("至少选择一天")
                    return@save
                }
            }

            sorted(defaultSlots)
            if (defaultSlots.isEmpty()) {
                toast("至少需要一个提醒时间")
                return@save
            }
            if (hasDuplicate(defaultSlots)) {
                toast("默认时间里不能有重复时间")
                return@save
            }

            val perDay = cbPerDay.isChecked
            val multi = cbMulti.isChecked
            val saved = mutableMapOf<Int, List<ReminderSlot>>()
            for (day in days) {
                val list = if (perDay) {
                    cloneList(daySlots[day] ?: defaultSlots)
                } else {
                    uniformSlotsFor(daySlots[day].orEmpty(), defaultSlots)
                }
                // 关闭一天多次时，无论界面上还残留什么，只保存一次。
                if (!multi) keepFirstSlot(list)
                sorted(list)
                if (list.isEmpty()) {
                    toast(dayFullNames[day] + "至少需要一个时间")
                    return@save
                }
                if (hasDuplicate(list)) {
                    toast(dayFullNames[day] + "有重复时间")
                    return@save
                }
                saved[day] = list.map { cloneSlot(it) }
            }

            val firstSlot = saved[days.first()]?.firstOrNull()
                ?: defaultSlots.first()
            val habit = if (existing == null) {
                Habit(
                    id = "h_" + System.currentTimeMillis(),
                    name = name,
                    hour = firstSlot.hour,
                    minute = firstSlot.minute,
                    days = days,
                    enabled = true,
                    dayReminders = saved,
                    createdAt = System.currentTimeMillis()
                )
            } else {
                existing.copy(
                    name = name,
                    hour = firstSlot.hour,
                    minute = firstSlot.minute,
                    days = days,
                    dayReminders = saved
                )
            }
            HabitStore.upsert(this, habit)
            if (habit.enabled) {
                // 编辑但仍启用时保留已经存在的稍后闹钟；只重排下一次常规闹钟。
                AlarmScheduler.cancelRegular(this, habit.id)
                AlarmScheduler.scheduleNext(this, habit)
            } else {
                // 停用视为取消所有时段的稍后。
                AlarmScheduler.cancel(this, habit)
                SnoozeStore.removeHabit(this, habit.id)
            }
            TickoffService.requestSendConfigCoalesced(this)
            renderHabits()
            appendLog(
                "已保存习惯: ${habit.name} " +
                    HabitStore.timeSummary(habit) +
                    " · " + HabitStore.daysLabel(habit.days)
            )
            dialog.dismiss()
            hintManualSync()
        }

        root.addView(sheetFooter({ dialog.dismiss() }, onSave))
        dialog = showBottomSheetDialog(root)
    }

    private fun uniformSlotsFor(
        dayList: List<ReminderSlot>,
        defaults: List<ReminderSlot>
    ): MutableList<ReminderSlot> {
        val result = mutableListOf<ReminderSlot>()
        val usedIds = mutableSetOf<String>()
        for (d in defaults.sortedBy { it.hour * 60 + it.minute }) {
            val match = dayList.firstOrNull {
                it.hour == d.hour && it.minute == d.minute && !usedIds.contains(it.id)
            }
            var id = match?.id ?: d.id
            if (usedIds.contains(id)) id = HabitStore.newSlotId()
            usedIds.add(id)
            result.add(ReminderSlot(id, d.hour, d.minute))
        }
        return result
    }

    private fun showSlotListEditor(
        title: String,
        initial: List<ReminderSlot>,
        allowMultiple: Boolean,
        onSave: (MutableList<ReminderSlot>) -> Unit
    ) {
        fun cloneSlot(slot: ReminderSlot): ReminderSlot =
            ReminderSlot(slot.id, slot.hour, slot.minute)

        fun timeText(hour: Int, minute: Int): String =
            HabitStore.formatTime(hour, minute)

        fun sort(list: MutableList<ReminderSlot>): MutableList<ReminderSlot> {
            list.sortWith(compareBy({ it.hour * 60 + it.minute }, { it.id }))
            return list
        }

        fun hasDuplicate(list: List<ReminderSlot>): Boolean =
            list.groupBy { it.hour * 60 + it.minute }.any { it.value.size > 1 }

        val working = initial.map { cloneSlot(it) }.toMutableList()

        fun nextFreeSlot(): ReminderSlot {
            val last = sort(working).lastOrNull()
            val used = mutableSetOf<Int>()
            for (slot in working) used.add(slot.hour * 60 + slot.minute)
            var minute = if (last == null) {
                13 * 60
            } else {
                last.hour * 60 + last.minute + 60
            }
            // 不绕回凌晨：否则新时段会排到最前面，减少次数时
            // 反而把原来最晚的时段删掉。
            if (minute > 23 * 60 + 59) minute = 23 * 60 + 59
            var guard = 0
            while (used.contains(minute) && guard < 1440) {
                minute = (minute + 1) % 1440
                guard += 1
            }
            return ReminderSlot(HabitStore.newSlotId(), minute / 60, minute % 60)
        }

        fun keepFirst() {
            if (working.size <= 1) return
            val first = sort(working).first()
            working.clear()
            working.add(cloneSlot(first))
        }

        if (!allowMultiple) keepFirst()

        lateinit var dialog: Dialog
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_bottom_sheet)
        }
        root.addView(sheetGrabber())

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(12))
        }
        val headerTexts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        headerTexts.addView(TextView(this).apply {
            text = title
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text))
        })
        val subtitleView = TextView(this).apply {
            text = "已添加 " + working.size + " 个时间"
            textSize = 13f
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.textSecondary))
        }
        headerTexts.addView(subtitleView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(3) })
        header.addView(headerTexts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(sheetCloseButton { dialog.dismiss() }, LinearLayout.LayoutParams(dp(30), dp(30)))
        root.addView(header)

        val flow = FlowLayout(this).apply {
            horizontalSpacing = dp(8)
            verticalSpacing = dp(8)
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), 0, dp(18), dp(12))
        }
        body.addView(flow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        val hint = TextView(this).apply {
            text = if (allowMultiple) "点时间可以修改，点 ✕ 移除这个时段。" else "点时间可以修改。"
            textSize = 12f
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.textSecondary))
        }
        body.addView(hint, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(14) })

        val scroll = ScrollView(this).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(body, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        val maxScroll = (resources.displayMetrics.heightPixels - dp(240)).coerceAtLeast(dp(160))
        val screenWidth = resources.displayMetrics.widthPixels
        fun updateScrollHeight() {
            body.measure(
                View.MeasureSpec.makeMeasureSpec(screenWidth, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            val h = body.measuredHeight.coerceIn(dp(90), maxScroll)
            val lp = scroll.layoutParams as LinearLayout.LayoutParams
            if (lp.height != h) {
                lp.height = h
                scroll.layoutParams = lp
            }
        }

        fun render() {
            flow.removeAllViews()
            if (!allowMultiple) keepFirst()
            if (working.isEmpty()) {
                working.add(ReminderSlot(HabitStore.newSlotId(), 8, 0))
            }
            sort(working)
            for (slot in working) {
                val currentId = slot.id
                val hasX = allowMultiple && working.size > 1
                val pill = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_time_pill)
                    setPadding(dp(14), 0, if (hasX) dp(6) else dp(14), 0)
                }
                val tv = TextView(this).apply {
                    text = timeText(slot.hour, slot.minute)
                    textSize = 15f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER_VERTICAL
                    setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text))
                    setOnClickListener {
                        val target = working.firstOrNull { it.id == currentId }
                            ?: return@setOnClickListener
                        showTimePickerSheet("修改时间", target.hour, target.minute) { hour, minute ->
                            if (working.any {
                                    it.id != currentId &&
                                        it.hour == hour &&
                                        it.minute == minute
                                }
                            ) {
                                toast("这个时间已经添加过了")
                            } else {
                                val index = working.indexOfFirst { it.id == currentId }
                                if (index >= 0 &&
                                    (target.hour != hour || target.minute != minute)
                                ) {
                                    // 改时间等于换了一个时段：用新 id。
                                    working[index] =
                                        ReminderSlot(HabitStore.newSlotId(), hour, minute)
                                }
                                sort(working)
                                render()
                            }
                        }
                    }
                }
                pill.addView(tv, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                ))
                if (hasX) {
                    val x = TextView(this).apply {
                        text = "✕"
                        textSize = 11f
                        gravity = Gravity.CENTER
                        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.textSecondary))
                        background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_time_pill_x)
                        isClickable = true
                        isFocusable = true
                        setOnClickListener {
                            working.removeAll { it.id == currentId }
                            render()
                        }
                    }
                    pill.addView(x, LinearLayout.LayoutParams(dp(28), dp(28)).apply { leftMargin = dp(8) })
                }
                flow.addView(pill, ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(42)
                ))
            }
            if (allowMultiple) {
                val add = TextView(this).apply {
                    text = "＋ 添加时间"
                    textSize = 14f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text))
                    background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_time_pill_add)
                    setPadding(dp(14), 0, dp(14), 0)
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        // 点添加先让用户选时间，确认后才加入，取消不加默认值。
                        val suggestion = nextFreeSlot()
                        showTimePickerSheet(
                            "添加新时段",
                            suggestion.hour,
                            suggestion.minute
                        ) { hour, minute ->
                            if (working.any { it.hour == hour && it.minute == minute }) {
                                toast("这个时间已经添加过了")
                            } else {
                                working.add(ReminderSlot(HabitStore.newSlotId(), hour, minute))
                                sort(working)
                                render()
                            }
                        }
                    }
                }
                flow.addView(add, ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(42)
                ))
            }
            subtitleView.text = "已添加 " + working.size + " 个时间"
            updateScrollHeight()
        }

        val onSaveClick = save@{
            sort(working)
            if (working.isEmpty()) {
                toast("至少需要一个时间")
                return@save
            }
            if (hasDuplicate(working)) {
                toast("同一天不能有重复时间")
                return@save
            }
            onSave(working.map { cloneSlot(it) }.toMutableList())
            dialog.dismiss()
        }

        root.addView(sheetFooter({ dialog.dismiss() }, onSaveClick))
        render()
        dialog = showBottomSheetDialog(root)
    }

    /** 列表行右侧开关：暂停/恢复习惯提醒，保留习惯本身和完成记录。 */
    private fun setHabitEnabled(habit: Habit, enabled: Boolean): Habit? {
        // 连续快速点击时闭包里的 habit 可能是旧状态，必须以存储里的最新值为准，
        // 否则第二次点击会被误判为「没变化」而不保存，列表刷新后开关弹回。
        val latest = HabitStore.get(this, habit.id) ?: habit
        if (latest.enabled == enabled) return latest
        val updated = latest.copy(enabled = enabled)
        HabitStore.upsert(this, updated)
        if (updated.enabled) {
            // 恢复启用：重排下一次常规闹钟。
            AlarmScheduler.cancelRegular(this, updated.id)
            AlarmScheduler.scheduleNext(this, updated)
        } else {
            // 停用视为取消所有时段的稍后。
            AlarmScheduler.cancel(this, updated)
            SnoozeStore.removeHabit(this, updated.id)
        }
        TickoffService.requestSendConfigCoalesced(this)
        updateHabitHeader(HabitStore.load(this))
        appendLog((if (updated.enabled) "已启用习惯: " else "已暂停习惯: ") + updated.name)
        hintManualSync()
        return updated
    }

    private fun confirmDelete(habit: Habit, onDeleted: (() -> Unit)? = null) {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(dialogTitleView("删除习惯"))
        root.addView(dialogDivider())
        root.addView(
            TextView(this).apply {
                text = "确定删除「${habit.name}」？删除后今天的记录也会一起清掉。"
                textSize = 14f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.textSecondary))
                setLineSpacing(dp(3).toFloat(), 1f)
                setPadding(dp(20), dp(16), dp(20), dp(4))
            }
        )
        val dlg = AlertDialog.Builder(this)
            .setView(root)
            .setPositiveButton("删除") { _, _ ->
                HabitStore.delete(this, habit.id)
                AlarmScheduler.cancel(this, habit)
                SnoozeStore.removeHabit(this, habit.id)
                // 只清被删除习惯的 pending，其他未处理的提醒必须保留。
                ReminderState.remove(this, habit.id)
                Notifications.cancelHabitReminders(this, habit)
                TickoffService.requestSendConfigCoalesced(this)
                renderHabits()
                appendLog("已删除习惯: ${habit.name}")
                hintManualSync()
                onDeleted?.invoke()
            }
            .setNegativeButton("取消", null)
            .create()
        dlg.show()
        styleDialog(dlg)
    }

    private fun updateServiceState() {
        val sync = SyncStore.load(this)
        val now = System.currentTimeMillis()
        val textColor = ContextCompat.getColor(this, R.color.text)
        val secondaryColor = ContextCompat.getColor(this, R.color.textSecondary)
        val tertiaryColor = ContextCompat.getColor(this, R.color.textTertiary)

        // 同步状态判定沿用原逻辑；版本号统一显示四位（HabitStore.displayVersion）。
        val syncText: String
        when {
            sync.lastSendError.isNotEmpty() -> syncText = "发送失败"
            sync.lastSentVersion <= 0 -> syncText = "尚未发送"
            !sync.lastAckOk && sync.lastAckVersion >= sync.lastSentVersion -> syncText = "应用失败"
            sync.lastAckTag.isNotEmpty() && sync.lastAckTag == sync.lastSentTag -> syncText = "已同步"
            sync.lastBandTag.isNotEmpty() && sync.lastBandTag == sync.lastSentTag -> syncText = "已同步"
            sync.lastAckVersion >= sync.lastSentVersion && sync.lastAckVersion > 0 -> syncText = "已送达"
            sync.lastSentAt > 0 && now - sync.lastSentAt > 15_000L -> syncText = "未确认"
            else -> syncText = "等待确认"
        }
        val manual = SyncStore.loadManualSync(this)
        var shownSync = syncText
        when {
            manual.state == SyncStore.MANUAL_WAITING -> shownSync = "同步中…"
            manual.state == SyncStore.MANUAL_FAILED &&
                now - manual.finishedAt <= MANUAL_FAILED_VISIBLE_MS -> shownSync = "未确认"
            manual.state == SyncStore.MANUAL_OK &&
                now - manual.finishedAt <= MANUAL_OK_VISIBLE_MS -> shownSync = "已同步"
        }

        val hasSent = sync.lastSentVersion > 0
        val confirmed = shownSync == "已同步" || shownSync == "已送达"
        val fail = shownSync == "未确认" || shownSync == "发送失败" || shownSync == "应用失败"
        val unsent = shownSync == "尚未发送"

        // 顶行：● / ○ + 状态文案 + 送达/发出时间。
        tvSyncStatus.text = shownSync
        tvSyncStatus.setTextColor(if (unsent) tertiaryColor else textColor)
        viewSyncDot.setBackgroundResource(
            when {
                unsent -> R.drawable.dot_hollow_gray
                confirmed -> R.drawable.dot_filled
                else -> R.drawable.dot_hollow
            }
        )
        if (hasSent && sync.lastSentAt > 0) {
            tvSyncTime.text = "· ${hmFormat.format(Date(sync.lastSentAt))} ${if (confirmed) "送达" else "发出"}"
            tvSyncTime.visibility = View.VISIBLE
        } else {
            tvSyncTime.visibility = View.GONE
        }

        // 中间：大号配置版本号（最近一次成功发出的配置）。
        if (hasSent) {
            tvConfigVersion.text = "#${HabitStore.displayVersion(sync.lastSentVersion)}"
            tvConfigVersion.setTextColor(textColor)
            tvConfigVersion.textSize = 30f
        } else {
            tvConfigVersion.text = "—"
            tvConfigVersion.setTextColor(tertiaryColor)
            tvConfigVersion.textSize = 26f
        }

        // 底部：手环当前已应用版本；落后时追加落后版数；仅同步服务未运行时追加提醒。
        // 0.5.01：手环版本取「手环上报 / 确认成功 / 内容 tag 已确认」里最新的一个——
        // ack 成功前可能留存一次较早的 hello 上报（lastBandVersion 偏旧），
        // 若只认它会把已同步的配置误显示成「落后 N 版」。
        // 另外 tag 与最近发出的一致说明内容已经同步，版本计数号不同不算落后。
        val ackConfirmed = sync.lastAckOk && sync.lastAckVersion > 0
        val tagConfirmed = hasSent && (
            (sync.lastAckOk && sync.lastAckTag.isNotEmpty() && sync.lastAckTag == sync.lastSentTag) ||
                (sync.lastBandTag.isNotEmpty() && sync.lastBandTag == sync.lastSentTag)
            )
        var bandVersionRaw = maxOf(
            if (sync.lastBandVersion > 0) sync.lastBandVersion else 0,
            if (ackConfirmed) sync.lastAckVersion else 0
        )
        if (tagConfirmed) bandVersionRaw = maxOf(bandVersionRaw, sync.lastSentVersion)
        if (bandVersionRaw == 0 && confirmed && hasSent) bandVersionRaw = sync.lastSentVersion
        val meta = SpannableStringBuilder()
        fun appendStrong(s: String) {
            val start = meta.length
            meta.append(s)
            meta.setSpan(StyleSpan(Typeface.BOLD), start, meta.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            meta.setSpan(
                ForegroundColorSpan(textColor),
                start,
                meta.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
        if (bandVersionRaw > 0) {
            meta.append("手环当前 ")
            appendStrong("#${HabitStore.displayVersion(bandVersionRaw)}")
            if (hasSent && sync.lastSentVersion > bandVersionRaw) {
                meta.append(" · 落后 ${sync.lastSentVersion - bandVersionRaw} 版")
            }
        } else {
            meta.append("尚无手环版本")
        }
        if (!TickoffService.running) {
            meta.append(" · ")
            appendStrong("同步服务未运行")
        }
        tvSyncBand.text = meta
        tvSyncBand.setTextColor(secondaryColor)

        if (syncCardWarnBorder != fail) {
            syncCardWarnBorder = fail
            cardSync.setBackgroundResource(if (fail) R.drawable.card_bg_strong else R.drawable.card_bg)
        }
    }

    /** 0.4.99：手动同步按钮内联反馈——同步中 / 已同步 / 未确认重试。 */
    private fun startManualSync() {
        SyncStore.startManualSync(this)
        TickoffService.requestSendConfig(this, manual = true)
        appendLog("已请求后台同步配置")
        updateManualSyncUi()
        updateServiceState()
    }

    private fun updateManualSyncUi() {
        val now = System.currentTimeMillis()
        var manual = SyncStore.loadManualSync(this)
        if (manual.state == SyncStore.MANUAL_WAITING && now - manual.startedAt > MANUAL_WAIT_STALE_MS) {
            SyncStore.finishManualSyncFail(
                this,
                "手环未确认，请在手环上打开 tiktik 后重试"
            )
            manual = SyncStore.loadManualSync(this)
        }
        when {
            manual.state == SyncStore.MANUAL_WAITING -> {
                btnSendConfig.visibility = View.GONE
                syncBusyView.visibility = View.VISIBLE
                tvSyncFeedback.visibility = View.VISIBLE
                tvSyncFeedback.text = "正在发送配置，请保持手环上的 tiktik 在前台"
                tvSyncFeedback.setTextColor(ContextCompat.getColor(this, R.color.textTertiary))
            }
            manual.state == SyncStore.MANUAL_OK &&
                now - manual.finishedAt <= MANUAL_OK_VISIBLE_MS -> {
                btnSendConfig.visibility = View.VISIBLE
                btnSendConfig.isEnabled = false
                btnSendConfig.text = "✓ 已同步到手环"
                btnSendConfig.setBackgroundResource(R.drawable.btn_outline_strong)
                btnSendConfig.setTextColor(ContextCompat.getColor(this, R.color.text))
                syncBusyView.visibility = View.GONE
                tvSyncFeedback.visibility = View.VISIBLE
                tvSyncFeedback.text = "刚刚 · 手环已确认"
                tvSyncFeedback.setTextColor(ContextCompat.getColor(this, R.color.textTertiary))
            }
            manual.state == SyncStore.MANUAL_FAILED &&
                now - manual.finishedAt <= MANUAL_FAILED_VISIBLE_MS -> {
                btnSendConfig.visibility = View.VISIBLE
                btnSendConfig.isEnabled = true
                btnSendConfig.text = "重试同步"
                btnSendConfig.setBackgroundResource(R.drawable.btn_outline)
                btnSendConfig.setTextColor(ContextCompat.getColor(this, R.color.text))
                syncBusyView.visibility = View.GONE
                tvSyncFeedback.visibility = View.VISIBLE
                tvSyncFeedback.text = manual.message.ifEmpty {
                    "手环未确认，请在手环上打开 tiktik 后重试"
                }
                tvSyncFeedback.setTextColor(ContextCompat.getColor(this, R.color.text))
            }
            else -> {
                btnSendConfig.visibility = View.VISIBLE
                btnSendConfig.isEnabled = true
                btnSendConfig.text = "手动同步配置到手环"
                btnSendConfig.setBackgroundResource(R.drawable.btn_outline)
                btnSendConfig.setTextColor(ContextCompat.getColor(this, R.color.text))
                syncBusyView.visibility = View.GONE
                tvSyncFeedback.visibility = View.GONE
            }
        }
    }

    private fun updateVibrateDurationButton() {
        val minutes = SettingsStore.load(this).vibrateMinutes
        tvVibrateDurationValue.text = SettingsStore.label(minutes)
        updateSettingsHomeSummaries()
    }

    /**
     * 0.4.33：提醒震动模式。手环端用 vibrator.start 的 duration/interval
     * 组合实现，手机只负责选 id，白名单和手势参数都在手环 store.js 里。
     */
    private fun updateVibrateModeButton() {
        val mode = SettingsStore.load(this).vibrateMode
        tvVibrateModeValue.text = SettingsStore.vibrateModeLabel(mode)
        updateSettingsHomeSummaries()
    }

    /** 0.4.95：手环离线时的悬浮横幅与震动开关，默认都开启。 */
    private fun updateReminderSwitches() {
        val settings = SettingsStore.load(this)
        if (switchOfflineBanner.isChecked != settings.offlineBannerEnabled) {
            switchOfflineBanner.isChecked = settings.offlineBannerEnabled
        }
        if (switchOfflineVibrate.isChecked != settings.offlineVibrateEnabled) {
            switchOfflineVibrate.isChecked = settings.offlineVibrateEnabled
        }
        updateSettingsHomeSummaries()
    }

    // ===== 对话框统一组件 =====
    // 所有二级菜单共用同一个标题、行高和选中态，避免有的用系统单选列表、
    // 有的用自定义行，看起来不像同一套东西。

    private fun dialogTitleView(title: String): TextView = TextView(this).apply {
        text = title
        textSize = 18f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text))
        setPadding(dp(20), dp(18), dp(20), dp(14))
    }

    private fun dialogDivider(): View = View(this).apply {
        setBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.cardStroke))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 1
        )
    }

    /** 选项行：52dp 高，左字右勾，选中行浅灰底。 */
    private fun choiceRow(
        label: String,
        selected: Boolean,
        onClick: () -> Unit
    ): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12), 0, dp(12), 0)
        background = ContextCompat.getDrawable(
            this@MainActivity,
            if (selected) R.drawable.bg_row_selected else R.drawable.bg_row
        )
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
        addView(
            TextView(this@MainActivity).apply {
                text = label
                textSize = 15f
                setTextColor(
                    ContextCompat.getColor(
                        this@MainActivity,
                        if (selected) R.color.text else R.color.textSecondary
                    )
                )
                if (selected) typeface = Typeface.DEFAULT_BOLD
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        if (selected) {
            addView(
                TextView(this@MainActivity).apply {
                    text = "✓"
                    textSize = 15f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text))
                }
            )
        }
    }

    /**
     * 对话框正文高度：先按内容量一遍，最多留出 title + 按钮 + 上下边距
     * 之外的高度，超出的部分在对话框内滚动。否则「按天设置」展开 7 天后
     * 对话框会高过屏幕，底部圆角被顶到屏幕外。
     */
    private fun dialogListHeight(content: View, minHeight: Int = dp(200)): Int {
        val maxHeight = (resources.displayMetrics.heightPixels - dp(260))
            .coerceAtLeast(minHeight)
        val width = resources.displayMetrics.widthPixels - dp(72)
        content.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        return content.measuredHeight.coerceIn(minHeight, maxHeight)
    }

    /** 统一的单选菜单：底部抽屉（拖拽条 + 标题 + ✕ + 圆角分组列表），点选即生效并关闭。 */
    private fun showChoiceDialog(
        title: String,
        labels: List<String>,
        checked: Int,
        onPick: (Int) -> Unit
    ) {
        var dialog: Dialog? = null
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_bottom_sheet)
        }
        root.addView(sheetGrabber())
        root.addView(sheetHeader(title) { dialog?.dismiss() })
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_sheet_group)
            clipToOutline = true
        }
        labels.forEachIndexed { index, label ->
            if (index > 0) {
                list.addView(View(this).apply {
                    setBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.cardStroke))
                }, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(1)
                ).apply { marginStart = dp(14) })
            }
            val row = choiceRow(label, index == checked) {
                onPick(index)
                dialog?.dismiss()
            }
            row.setPadding(dp(14), 0, dp(14), 0)
            list.addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52)
            ))
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), 0, dp(18), dp(20))
            addView(list, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        val scroll = MaxHeightScrollView(this).apply {
            maxHeight = (resources.displayMetrics.heightPixels * 0.7f).toInt()
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            addView(content, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        dialog = showBottomSheetDialog(root)
    }

    private fun showVibrateModeDialog() {
        val options = SettingsStore.VIBRATE_MODES
        val labels = options.map { SettingsStore.vibrateModeLabel(it) }
        val current = SettingsStore.load(this).vibrateMode
        val checked = options.indexOf(current).coerceAtLeast(0)
        showChoiceDialog("提醒震动模式", labels, checked) { which ->
            val mode = options[which]
            SettingsStore.save(this, SettingsStore.load(this).copy(vibrateMode = mode))
            updateVibrateModeButton()
            TickoffService.requestSendConfig(this)
            appendLog("震动模式: ${SettingsStore.vibrateModeLabel(mode)}")
            hintManualSync()
        }
    }

    private fun showVibrateDurationDialog() {
        val options = SettingsStore.VIBRATE_OPTIONS
        val labels = options.map { SettingsStore.label(it) }
        val current = SettingsStore.load(this).vibrateMinutes
        val checked = options.indexOf(current).coerceAtLeast(0)
        showChoiceDialog("提醒震动时长", labels, checked) { which ->
            val minutes = options[which]
            SettingsStore.save(this, SettingsStore.load(this).copy(vibrateMinutes = minutes))
            updateVibrateDurationButton()
            TickoffService.requestSendConfig(this)
            appendLog("震动时长: ${SettingsStore.label(minutes)}")
            hintManualSync()
        }
    }

    private fun updateWatchFontButton() {
        val settings = SettingsStore.load(this)
        tvWatchFontValue.text = SettingsStore.fontLabel(settings.watchFont)
        tvWatchFontSizeValue.text = SettingsStore.fontSizeLabel(settings.watchFontSize)
        tvWatchFontGapValue.text = SettingsStore.fontGapLabel(settings.watchFontGap)
        tvWatchDateValue.text = SettingsStore.dateOffsetLabel(settings.watchDateOffset)
        tvBandColorValue.text = settings.bandColor
        updateBandColorDot(settings.bandColor)
        updateSettingsHomeSummaries()
    }

    /** 设置页右侧的小圆点，预览当前色带颜色。 */
    private fun updateBandColorDot(hex: String) {
        val color = runCatching { Color.parseColor(hex) }
            .getOrDefault(Color.parseColor(SettingsStore.DEFAULT_BAND_COLOR))
        bandColorDot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            setStroke(dp(1), ContextCompat.getColor(this@MainActivity, R.color.strokeStrong))
        }
    }

    /**
     * 字体设置默认隐藏，只在状态页标题长按满 5 秒后切换。
     * 隐藏时连同字体行下方的分隔线一起收起，底部的说明也不再提「字体」。
     */
    private fun applyFontSettingVisibility() {
        val visibility = if (fontSettingRevealed) View.VISIBLE else View.GONE
        btnWatchFont.visibility = visibility
        dividerFont.visibility = visibility
        tvWatchHint.text = if (fontSettingRevealed) {
            "只改表盘大号时间的字体、字号、行距和日期位置。色带颜色是上拉/下拉露出的底色，文字按亮度自动切黑/白。"
        } else {
            "只改表盘大号时间的字号、行距和日期位置。色带颜色是上拉/下拉露出的底色，文字按亮度自动切黑/白。"
        }
        updateSettingsHomeSummaries()
    }

    private fun onFontSettingRevealHeld() {
        fontSettingRevealed = !fontSettingRevealed
        getSharedPreferences("tickoff", MODE_PRIVATE).edit()
            .putBoolean(PREF_FONT_SETTING_REVEALED, fontSettingRevealed)
            .apply()
        applyFontSettingVisibility()
        vibrateShort()
        toast(if (fontSettingRevealed) "恭喜你发现了我藏的彩蛋～" else "字体设置已隐藏")
    }

    private fun vibrateShort() {
        runCatching {
            getSystemService(Vibrator::class.java)
                .vibrate(VibrationEffect.createOneShot(60L, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    private fun showWatchDateDialog() {
        val options = SettingsStore.WATCH_DATE_OFFSET_OPTIONS
        val labels = options.map { SettingsStore.dateOffsetLabel(it) }
        val current = SettingsStore.load(this).watchDateOffset
        val checked = options.indexOf(current).coerceAtLeast(0)
        showChoiceDialog("表盘日期位置", labels, checked) { which ->
            val offset = options[which]
            SettingsStore.save(this, SettingsStore.load(this).copy(watchDateOffset = offset))
            updateWatchFontButton()
            TickoffService.requestSendConfig(this)
            appendLog("表盘日期: ${SettingsStore.dateOffsetLabel(offset)}")
            hintManualSync()
        }
    }

    /**
     * 0.4.31：色带颜色取色器改为全屏专业取色页（BandColorPicker）：
     * 饱和度/明度二维取色板 + 色相条 + HEX 输入 + 分组预设色板。
     * 保存 #RRGGBB，随 config 同步到手环；手环端按底色亮度自动切黑/白文字。
     */
    private fun showBandColorDialog() {
        val current = SettingsStore.load(this).bandColor
        BandColorPicker(this, current) { hex ->
            SettingsStore.save(this, SettingsStore.load(this).copy(bandColor = hex))
            updateWatchFontButton()
            TickoffService.requestSendConfig(this)
            appendLog("色带颜色: $hex")
            hintManualSync()
        }.show()
    }

    private fun showWatchFontSizeDialog() {
        val options = SettingsStore.WATCH_FONT_SIZE_OPTIONS
        val labels = options.map { SettingsStore.fontSizeLabel(it) }
        val current = SettingsStore.load(this).watchFontSize
        val checked = options.indexOf(current).coerceAtLeast(0)
        showChoiceDialog("表盘字号", labels, checked) { which ->
            val px = options[which]
            SettingsStore.save(this, SettingsStore.load(this).copy(watchFontSize = px))
            updateWatchFontButton()
            TickoffService.requestSendConfig(this)
            appendLog("表盘字号: ${SettingsStore.fontSizeLabel(px)}")
            hintManualSync()
        }
    }

    private fun showWatchFontGapDialog() {
        val options = SettingsStore.WATCH_FONT_GAP_OPTIONS
        val labels = options.map { SettingsStore.fontGapLabel(it) }
        val current = SettingsStore.load(this).watchFontGap
        val checked = options.indexOf(current).coerceAtLeast(0)
        showChoiceDialog("表盘行距", labels, checked) { which ->
            val gap = options[which]
            SettingsStore.save(this, SettingsStore.load(this).copy(watchFontGap = gap))
            updateWatchFontButton()
            TickoffService.requestSendConfig(this)
            appendLog("表盘行距: ${SettingsStore.fontGapLabel(gap)}")
            hintManualSync()
        }
    }

    /** 用对应字体渲染预览；系统默认用粗体，和手环原来的时间一致。 */
    private fun watchFontTypeface(font: String): Typeface {
        val asset = SettingsStore.fontAsset(font)
        if (asset == null) return Typeface.DEFAULT_BOLD
        return try {
            Typeface.createFromAsset(assets, asset)
        } catch (e: Exception) {
            Typeface.DEFAULT_BOLD
        }
    }

    private fun showWatchFontDialog() {
        val current = SettingsStore.load(this).watchFont
        val density = resources.displayMetrics.density
        var dialog: Dialog? = null
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_bottom_sheet)
        }
        root.addView(sheetGrabber())
        root.addView(sheetHeader("表盘字体") { dialog?.dismiss() })
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_sheet_group)
            clipToOutline = true
        }
        SettingsStore.WATCH_FONT_OPTIONS.forEachIndexed { index, font ->
            if (index > 0) {
                list.addView(View(this).apply {
                    setBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.cardStroke))
                }, LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(1)
                ).apply { marginStart = dp(14) })
            }
            val selected = font == current
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), 0, dp(14), 0)
                background = ContextCompat.getDrawable(
                    this@MainActivity,
                    if (selected) R.drawable.bg_row_selected else R.drawable.bg_row
                )
                isClickable = true
                isFocusable = true
            }
            row.addView(
                TextView(this).apply {
                    text = "12:34"
                    textSize = 28f
                    setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text))
                    typeface = watchFontTypeface(font)
                }
            )
            val name = TextView(this).apply {
                text = SettingsStore.fontLabel(font)
                textSize = 14f
                setTextColor(
                    ContextCompat.getColor(
                        this@MainActivity,
                        if (selected) R.color.text else R.color.textSecondary
                    )
                )
                if (selected) typeface = Typeface.DEFAULT_BOLD
                val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                lp.marginStart = (20 * density).toInt()
                layoutParams = lp
            }
            row.addView(name)
            if (selected) {
                row.addView(
                    TextView(this).apply {
                        text = "✓"
                        textSize = 15f
                        typeface = Typeface.DEFAULT_BOLD
                        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text))
                    }
                )
            }
            row.setOnClickListener {
                SettingsStore.save(this, SettingsStore.load(this).copy(watchFont = font))
                updateWatchFontButton()
                TickoffService.requestSendConfig(this)
                dialog?.dismiss()
                appendLog("表盘字体: ${SettingsStore.fontLabel(font)}")
                hintManualSync()
            }
            list.addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(64)
            ))
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), 0, dp(18), dp(20))
            addView(list, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        val scroll = MaxHeightScrollView(this).apply {
            maxHeight = (resources.displayMetrics.heightPixels * 0.7f).toInt()
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            addView(content, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        dialog = showBottomSheetDialog(root)
    }

    private fun sendWearNotify() {
        val api = notifyApi
        val n = node
        if (api == null || n == null) {
            toast("请先连接手环")
            appendLog("未连接手环，无法发送穿戴通知")
            return
        }
        api.sendNotify(n.id, "tiktik 测试", "这是一条穿戴通知，看到就说明通知通道可用")
            .addOnSuccessListener {
                appendLog("穿戴通知已发送")
                toast("穿戴通知已发送")
            }
            .addOnFailureListener { e ->
                appendLog("穿戴通知发送失败: ${e.message}")
            }
    }

    private fun scheduleTestReminder() {
        if (!ensureExactAlarmPermission()) return
        val habit = HabitStore.load(this).firstOrNull { it.enabled }
        if (habit == null) {
            toast("请先添加一个启用的习惯")
            appendLog("没有启用的习惯，无法测试")
            return
        }
        // 测试优先用今天的第一时段；今天不提醒时退回这个习惯的第一个时段。
        // 不走「今天下一个未完成时段」：完成过的时段也要能测。
        val slot = HabitStore.slotsForDate(habit, Date()).firstOrNull()
            ?: HabitStore.slotsForDay(habit, habit.days.firstOrNull() ?: 0).firstOrNull()
        if (slot == null) {
            toast("这个习惯没有提醒时间")
            return
        }
        AlarmScheduler.scheduleSnooze(this, habit, slot, 1, isTest = true)
        val time = HabitStore.formatTime(slot.hour, slot.minute)
        appendLog("已安排 1 分钟后测试提醒：${habit.name} $time（只验证链路，不写真实完成状态）")
        toast("1 分钟后提醒（测试）")
    }

    private fun testLaunchWearApp() {
        val api = nodeApi
        val n = node
        if (api == null || n == null) {
            toast("请先连接手环")
            appendLog("未连接手环，无法测试拉起")
            return
        }
        appendLog("测试拉起手环...")
        api.isWearAppInstalled(n.id)
            .addOnSuccessListener { installed ->
                appendLog("手环端 tiktik 已安装: $installed")
                doLaunchWearApp(api, n.id, "pages/focus")
            }
            .addOnFailureListener { e ->
                appendLog("检查手环端安装状态失败: ${e.message}")
                doLaunchWearApp(api, n.id, "pages/focus")
            }
    }

    private fun doLaunchWearApp(api: NodeApi, nodeId: String, path: String) {
        appendLog("launchWearApp(path=$path)")
        api.launchWearApp(nodeId, path)
            .addOnSuccessListener {
                appendLog("launchWearApp 成功（path=$path）")
            }
            .addOnFailureListener { e ->
                appendLog("launchWearApp 失败（path=$path）: ${e.message}")
                if (!path.startsWith("/")) {
                    doLaunchWearApp(api, nodeId, "/$path")
                }
            }
    }

    private fun requestBatteryExemption() {
        val powerManager = getSystemService(PowerManager::class.java)
        if (powerManager.isIgnoringBatteryOptimizations(packageName)) {
            appendLog("已在电池优化白名单中")
            toast("已忽略电池优化")
            return
        }
        try {
            startActivity(
                Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName")
                )
            )
            appendLog("已请求忽略电池优化，请在系统弹窗中允许")
            toast("请在弹窗中允许")
        } catch (e: Exception) {
            appendLog("请求忽略电池优化失败: ${e.message}，打开应用详情")
            try {
                startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:$packageName")
                    )
                )
            } catch (e2: Exception) {
                appendLog("打开应用详情失败: ${e2.message}")
            }
        }
    }

    private fun canScheduleExactAlarms(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
    }

    private fun ensureExactAlarmPermission(): Boolean {
        if (canScheduleExactAlarms()) {
            appendLog("精确闹钟权限: 已授予")
            return true
        }
        appendLog("精确闹钟权限: 未授予，正在打开系统设置")
        toast("请允许「闹钟和提醒」")
        try {
            startActivity(
                Intent(
                    Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    Uri.parse("package:$packageName")
                )
            )
        } catch (e: Exception) {
            appendLog("打开精确闹钟设置失败: ${e.message}")
        }
        return false
    }

    private fun diagnoseClock() {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM)
        val handlers = packageManager.queryIntentActivities(intent, 0)
        appendLog("时钟诊断: SET_ALARM 处理器 ${handlers.size} 个")
        for (handler in handlers) {
            appendLog("  ${handler.activityInfo.packageName}/${handler.activityInfo.name}")
        }
        val resolved = intent.resolveActivity(packageManager)
        appendLog(
            "resolveActivity: " +
                (resolved?.let { "${it.packageName}/${it.className}" } ?: "null")
        )
        toast("诊断已写入运行状态")
    }

    private fun copyLog() {
        val clipboard = getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText("tiktik 运行状态", tvLog.text))
        toast("已复制运行状态")
        appendLog("运行状态已复制到剪贴板")
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        getSharedPreferences("tickoff", MODE_PRIVATE)
            .edit()
            .putBoolean("asked_notification_permission", true)
            .apply()
        ActivityCompat.requestPermissions(
            this,
            arrayOf(Manifest.permission.POST_NOTIFICATIONS),
            100
        )
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 100) {
            val granted = grantResults.isNotEmpty() &&
                grantResults[0] == PackageManager.PERMISSION_GRANTED
            appendLog(if (granted) "手机通知权限已授予" else "手机通知权限未授予（手机通知会受影响）")
            refreshPhonePermissionUi()
        } else if (requestCode == REQ_WRITE_STORAGE) {
            val granted = grantResults.isNotEmpty() &&
                grantResults[0] == PackageManager.PERMISSION_GRANTED
            val shouldStart = pendingBandDownload
            pendingBandDownload = false
            if (shouldStart) {
                if (granted) startUpdateDownload("band")
                else toast("未获得存储权限，无法保存到 Downloads")
            }
        }
    }

    private data class HabitRowViews(
        val nameView: TextView,
        val timeView: TextView,
        val sep1View: TextView,
        val timesCountView: TextView,
        val sep2View: TextView,
        val daysView: TextView,
        val enabledSwitch: SwitchCompat,
        var habit: Habit
    )

    private data class HabitListTime(
        val text: String,
        val count: Int
    )

    /**
     * 纯黑白状态：颜色只有三档亮度，真正区分靠前缀形状
     * ● 已连接 / ◐ 连接中 / ○ 未连接或失败。
     */
    private enum class Conn { OK, PENDING, ERROR }

    private fun setConnection(state: Conn, text: String) {
        connState = state
        val glyph = when (state) {
            Conn.OK -> "●"
            Conn.PENDING -> "◐"
            Conn.ERROR -> "○"
        }
        val color = when (state) {
            Conn.OK -> R.color.text
            Conn.PENDING -> R.color.textSecondary
            Conn.ERROR -> R.color.text
        }
        tvConnection.text = "$glyph $text"
        tvConnection.setTextColor(ContextCompat.getColor(this, color))
        // 已连接时不再显示连接按钮；仅未连接/连接中出现。
        when (state) {
            Conn.PENDING -> {
                btnConnect.visibility = View.VISIBLE
                btnConnect.isEnabled = false
                btnConnect.alpha = 0.55f
                setActionLabel(btnConnect, "连接中…")
            }
            Conn.OK -> {
                btnConnect.visibility = View.GONE
                btnConnect.isEnabled = true
                btnConnect.alpha = 1f
            }
            Conn.ERROR -> {
                btnConnect.visibility = View.VISIBLE
                btnConnect.isEnabled = true
                btnConnect.alpha = 1f
                setActionLabel(btnConnect, "连接手环")
            }
        }
        // 没连上时手环端权限无从检查，摘要和列表回到未知态。
        if (state == Conn.ERROR) clearBandPermissionUi()
        updatePermissionSummary()
    }

    /** 按钮固定黑底白字，状态只用文字表达，不改底色/不加勾。 */
    private fun setActionLabel(button: Button, label: String) {
        if (button.text.toString() != label) button.text = label
    }

    /** 状态页「权限」行的一行摘要，替代原来的两行权限文字。 */
    private fun updatePermissionSummary() {
        val connected = connState == Conn.OK && node != null
        updateSettingsPermissionUi(connected)
        rowPermissions.isClickable = connected
        rowPermissions.isFocusable = connected
        val calm = ContextCompat.getColor(this, R.color.textSecondary)
        val bright = ContextCompat.getColor(this, R.color.text)
        if (!connected) {
            tvPermissionSummary.text = if (connState == Conn.PENDING) "检查中…" else "未连接手环"
            tvPermissionSummary.setTextColor(calm)
            ivPermissionChevron.visibility = View.GONE
            return
        }
        ivPermissionChevron.visibility = View.VISIBLE
        when {
            bandPermissionChecking -> {
                tvPermissionSummary.text = "检查中…"
                tvPermissionSummary.setTextColor(calm)
            }
            bandPermissionFailed -> {
                if (phonePermissionMissing > 0) {
                    tvPermissionSummary.text = "$phonePermissionMissing 项未开启"
                    tvPermissionSummary.setTextColor(bright)
                } else {
                    tvPermissionSummary.text = "检查失败"
                    tvPermissionSummary.setTextColor(calm)
                }
            }
            else -> {
                val missing = phonePermissionMissing +
                    (if (bandPermissionKnown) bandPermissionMissing else 0)
                if (missing > 0) {
                    tvPermissionSummary.text = "$missing 项未开启"
                    tvPermissionSummary.setTextColor(bright)
                } else if (!bandPermissionKnown) {
                    tvPermissionSummary.text = "检查中…"
                    tvPermissionSummary.setTextColor(calm)
                } else {
                    tvPermissionSummary.text = "全部已开启"
                    tvPermissionSummary.setTextColor(calm)
                }
            }
        }
    }

    /** 点状态页「权限」行后从底部弹出的权限面板。 */
    private fun showPermissionSheet() {
        if (permissionSheet?.isShowing == true) return
        val view = layoutInflater.inflate(R.layout.dialog_permissions, null)
        val dialog = Dialog(this)
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        dialog.setContentView(view)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
        }
        view.findViewById<LinearLayout>(R.id.sheetRowNotify).setOnClickListener {
            if (!notificationGranted()) onNotificationPermissionTap()
        }
        view.findViewById<LinearLayout>(R.id.sheetRowExactAlarm).setOnClickListener {
            if (!canScheduleExactAlarms()) ensureExactAlarmPermission()
        }
        view.findViewById<LinearLayout>(R.id.sheetRowBattery).setOnClickListener {
            if (!isBatteryExempt()) requestBatteryExemption()
        }
        view.findViewById<LinearLayout>(R.id.sheetRowOverlay).setOnClickListener {
            if (!canDrawOverlays()) openOverlaySettings()
        }
        view.findViewById<LinearLayout>(R.id.sheetRowFullScreen).setOnClickListener {
            if (!canUseFullScreenIntent()) openFullScreenIntentSettings()
        }
        view.findViewById<LinearLayout>(R.id.sheetRowAutostart).setOnClickListener {
            toast("系统不提供读取，请在设置里手动确认「自启动」已开启")
            openAppDetails()
        }
        view.findViewById<LinearLayout>(R.id.sheetRowBandDm).setOnClickListener {
            if (connState != Conn.OK || node == null) {
                toast("请先连接手环")
            } else if (!bandDmGranted) {
                requestBandPermission(Permission.DEVICE_MANAGER)
            }
        }
        view.findViewById<LinearLayout>(R.id.sheetRowBandNotify).setOnClickListener {
            if (connState != Conn.OK || node == null) {
                toast("请先连接手环")
            } else if (!bandNotifyGranted) {
                requestBandPermission(Permission.NOTIFY)
            }
        }
        dialog.setOnDismissListener { permissionSheet = null }
        permissionSheet = dialog
        dialog.show()
        updatePermissionSheetRows()
    }

    /** 刷新权限面板中的各行状态；已开启的行不可点，只作展示。 */
    private fun updatePermissionSheetRows() {
        val dlg = permissionSheet ?: return
        if (!dlg.isShowing) return
        val notify = notificationGranted()
        val alarm = canScheduleExactAlarms()
        val battery = isBatteryExempt()
        val overlay = canDrawOverlays()
        val fullScreen = canUseFullScreenIntent()
        applySheetRow(dlg, R.id.sheetRowNotify, R.id.tvSheetNotifyState, R.id.chevSheetNotify,
            notify, "已授予", "去开启")
        applySheetRow(dlg, R.id.sheetRowExactAlarm, R.id.tvSheetExactAlarmState, R.id.chevSheetExactAlarm,
            alarm, "已授予", "去开启")
        applySheetRow(dlg, R.id.sheetRowBattery, R.id.tvSheetBatteryState, R.id.chevSheetBattery,
            battery, "已允许", "去开启")
        applySheetRow(dlg, R.id.sheetRowOverlay, R.id.tvSheetOverlayState, R.id.chevSheetOverlay,
            overlay, "已授予", "去开启")
        applySheetRow(dlg, R.id.sheetRowFullScreen, R.id.tvSheetFullScreenState, R.id.chevSheetFullScreen,
            fullScreen, "已允许", "去开启")
        val autostartState = dlg.findViewById<TextView>(R.id.tvSheetAutostartState)
        autostartState.text = "去设置"
        autostartState.setTextColor(ContextCompat.getColor(this, R.color.text))
        val bandConnected = connState == Conn.OK && node != null
        if (!bandConnected) {
            setSheetBandUnknown(dlg, R.id.sheetRowBandDm, R.id.tvSheetBandDmState,
                R.id.chevSheetBandDm, "未连接手环")
            setSheetBandUnknown(dlg, R.id.sheetRowBandNotify, R.id.tvSheetBandNotifyState,
                R.id.chevSheetBandNotify, "未连接手环")
        } else if (bandPermissionChecking) {
            setSheetBandUnknown(dlg, R.id.sheetRowBandDm, R.id.tvSheetBandDmState,
                R.id.chevSheetBandDm, "检查中…")
            setSheetBandUnknown(dlg, R.id.sheetRowBandNotify, R.id.tvSheetBandNotifyState,
                R.id.chevSheetBandNotify, "检查中…")
        } else if (bandPermissionFailed || !bandPermissionKnown) {
            setSheetBandUnknown(dlg, R.id.sheetRowBandDm, R.id.tvSheetBandDmState,
                R.id.chevSheetBandDm, "检查失败")
            setSheetBandUnknown(dlg, R.id.sheetRowBandNotify, R.id.tvSheetBandNotifyState,
                R.id.chevSheetBandNotify, "检查失败")
        } else {
            applySheetRow(dlg, R.id.sheetRowBandDm, R.id.tvSheetBandDmState, R.id.chevSheetBandDm,
                bandDmGranted, "已授予", "去开启")
            applySheetRow(dlg, R.id.sheetRowBandNotify, R.id.tvSheetBandNotifyState, R.id.chevSheetBandNotify,
                bandNotifyGranted, "已授予", "去开启")
        }
    }

    private fun applySheetRow(
        dlg: Dialog,
        rowId: Int,
        stateId: Int,
        chevronId: Int,
        granted: Boolean,
        grantedText: String,
        missingText: String
    ) {
        setPermissionRow(
            dlg.findViewById(stateId),
            dlg.findViewById(chevronId),
            granted,
            grantedText,
            missingText
        )
        dlg.findViewById<View>(rowId).isEnabled = !granted
    }

    private fun setSheetBandUnknown(
        dlg: Dialog,
        rowId: Int,
        stateId: Int,
        chevronId: Int,
        text: String
    ) {
        setBandRowUnknown(dlg.findViewById(stateId), dlg.findViewById(chevronId), text)
        dlg.findViewById<View>(rowId).isEnabled = false
    }

    private fun mark(value: Boolean): String = if (value) "✓" else "✗"

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    /** BgLog 已带时间戳，这里去掉重复的，再由 appendLog 统一加一次。 */
    private fun appendBackgroundLog(line: String) {
        appendLog("后台 " + line.replace(bgTimestamp, ""))
    }

    private fun appendLog(line: String) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            runOnUiThread { appendLog(line) }
            return
        }
        // 先判断追加前是否停在日志底部：只有本来就在底部时才继续跟随，
        // 用户往上翻看历史日志时不打断。页面本身永不因日志滚动。
        val wasAtLogBottom = !logScroll.canScrollVertically(1)
        val stamp = timeFormat.format(Date())
        val entry = "[$stamp] $line"
        tvLog.append("$entry\n")
        if (tvLog.length() > 20000) {
            tvLog.text = tvLog.text.toString().takeLast(15000)
        }
        tvLogSummary.text = entry
        if (logExpanded && wasAtLogBottom) {
            logScroll.post { logScroll.fullScroll(View.FOCUS_DOWN) }
        }
    }

    /** 四个页签共用同一个 Activity，切换只改可见性，滚动位置各自保留。 */
    /** 0.5.34：状态页 tiktik 字标的可拖动 Q 弹浮层，覆盖在 pageContainer 最上层。 */
    private fun setupBouncyWordmark() {
        val home = findViewById<View>(R.id.tvStatusTitle)
        val container = findViewById<FrameLayout>(R.id.pageContainer)
        val overlay = BouncyWordmarkView(this)
        overlay.bindHomeView(home)
        overlay.onStillHold = { revealRunnable.run() }
        overlay.onUpdateTap = { onWordmarkTapped() }
        container.addView(
            overlay,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        overlay.visibility = if (currentTab == 0) View.VISIBLE else View.GONE
        bouncyWordmark = overlay
        overlay.post { overlay.updateHome() }
    }

    private fun selectTab(index: Int) {
        if (index != 3 && settingsSubpage != "home") closeSettingsSubpage()
        currentTab = index
        pageStatus.visibility = if (index == 0) View.VISIBLE else View.GONE
        pageHabits.visibility = if (index == 1) View.VISIBLE else View.GONE
        pageStats.visibility = if (index == 2) View.VISIBLE else View.GONE
        pageSettings.visibility = if (index == 3) View.VISIBLE else View.GONE
        tabStatus.isSelected = index == 0
        tabHabits.isSelected = index == 1
        tabStats.isSelected = index == 2
        tabSettings.isSelected = index == 3
        bouncyWordmark?.let { overlay ->
            if (index == 0) {
                overlay.visibility = View.VISIBLE
                overlay.post { overlay.updateHome() }
                syncUpdateBounce()
            } else {
                overlay.settleImmediately()
                overlay.visibility = View.GONE
            }
        }
        if (index == 1) {
            habitScroll.post { updateHabitScrollbar() }
        }
        if (index == 2) {
            renderStats()
        }
        if (index == 3) {
            if (settingsSubpage != "home") closeSettingsSubpage()
            refreshPhonePermissionUi()
            checkPermissions(silent = true)
        }
    }

    /**
     * targetSdk 35 在 Android 15 上强制 edge-to-edge：内容画到系统栏下面，
     * 这里手动给页面容器和底部导航留出安全区。
     */
    private fun applyWindowInsets() {
        val container = findViewById<View>(R.id.pageContainer)
        ViewCompat.setOnApplyWindowInsetsListener(container) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            if (v.paddingTop != bars.top) v.updatePadding(top = bars.top)
            insets
        }
        val nav = findViewById<View>(R.id.bottomNav)
        ViewCompat.setOnApplyWindowInsetsListener(nav) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val target = dp(58) + bars.bottom
            if (v.layoutParams.height != target) {
                v.updatePadding(bottom = bars.bottom)
                v.layoutParams = v.layoutParams.apply { height = target }
            }
            insets
        }
    }

    /** AlertDialog 默认背景是方角深灰，统一换成圆角卡片色。 */
    private fun styleDialog(dialog: Dialog) {
        dialog.window?.apply {
            setBackgroundDrawableResource(R.drawable.dialog_bg)
            setDimAmount(0.6f)
        }
    }

    private fun setLogExpanded(expanded: Boolean) {
        logExpanded = expanded
        logCard.visibility = if (expanded) View.VISIBLE else View.GONE
        tvLogSummary.visibility = if (expanded) View.GONE else View.VISIBLE
        tvLogChevron.text = if (expanded) "▾" else "▸"
        if (expanded) {
            logScroll.post { logScroll.fullScroll(View.FOCUS_DOWN) }
        }
    }

    /** 设置首页各入口右侧的一行当前值摘要。 */
    private fun updateSettingsHomeSummaries() {
        if (!::tvSettingsReminderSummary.isInitialized) return
        val settings = SettingsStore.load(this)
        val modeShort = when (settings.vibrateMode) {
            SettingsStore.VIBRATE_MODE_GENTLE -> "轻柔"
            SettingsStore.VIBRATE_MODE_PULSE -> "间歇"
            else -> "强"
        }
        val offlineText = when {
            settings.offlineBannerEnabled && settings.offlineVibrateEnabled -> "离线横幅与震动已开启"
            settings.offlineBannerEnabled -> "离线横幅已开启"
            settings.offlineVibrateEnabled -> "离线震动已开启"
            else -> "离线提醒已关闭"
        }
        tvSettingsReminderSummary.text =
            "$modeShort · ${SettingsStore.label(settings.vibrateMinutes)} · $offlineText"

        val watchParts = mutableListOf<String>()
        if (fontSettingRevealed) watchParts.add(SettingsStore.fontLabel(settings.watchFont))
        watchParts.add(SettingsStore.fontSizeLabel(settings.watchFontSize))
        watchParts.add("色带 ${settings.bandColor}")
        tvSettingsWatchSummary.text = watchParts.joinToString(" · ")
        tvSettingsDiagSummary.text = "4 项工具"

        val connected = connState == Conn.OK && node != null
        updateSettingsPermissionUi(connected)
    }

    /** 权限二级页分组标题右侧状态 + 首页「权限」入口摘要。 */
    private fun updateSettingsPermissionUi(connected: Boolean) {
        if (!::tvPermPhoneHeaderState.isInitialized) return
        val calm = ContextCompat.getColor(this, R.color.textSecondary)
        val bright = ContextCompat.getColor(this, R.color.text)

        val phoneText = if (phonePermissionMissing > 0) {
            tvPermPhoneHeaderState.setTextColor(bright)
            "$phonePermissionMissing 项未开启"
        } else {
            tvPermPhoneHeaderState.setTextColor(calm)
            "全部已开启"
        }
        tvPermPhoneHeaderState.text = phoneText

        val bandHeader: String
        val bandHome: String
        val bandBright: Boolean
        if (!connected) {
            bandHeader = if (connState == Conn.PENDING) "检查中…" else "未连接手环"
            bandHome = bandHeader
            bandBright = false
        } else if (bandPermissionChecking) {
            bandHeader = "检查中…"
            bandHome = "手环权限检查中…"
            bandBright = false
        } else if (bandPermissionFailed) {
            bandHeader = "检查失败"
            bandHome = "手环权限检查失败"
            bandBright = false
        } else if (!bandPermissionKnown) {
            bandHeader = "检查中…"
            bandHome = "手环权限检查中…"
            bandBright = false
        } else if (bandPermissionMissing > 0) {
            bandHeader = "$bandPermissionMissing 项未授权"
            bandHome = "手环 $bandPermissionMissing 项未授权"
            bandBright = true
        } else {
            bandHeader = "2 项已授权"
            bandHome = "手环 2 项已授权"
            bandBright = false
        }
        tvPermBandHeaderState.text = bandHeader
        tvPermBandHeaderState.setTextColor(if (bandBright) bright else calm)

        val phoneHome = if (phonePermissionMissing > 0) {
            "手机授权 $phonePermissionMissing 项未开启"
        } else {
            "手机授权全部已开启"
        }
        tvSettingsPermissionSummary.text = "$phoneHome · $bandHome"
        tvSettingsPermissionSummary.setTextColor(
            if (phonePermissionMissing > 0 || bandBright) bright else calm
        )
    }

    // ===== 0.5.37：GitHub Releases 自动更新 =====

    private fun maybeAutoCheckUpdate() {
        if (updateChecking) return
        val now = SystemClock.elapsedRealtime()
        if (lastUpdateCheckAt != 0L && now - lastUpdateCheckAt < UPDATE_AUTO_CHECK_MIN_MS) return
        checkForUpdate(manual = false)
    }

    private fun manualCheckForUpdate() {
        if (updateChecking) {
            toast("正在检查更新…")
            return
        }
        toast("正在检查更新…")
        lastUpdateCheckAt = SystemClock.elapsedRealtime()
        checkForUpdate(manual = true)
    }

    private fun checkForUpdate(manual: Boolean) {
        if (updateChecking) return
        updateChecking = true
        lastUpdateCheckAt = SystemClock.elapsedRealtime()
        Thread({
            val result = runCatching { UpdateChecker.fetchLatest() }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                updateChecking = false
                val release = result.getOrNull()
                if (release == null) {
                    if (manual) {
                        val err = result.exceptionOrNull()?.message
                        toast(
                            if (err.isNullOrBlank()) "检查更新失败，请检查网络连接"
                            else "检查更新失败：$err"
                        )
                    }
                    return@runOnUiThread
                }
                latestRelease = release
                val newer = UpdateChecker.isNewer(release.version, currentVersionName)
                if (!newer) {
                    if (manual) toast("已是最新版本（v$currentVersionName）")
                    syncUpdateBounce()
                    return@runOnUiThread
                }
                if (release.phoneAsset == null && release.bandAsset == null) {
                    if (manual) toast("发现新版本 v${release.version}，但暂无可下载文件")
                    syncUpdateBounce()
                    return@runOnUiThread
                }
                if (manual) openUpdateSheet(release) else syncUpdateBounce()
            }
        }, "tiktik-update-check").start()
    }

    private fun syncUpdateBounce() {
        val overlay = bouncyWordmark ?: return
        val release = latestRelease
        val should = currentTab == 0 &&
            !updateAttentionStopped &&
            release != null &&
            release.version != ignoredUpdateVersion &&
            UpdateChecker.isNewer(release.version, currentVersionName) &&
            (release.phoneAsset != null || release.bandAsset != null)
        overlay.setUpdateBouncing(should)
    }

    private fun onWordmarkTapped() {
        val release = latestRelease ?: return
        if (!UpdateChecker.isNewer(release.version, currentVersionName)) return
        if (release.phoneAsset == null && release.bandAsset == null) return
        updateAttentionStopped = true
        bouncyWordmark?.setUpdateBouncing(false)
        openUpdateSheet(release)
    }

    private fun openUpdateSheet(release: UpdateChecker.Release) {
        if (updateSheet != null) return
        if (updateSheetVersion != release.version) {
            updateSheetVersion = release.version
            phoneDownloadProgress = -1
            phoneDownloadStatus = null
            phoneDownloadFailed = false
            bandDownloadProgress = -1
            bandDownloadStatus = null
            bandDownloadFailed = false
            pendingApkInstall = false
            if (updateDownloading == null) {
                runCatching { File(File(cacheDir, "update"), "tiktik-update.apk").delete() }
            }
        }
        updateAttentionStopped = true
        bouncyWordmark?.setUpdateBouncing(false)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_bottom_sheet)
        }
        root.addView(sheetGrabber())
        lateinit var dialog: Dialog
        root.addView(sheetHeader(
            "发现新版本",
            "v${release.version} · 当前 v$currentVersionName"
        ) { dialog.dismiss() })

        val bodyScroll = MaxHeightScrollView(this).apply {
            maxHeight = (resources.displayMetrics.heightPixels * 0.58f).toInt()
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), 0, dp(18), dp(12))
        }

        body.addView(updateSectionLabel("更新说明"))
        val notesView = TextView(this).apply {
            text = formatReleaseNotes(release.notes)
            textSize = 13.5f
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.textSecondary))
            setLineSpacing(dp(3).toFloat(), 1f)
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_sheet_group)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        body.addView(notesView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        body.addView(updateSectionLabel("下载"))
        val phoneAsset = release.phoneAsset
        if (phoneAsset != null) {
            val (row, refs) = buildUpdateRow(
                title = "手机端 ${release.version}",
                subtitle = "APK" + formatAssetSize(phoneAsset.size) + " · 允许安装未知应用后会调起系统安装"
            ) { onPhoneDownloadButton() }
            phoneRowRefs = refs
            body.addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        val bandAsset = release.bandAsset
        if (bandAsset != null) {
            val (row, refs) = buildUpdateRow(
                title = bandAssetTitle(bandAsset),
                subtitle = "rpk" + formatAssetSize(bandAsset.size) + " · 保存到 Downloads 后用 AstroBox 安装"
            ) { onBandDownloadButton() }
            bandRowRefs = refs
            body.addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) })
        }
        if (phoneAsset == null && bandAsset == null) {
            body.addView(TextView(this).apply {
                text = "这个版本没有可下载的安装包"
                textSize = 13f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.textSecondary))
            })
        }
        bodyScroll.addView(body, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        root.addView(bodyScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(View(this@MainActivity).apply {
                setBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.sheetDivider))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
            val pad = LinearLayout(this@MainActivity).apply {
                setPadding(dp(18), dp(12), dp(18), dp(18))
            }
            pad.addView(
                sheetButton("忽略此版本", false) { ignoreUpdateVersion(release) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46))
            )
            addView(pad, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        root.addView(footer, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        dialog = showBottomSheetDialog(root)
        updateSheet = dialog
        dialog.setOnDismissListener {
            if (updateSheet === dialog) {
                updateSheet = null
                phoneRowRefs = null
                bandRowRefs = null
            }
            syncUpdateBounce()
        }
        refreshUpdateSheet()
    }

    private fun updateSectionLabel(text: String): TextView = TextView(this).apply {
        this.text = text
        textSize = 13f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = dp(14)
            bottomMargin = dp(8)
        }
    }

    private fun formatReleaseNotes(raw: String): String {
        if (raw.isBlank()) return "暂无更新说明"
        return raw
            .replace(Regex("\\[([^\\]]+)\\]\\(([^)]+)\\)"), "$1（$2）")
            .replace(Regex("(?m)^#{1,6}\\s*"), "")
            .replace(Regex("(?m)^\\s*[-*]\\s+"), "• ")
            .replace("**", "")
            .trim()
    }

    private fun formatAssetSize(bytes: Long): String = when {
        bytes <= 0 -> ""
        bytes >= 1024L * 1024L -> String.format(Locale.US, " · %.1f MB", bytes / (1024.0 * 1024.0))
        else -> " · ${(bytes + 1023) / 1024} KB"
    }

    private fun bandAssetTitle(asset: UpdateChecker.Asset): String {
        val m = Regex("tiktik-band-(.+)\\.rpk$", RegexOption.IGNORE_CASE).find(asset.name)
        return m?.groupValues?.getOrNull(1)?.let { "手环端 $it" } ?: "手环端 rpk"
    }

    private fun buildUpdateRow(
        title: String,
        subtitle: String,
        onAction: () -> Unit
    ): Pair<LinearLayout, UpdateRowRefs> {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_sheet_group)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        texts.addView(TextView(this).apply {
            text = title
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text))
        })
        texts.addView(TextView(this).apply {
            text = subtitle
            textSize = 11.5f
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.textSecondary))
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(2) })
        top.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val button = TextView(this).apply {
            text = "下载"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.onPrimary))
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.btn_primary)
            setPadding(dp(14), 0, dp(14), 0)
            isClickable = true
            isFocusable = true
            setOnClickListener { onAction() }
        }
        top.addView(button, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            dp(36)
        ).apply { leftMargin = dp(10) })
        card.addView(top, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = false
            max = 100
            progressTintList = ColorStateList.valueOf(
                ContextCompat.getColor(this@MainActivity, R.color.text)
            )
            backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(this@MainActivity, R.color.cardStroke)
            )
            visibility = View.GONE
        }
        card.addView(progress, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(6)
        ).apply { topMargin = dp(10) })

        val status = TextView(this).apply {
            textSize = 12f
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.textSecondary))
            visibility = View.GONE
        }
        card.addView(status, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(6) })
        return card to UpdateRowRefs(button, progress, status)
    }

    private fun onPhoneDownloadButton() {
        if (phoneDownloadProgress >= 100 && !phoneDownloadFailed) {
            tryInstallApk()
        } else if (updateDownloading == null) {
            startUpdateDownload("phone")
        } else {
            toast("正在下载其他文件，请稍候")
        }
    }

    private fun onBandDownloadButton() {
        if (bandDownloadProgress >= 100 && !bandDownloadFailed) return
        if (updateDownloading == null) {
            startUpdateDownload("band")
        } else {
            toast("正在下载其他文件，请稍候")
        }
    }

    private fun refreshUpdateSheet() {
        phoneRowRefs?.let { r ->
            val p = phoneDownloadProgress
            val active = updateDownloading == "phone" && p in 0..99
            when {
                active -> {
                    r.button.text = "下载中"
                    r.button.isEnabled = false
                    r.button.alpha = 0.55f
                    r.progress.visibility = View.VISIBLE
                    r.progress.progress = p.coerceAtLeast(0)
                    r.status.visibility = View.VISIBLE
                    r.status.text = phoneDownloadStatus ?: "下载中 $p%"
                }
                p >= 100 && !phoneDownloadFailed -> {
                    r.button.text = "安装"
                    r.button.isEnabled = updateDownloading == null
                    r.button.alpha = if (r.button.isEnabled) 1f else 0.55f
                    r.progress.visibility = View.GONE
                    r.status.visibility = View.VISIBLE
                    r.status.text = phoneDownloadStatus ?: "下载完成"
                }
                phoneDownloadFailed -> {
                    r.button.text = "重试"
                    r.button.isEnabled = updateDownloading == null
                    r.button.alpha = if (r.button.isEnabled) 1f else 0.55f
                    r.progress.visibility = View.GONE
                    r.status.visibility = View.VISIBLE
                    r.status.text = phoneDownloadStatus ?: "下载失败"
                }
                else -> {
                    r.button.text = "下载"
                    r.button.isEnabled = updateDownloading == null
                    r.button.alpha = if (r.button.isEnabled) 1f else 0.55f
                    r.progress.visibility = View.GONE
                    r.status.visibility = if (phoneDownloadStatus.isNullOrBlank()) View.GONE else View.VISIBLE
                    if (!phoneDownloadStatus.isNullOrBlank()) r.status.text = phoneDownloadStatus
                }
            }
        }
        bandRowRefs?.let { r ->
            val p = bandDownloadProgress
            val active = updateDownloading == "band" && p in 0..99
            when {
                active -> {
                    r.button.text = "下载中"
                    r.button.isEnabled = false
                    r.button.alpha = 0.55f
                    r.progress.visibility = View.VISIBLE
                    r.progress.progress = p.coerceAtLeast(0)
                    r.status.visibility = View.VISIBLE
                    r.status.text = bandDownloadStatus ?: "下载中 $p%"
                }
                p >= 100 && !bandDownloadFailed -> {
                    r.button.text = "已完成"
                    r.button.isEnabled = false
                    r.button.alpha = 0.55f
                    r.progress.visibility = View.GONE
                    r.status.visibility = View.VISIBLE
                    r.status.text = bandDownloadStatus ?: "已保存到 Downloads，请用 AstroBox 安装"
                }
                bandDownloadFailed -> {
                    r.button.text = "重试"
                    r.button.isEnabled = updateDownloading == null
                    r.button.alpha = if (r.button.isEnabled) 1f else 0.55f
                    r.progress.visibility = View.GONE
                    r.status.visibility = View.VISIBLE
                    r.status.text = bandDownloadStatus ?: "下载失败"
                }
                else -> {
                    r.button.text = "下载"
                    r.button.isEnabled = updateDownloading == null
                    r.button.alpha = if (r.button.isEnabled) 1f else 0.55f
                    r.progress.visibility = View.GONE
                    r.status.visibility = if (bandDownloadStatus.isNullOrBlank()) View.GONE else View.VISIBLE
                    if (!bandDownloadStatus.isNullOrBlank()) r.status.text = bandDownloadStatus
                }
            }
        }
    }

    private fun startUpdateDownload(kind: String) {
        val release = latestRelease ?: return
        val asset = if (kind == "phone") release.phoneAsset else release.bandAsset
        if (asset == null) {
            toast("该安装包暂未发布")
            return
        }
        if (updateDownloading != null) {
            toast("正在下载其他文件，请稍候")
            return
        }
        if (kind == "band" && Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingBandDownload = true
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
                REQ_WRITE_STORAGE
            )
            return
        }
        updateDownloading = kind
        if (kind == "phone") {
            phoneDownloadProgress = 0
            phoneDownloadStatus = "准备下载…"
            phoneDownloadFailed = false
        } else {
            bandDownloadProgress = 0
            bandDownloadStatus = "准备下载…"
            bandDownloadFailed = false
        }
        refreshUpdateSheet()
        Thread({
            val dir = File(cacheDir, "update").apply { mkdirs() }
            val dest = File(dir, if (kind == "phone") "tiktik-update.apk" else asset.name)
            var error: String? = null
            try {
                UpdateChecker.download(asset.url, dest, asset.size) { pct ->
                    val capped = pct.coerceAtMost(99)
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        if (kind == "phone") {
                            if (phoneDownloadFailed) return@runOnUiThread
                            phoneDownloadProgress = capped
                            phoneDownloadStatus = "下载中 $pct%"
                        } else {
                            if (bandDownloadFailed) return@runOnUiThread
                            bandDownloadProgress = capped
                            bandDownloadStatus = "下载中 $pct%"
                        }
                        refreshUpdateSheet()
                    }
                }
                if (kind == "band") saveBandRpkToDownloads(dest, asset.name)
            } catch (e: Throwable) {
                error = e.message ?: "网络错误"
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (updateDownloading == kind) updateDownloading = null
                if (error != null) {
                    if (kind == "phone") {
                        phoneDownloadProgress = -1
                        phoneDownloadStatus = "下载失败：$error"
                        phoneDownloadFailed = true
                    } else {
                        bandDownloadProgress = -1
                        bandDownloadStatus = "下载失败：$error"
                        bandDownloadFailed = true
                    }
                    refreshUpdateSheet()
                } else if (kind == "phone") {
                    phoneDownloadProgress = 100
                    phoneDownloadStatus = "下载完成"
                    phoneDownloadFailed = false
                    refreshUpdateSheet()
                    tryInstallApk()
                } else {
                    bandDownloadProgress = 100
                    bandDownloadStatus = "已保存到 Downloads 目录，请用 AstroBox 安装"
                    bandDownloadFailed = false
                    refreshUpdateSheet()
                    toast("rpk 已保存到 Downloads，请用 AstroBox 安装")
                }
            }
        }, "tiktik-update-download-$kind").start()
    }

    private fun saveBandRpkToDownloads(src: File, name: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("无法写入 Downloads 目录")
            try {
                contentResolver.openOutputStream(uri)?.use { out ->
                    src.inputStream().use { it.copyTo(out) }
                } ?: throw IOException("无法写入 Downloads 目录")
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                contentResolver.update(uri, values, null, null)
            } catch (e: Throwable) {
                runCatching { contentResolver.delete(uri, null, null) }
                throw e
            }
        } else {
            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (!dir.exists()) dir.mkdirs()
            src.copyTo(File(dir, name), overwrite = true)
        }
        runCatching { src.delete() }
    }

    private fun tryInstallApk() {
        val apk = File(File(cacheDir, "update"), "tiktik-update.apk")
        if (!apk.exists() || apk.length() <= 0) {
            phoneDownloadProgress = -1
            phoneDownloadStatus = "安装包不存在，请重新下载"
            phoneDownloadFailed = true
            refreshUpdateSheet()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !packageManager.canRequestPackageInstalls()
        ) {
            pendingApkInstall = true
            phoneDownloadStatus = "请允许 tiktik 安装未知应用，返回后自动继续"
            refreshUpdateSheet()
            toast("请允许 tiktik 安装未知应用")
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:$packageName")
            )
            runCatching { startActivity(intent) }.onFailure {
                runCatching { startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)) }
                    .onFailure { toast("无法打开安装授权设置") }
            }
            return
        }
        pendingApkInstall = false
        phoneDownloadStatus = "正在打开系统安装界面…"
        refreshUpdateSheet()
        runCatching {
            val uri = FileProvider.getUriForFile(
                this,
                "$packageName.fileprovider",
                apk
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        }.onFailure { e ->
            phoneDownloadStatus = "打开安装界面失败：${e.message}"
            refreshUpdateSheet()
        }
    }

    private fun handlePendingApkInstallOnResume() {
        if (!pendingApkInstall) return
        val can = Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            packageManager.canRequestPackageInstalls()
        if (can) {
            pendingApkInstall = false
            tryInstallApk()
        } else {
            pendingApkInstall = false
            phoneDownloadStatus = "下载完成，点「安装」并允许安装未知应用"
            refreshUpdateSheet()
        }
    }

    private fun ignoreUpdateVersion(release: UpdateChecker.Release) {
        ignoredUpdateVersion = release.version
        getSharedPreferences("tickoff", MODE_PRIVATE).edit()
            .putString(PREF_UPDATE_IGNORED_VERSION, release.version)
            .apply()
        updateAttentionStopped = true
        bouncyWordmark?.setUpdateBouncing(false)
        updateSheet?.dismiss()
        toast("已忽略此版本 v${release.version}")
    }

    /**
     * 0.4.96：修改需要同步到手环的配置后提示。
     * 手环未连接时明确告知改动已保存、连接后会自动同步；
     * 已连接时沿用原来的手动同步提示。
     */
    private fun hintManualSync() {
        if (!TickoffService.running || !TickoffService.connected) {
            toast("当前未连接手环，设置已保存，连接手环后会自动同步")
            return
        }
        toast("已尝试同步配置。若手环没更新，请先在手环上打开 tiktik，再点「立即同步配置到手环」。")
    }

    private fun toast(message: String) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            runOnUiThread { toast(message) }
            return
        }
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
