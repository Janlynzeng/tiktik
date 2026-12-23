package com.tickoff.app

import android.app.AlarmManager
import android.bluetooth.BluetoothAdapter
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.xiaomi.xms.wearable.Wearable
import com.xiaomi.xms.wearable.message.MessageApi
import com.xiaomi.xms.wearable.message.OnMessageReceivedListener
import com.xiaomi.xms.wearable.node.Node
import com.xiaomi.xms.wearable.node.NodeApi
import com.xiaomi.xms.wearable.notify.NotifyApi
import com.xiaomi.xms.wearable.service.OnServiceConnectionListener
import com.xiaomi.xms.wearable.service.ServiceApi
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Date

/**
 * 前台守护服务：保持与手环的消息通道，接收「已完成 / 稍后」，
 * 并在手环请求配置时把手机端的完整习惯列表发下去。
 */
class TickoffService : Service() {

    private var nodeApi: NodeApi? = null
    private var messageApi: MessageApi? = null
    private var notifyApi: NotifyApi? = null
    private var serviceApi: ServiceApi? = null
    private var node: Node? = null
    private var listenerRegistered = false
    private var registeringListener = false
    private var listenerAttempt = 0
    private var connectAttempts = 0
    private var connecting = false
    // 0.4.89：蓝牙关闭时递增，作废还在途中的 connectedNodes 回调，避免旧结果把状态又写回已连接。
    private var connectGeneration = 0
    private var connectReason: String? = null
    // 0.4.54：配置发送失败单独计退避，不再和连接失败共用计数。
    // 连接可能一直是好的，只是这一包发不出去（例如配置超过链路上限）。
    // 连续失败到 MAX_SEND_FAILURES 就停止自动重试，避免无限 5 秒重连刷屏。
    private var sendFailureCount = 0
    private var lastSendFailureTag = ""
    @Volatile
    private var lastInboundAt = System.currentTimeMillis()
    private var pendingAckVersion = 0
    private var pendingAckTag = ""
    private var ackRetryTag = ""
    private var ackRetryCount = 0
    // 0.4.55：连续完成事件合并成一份配置再下发。以前每条 done 都立刻
    // sendConfig，连点四条会在手环上产生四份整配置；手环正好在翻习惯库
    // 时每份都要重建行/重写表盘，滑动手势会卡在表盘和习惯库之间。
    // 完成状态、闹钟、通知仍在 done 分支里即时处理，只推迟配置下发。
    private var doneConfigPending = false
    private val doneConfigSend = Runnable {
        doneConfigPending = false
        sendConfig("完成事件")
    }
    // 0.5.10：习惯新增/编辑/删除和启用开关连续操作时合并配置下发：
    // 停手 1.5 秒后只发最终状态一次，避免连点把配置版本刷出几十版。
    private var habitConfigPending = false
    private val habitConfigSend = Runnable {
        habitConfigPending = false
        connect("请求下发")
    }
    private val handler = Handler(Looper.getMainLooper())
    private var lastServiceStatus: String? = null
    // 0.4.50：习惯 / pending / 稍后记录的任何写入都触发重算，不依赖每个
    // 调用点记得刷新常驻通知。
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key != null && NOTIFY_PREFS_KEYS.contains(key)) {
            handler.post { refreshServiceNotification() }
        }
    }
    // 亮屏时重算一次常驻通知：只在手机本来就醒着时回调，不产生额外唤醒。
    private val screenOnReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_ON) refreshServiceNotification()
        }
    }
    // 0.4.89：系统蓝牙开关广播。穿戴 SDK 在蓝牙关掉时不一定回调
    // onServiceDisconnected，这里立刻把状态置为未连接；蓝牙打开后立刻重连。
    private val bluetoothStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != BluetoothAdapter.ACTION_STATE_CHANGED) return
            val state = intent.getIntExtra(
                BluetoothAdapter.EXTRA_STATE,
                BluetoothAdapter.ERROR
            )
            handler.post { handleBluetoothState(state) }
        }
    }
    private val connectRetry = Runnable { connect() }
    // 发送失败的重试：走一次完整连接 + 重注册监听再下发，和原来的行为
    // 一致，但由 sendFailureCount 控制节奏，失败次数够了就停。
    private val sendRetry = Runnable { connect("发送重试") }
    private val connectTimeout = Runnable {
        // 穿戴 SDK 在个别机型/模拟器上可能一直不回调，避免连接永远卡住。
        connecting = false
        bgLog(this, "后台守护连接超时，稍后重试")
        scheduleConnectRetry()
    }

    // 发送成功不等于手环收到。等带内容 tag 的 ack；超时后刷新一次监听并重发，
    // 仍没有确认就明确显示「未确认」，不再假装成功。
    private val ackCheck = Runnable {
        val version = pendingAckVersion
        val tag = pendingAckTag
        if (version == 0) return@Runnable
        val state = SyncStore.load(this)
        if (state.lastAckTag.isNotEmpty() && state.lastAckTag == tag) {
            pendingAckVersion = 0
            pendingAckTag = ""
            return@Runnable
        }
        if (ackRetryCount < 1) {
            ackRetryCount += 1
            bgLog(this, "配置 #${HabitStore.displayVersion(version)} 未确认，刷新监听并重发")
            connect("确认超时重发")
        } else {
            bgLog(this, "配置 #${HabitStore.displayVersion(version)} 未确认（手环应用可能不在前台）")
            SyncStore.finishManualSyncFail(this, "手环未确认，请在手环上打开 tiktik 后重试")
            pendingAckVersion = 0
            pendingAckTag = ""
        }
    }

    // 0.4.99：手动同步会话总超时。未收到确认 / 连接失败都在这里兜底，
    // 避免状态页按钮一直停在「同步中…」。
    private val manualSyncTimeout = Runnable {
        if (SyncStore.manualSyncWaiting(this)) {
            SyncStore.finishManualSyncFail(this, "手环未确认，请在手环上打开 tiktik 后重试")
            bgLog(this, "手动同步超时：手环未确认")
        }
    }

    // 小米穿戴服务可能静默丢掉监听，但连接和下发仍然正常。长时间没有
    // 任何上行时做一次静默重注册，避免必须重启 App 才恢复。
    private val listenerHealthCheck = object : Runnable {
        override fun run() {
            if (!running) return
            val now = System.currentTimeMillis()
            if (connected && node != null && !connecting &&
                now - lastInboundAt > LISTENER_HEALTH_MS
            ) {
                bgLog(this@TickoffService, "10 分钟无上行，刷新消息监听")
                refreshListener(null)
            }
            handler.postDelayed(this, LISTENER_HEALTH_MS)
        }
    }

    private val serviceConnectionListener = object : OnServiceConnectionListener {
        override fun onServiceConnected() {
            handler.post {
                bgLog(this@TickoffService, "穿戴服务已连接，重新注册消息监听")
                // SDK 服务重连后原来的 binder 监听可能已经失效，但 SDK
                // 内部的 listener 槽位不会被清空；必须自己 remove + add。
                listenerRegistered = false
                registeringListener = false
                connect("穿戴服务重连")
            }
        }

        override fun onServiceDisconnected() {
            handler.post {
                bgLog(this@TickoffService, "穿戴服务已断开")
                connectGeneration += 1
                connecting = false
                handler.removeCallbacks(connectTimeout)
                connected = false
                node = null
                nodeName = ""
                listenerRegistered = false
                registeringListener = false
                refreshServiceNotification()
                if (connectReason == null) connectReason = "重连补发"
                scheduleConnectRetry()
            }
        }
    }

    private val messageListener = OnMessageReceivedListener { _, message ->
        val text = try {
            String(message, Charsets.UTF_8)
        } catch (e: Exception) {
            return@OnMessageReceivedListener
        }
        handleMessage(text)
    }

    override fun onCreate() {
        super.onCreate()
        running = true
        lastInboundAt = System.currentTimeMillis()
        // 正常启动（用户打开 App / 闹钟已把服务拉回来）时清掉还没触发的
        // 自动拉起闹钟，避免多拉起一次；然后重新排看门狗。
        cancelScheduledRestart()
        ServiceWatchdog.schedule(this)
        Notifications.ensureChannels(this)
        // 覆盖安装 / 开机 / 进程重建后，AlarmManager 里的闹钟都没了，
        // 但 SnoozeStore 和待补 pending 还在；先把重复链补回来，
        // 否则通知会显示一个根本不会响的「下次」时间。
        AlarmScheduler.rescheduleAll(this)
        ensurePendingRepeats(rearmExisting = true)
        val initialStatus = buildServiceStatus()
        lastServiceStatus = initialStatus.summary + "\n" + initialStatus.detail.joinToString("\n")
        startForeground(
            Notifications.SERVICE_NOTIFICATION_ID,
            Notifications.serviceNotification(
                this,
                initialStatus.summary,
                initialStatus.detail
            )
        )
        ContextCompat.registerReceiver(
            this,
            screenOnReceiver,
            IntentFilter(Intent.ACTION_SCREEN_ON),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        ContextCompat.registerReceiver(
            this,
            bluetoothStateReceiver,
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .registerOnSharedPreferenceChangeListener(prefsListener)
        initSdk()
        connect()
        handler.postDelayed(listenerHealthCheck, LISTENER_HEALTH_MS)
        InstallReporter.reportAsync(this)
        bgLog(this, "后台守护已启动")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SEND_CONFIG -> {
                // 立即下发会携带最新配置，取消尚未触发的习惯变更合并计时。
                habitConfigPending = false
                handler.removeCallbacks(habitConfigSend)
                val delayMs = intent.getLongExtra(EXTRA_DELAY_MS, 0L)
                val manual = intent.getBooleanExtra(EXTRA_MANUAL_SYNC, false)
                if (delayMs > 0L) {
                    // 到点拉起手环后，页面还没准备好，第一次配置可能丢。
                    // 由服务延迟补推几次，覆盖手环冷启动。
                    handler.postDelayed({ connect("延迟补发") }, delayMs)
                } else {
                    if (manual) {
                        SyncStore.startManualSync(this)
                        handler.removeCallbacks(manualSyncTimeout)
                        handler.postDelayed(manualSyncTimeout, MANUAL_SYNC_TIMEOUT_MS)
                    }
                    // 每次主动同步都重新走一遍连接 + 监听注册。小米穿戴
                    // 服务可能静默丢掉监听；不能因为 listenerRegistered
                    // 还是 true 就直接下发，否则 ack 永远回不来。
                    connect("请求下发")
                }
            }
            ACTION_SEND_CONFIG_COALESCED -> {
                handler.removeCallbacks(habitConfigSend)
                habitConfigPending = true
                handler.postDelayed(habitConfigSend, HABIT_CONFIG_COALESCE_MS)
            }
            ACTION_CONNECT -> {
                connectAttempts = 0
                handler.removeCallbacks(connectRetry)
                connect("连接")
            }
            else -> if (!connected || node == null) connect()
        }
        refreshServiceNotification()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        running = false
        connected = false
        try {
            unregisterReceiver(screenOnReceiver)
        } catch (e: Exception) {
            // Ignore teardown errors.
        }
        try {
            unregisterReceiver(bluetoothStateReceiver)
        } catch (e: Exception) {
            // Ignore teardown errors.
        }
        try {
            getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .unregisterOnSharedPreferenceChangeListener(prefsListener)
        } catch (e: Exception) {
            // Ignore teardown errors.
        }
        handler.removeCallbacks(listenerHealthCheck)
        handler.removeCallbacks(ackCheck)
        // 0.4.55：服务销毁前把还没发出去的「完成事件」配置补发一次，
        // 不让 1.5 秒合并窗口把最后一次完成吞掉。
        if (doneConfigPending) {
            doneConfigPending = false
            sendConfig("完成事件")
        }
        if (habitConfigPending) {
            habitConfigPending = false
            handler.removeCallbacks(habitConfigSend)
            sendConfig("请求下发")
        }
        handler.removeCallbacksAndMessages(null)
        try {
            serviceApi?.unregisterServiceConnectionListener(serviceConnectionListener)
        } catch (e: Exception) {
            // Ignore teardown errors.
        }
        val api = messageApi
        val n = node
        if (listenerRegistered && api != null && n != null) {
            try {
                api.removeListener(n.id)
            } catch (e: Exception) {
                // Ignore teardown errors.
            }
        }
        listenerRegistered = false
        registeringListener = false
        bgLog(this, "后台守护已停止")
        super.onDestroy()
    }

    /**
     * 0.4.70：ColorOS 在用户把 App 从最近任务上滑清掉时，会直接杀掉
     * 进程和前台服务；这是「用户主动移除」，START_STICKY 不会把它拉
     * 回来。这里在进程死前排一个 2 秒后的精确闹钟——闹钟由系统保管，
     * 进程没了也会到点触发 ServiceRestartReceiver，把服务重新拉起。
     *
     * 注意：12-11 实测 ColorOS 上滑清进程**不会**触发这个回调，所以
     * 0.4.71 增加 ServiceWatchdog 周期性自检兜底；这里保留作为其它
     * 系统 / 场景的快路径。
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (running) scheduleRestartAfterTaskRemoval()
        super.onTaskRemoved(rootIntent)
    }

    private fun scheduleRestartAfterTaskRemoval() {
        val alarmManager = getSystemService(AlarmManager::class.java)
        if (alarmManager == null) {
            bgLog(this, "自动拉起排程失败: 取不到 AlarmManager")
            return
        }
        val triggerAt = SystemClock.elapsedRealtime() + TASK_REMOVED_RESTART_DELAY_MS
        val pendingIntent = restartPendingIntent()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                !alarmManager.canScheduleExactAlarms()
            ) {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    triggerAt,
                    pendingIntent
                )
                bgLog(this, "从最近任务被移除，已排非精确闹钟自动拉起后台守护")
            } else {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    triggerAt,
                    pendingIntent
                )
                bgLog(
                    this,
                    "从最近任务被移除，${TASK_REMOVED_RESTART_DELAY_MS / 1000} 秒后自动拉起后台守护"
                )
            }
        } catch (e: Exception) {
            try {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    triggerAt,
                    pendingIntent
                )
                bgLog(this, "精确闹钟不可用，已排普通闹钟自动拉起: ${e.message}")
            } catch (e2: Exception) {
                bgLog(this, "自动拉起排程失败: ${e2.message}")
            }
        }
    }

    // 服务已经正常启动/已被闹钟拉起时，清掉还没触发的重新拉起闹钟。
    private fun cancelScheduledRestart() {
        val alarmManager = getSystemService(AlarmManager::class.java) ?: return
        try {
            alarmManager.cancel(restartPendingIntent())
        } catch (e: Exception) {
            // 取消失败不影响主流程。
        }
    }

    private fun restartPendingIntent(): PendingIntent {
        val intent = Intent(this, ServiceRestartReceiver::class.java)
            .setAction(ServiceRestartReceiver.ACTION_RESTART_SERVICE)
        return PendingIntent.getBroadcast(
            this,
            RESTART_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun initSdk() {
        try {
            nodeApi = Wearable.getNodeApi(applicationContext)
            messageApi = Wearable.getMessageApi(applicationContext)
            notifyApi = Wearable.getNotifyApi(applicationContext)
            serviceApi = Wearable.getServiceApi(applicationContext)
            serviceApi?.registerServiceConnectionListener(serviceConnectionListener)
        } catch (e: Throwable) {
            bgLog(this, "后台 SDK 初始化失败: ${e.message}")
        }
    }

    private fun connect(reason: String? = null) {
        if (reason != null) connectReason = reason
        if (connecting) return
        val api = nodeApi ?: return
        connecting = true
        val gen = ++connectGeneration
        handler.removeCallbacks(connectTimeout)
        handler.postDelayed(connectTimeout, 10_000L)
        api.connectedNodes
            .addOnSuccessListener { nodes ->
                if (gen != connectGeneration) return@addOnSuccessListener
                connecting = false
                handler.removeCallbacks(connectTimeout)
                val found = nodes.firstOrNull()
                if (found == null) {
                    connected = false
                    node = null
                    nodeName = ""
                    bgLog(this, "后台守护: 未找到手环，稍后重试")
                    refreshServiceNotification()
                    scheduleConnectRetry()
                    return@addOnSuccessListener
                }
                node = found
                connected = true
                nodeName = found.name
                // 连接本身成功，连接级退避可以清零；发送失败另有
                // sendFailureCount 控制，不能在这里把它的计数一起清掉。
                connectAttempts = 0
                handler.removeCallbacks(connectRetry)
                bgLog(this, "后台守护: 已连接 ${found.name}")
                refreshServiceNotification()
                // 不能信任 listenerRegistered：小米穿戴服务可能已经静默
                // 丢掉旧监听，而标志还是 true。每次连接成功都重新 remove +
                // add，注册成功后再下发配置，保证 ack 有地方收。
                listenerRegistered = false
                registeringListener = false
                val sendReason = connectReason ?: "连接成功"
                connectReason = null
                registerListener(sendReason)
                // 0.4.46：到点那一刻链路断着、提醒没送到手环的，连接一恢复
                // 就补拉一次。延迟一点，先让监听注册和配置下发拿到通道。
                handler.postDelayed({ maybeLaunchForPending() }, 800L)
            }
            .addOnFailureListener { e ->
                if (gen != connectGeneration) return@addOnFailureListener
                connecting = false
                handler.removeCallbacks(connectTimeout)
                connected = false
                node = null
                nodeName = ""
                bgLog(this, "后台守护连接失败: ${e.message}")
                refreshServiceNotification()
                scheduleConnectRetry()
            }
    }

    private fun handleBluetoothState(state: Int) {
        when (state) {
            BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> {
                val wasConnected = connected || node != null
                connectGeneration += 1
                connecting = false
                handler.removeCallbacks(connectTimeout)
                connected = false
                node = null
                nodeName = ""
                listenerRegistered = false
                registeringListener = false
                if (wasConnected) {
                    bgLog(this, "蓝牙已关闭，手环状态更新为未连接")
                }
                refreshServiceNotification()
            }
            BluetoothAdapter.STATE_ON -> {
                bgLog(this, "蓝牙已打开，重新连接手环")
                connectAttempts = 0
                handler.removeCallbacks(connectRetry)
                connect("蓝牙恢复")
            }
        }
    }

    private fun scheduleConnectRetry() {
        if (!running) return
        connectAttempts += 1
        val delayMs = when {
            connectAttempts <= 6 -> 5_000L
            connectAttempts <= 12 -> 15_000L
            else -> 60_000L
        }
        handler.removeCallbacks(connectRetry)
        handler.postDelayed(connectRetry, delayMs)
    }

    /**
     * 0.4.54：配置发送失败后的退避（5s → 15s → 60s → 5min）。
     * 连续失败到 MAX_SEND_FAILURES 后不再自动重试，等手环下一次
     * hello / request_config 或用户在手机上手动同步。否则连接一直
     * 成功、发送一直失败，会退化成每 5 秒一次的无限重连循环。
     */
    private fun scheduleSendRetry() {
        if (!running) return
        if (sendFailureCount >= MAX_SEND_FAILURES) {
            if (sendFailureCount == MAX_SEND_FAILURES) {
                bgLog(this, "配置连续发送失败 ${sendFailureCount} 次，暂停自动重试（等手环请求或手动同步）")
            }
            return
        }
        val delayMs = when (sendFailureCount) {
            1 -> 5_000L
            2 -> 15_000L
            3 -> 60_000L
            else -> 300_000L
        }
        handler.removeCallbacks(sendRetry)
        handler.postDelayed(sendRetry, delayMs)
    }

    /**
     * 强制重注册监听。sendReason 为 null 时只修复监听，不主动下发配置
     * （用于长时间没有上行时的后台自检）。
     */
    private fun refreshListener(sendReason: String?) {
        if (messageApi == null || node == null) {
            if (sendReason != null) connect(sendReason) else connect()
            return
        }
        listenerRegistered = false
        registeringListener = false
        registerListener(sendReason)
    }

    private fun registerListener(sendReason: String? = "监听注册") {
        val api = messageApi ?: return
        val n = node ?: return
        if (registeringListener) return
        if (listenerRegistered) return

        registeringListener = true
        listenerAttempt += 1
        val attempt = listenerAttempt

        // Wear SDK 在进程内只保留一个消息 listener 槽位。如果上一次注册
        // 对应的 binder 已经失效（例如小米运动健康服务重连），直接
        // addListener 会报 "you have registered"，必须先 remove 再 add。
        handler.postDelayed({
            if (attempt == listenerAttempt && registeringListener && !listenerRegistered) {
                bgLog(this, "清理旧消息监听超时，重试注册")
                registeringListener = false
                registerListener(sendReason)
            }
        }, 5_000L)

        api.removeListener(n.id)
            .addOnSuccessListener {
                if (attempt != listenerAttempt) return@addOnSuccessListener
                bgLog(this, "已清理旧消息监听")
                addMessageListener(api, n.id, attempt, sendReason)
            }
            .addOnFailureListener { e ->
                if (attempt != listenerAttempt) return@addOnFailureListener
                // 第一次注册时本来就"没有注册过"，这个失败是预期内的。
                bgLog(this, "清理旧消息监听: ${e.message}")
                addMessageListener(api, n.id, attempt, sendReason)
            }
    }

    private fun addMessageListener(
        api: MessageApi,
        nodeId: String,
        attempt: Int,
        sendReason: String?
    ) {
        api.addListener(nodeId, messageListener)
            .addOnSuccessListener {
                if (attempt != listenerAttempt) return@addOnSuccessListener
                listenerRegistered = true
                registeringListener = false
                handler.removeCallbacks(connectRetry)
                bgLog(this, "后台消息监听已注册")
                if (sendReason != null) sendConfig(sendReason)
            }
            .addOnFailureListener { e ->
                if (attempt != listenerAttempt) return@addOnFailureListener
                listenerRegistered = false
                registeringListener = false
                bgLog(this, "后台消息监听注册失败: ${e.message}")
                // 监听失败不代表下发失败：先把配置尽力送到手环，再重连。
                // 这次 ack 很可能收不到，界面会显示「未确认」。
                if (sendReason != null) sendConfig(sendReason)
                scheduleConnectRetry()
            }
    }

    private fun handleMessage(text: String) {
        lastInboundAt = System.currentTimeMillis()
        val obj = try {
            JSONObject(text)
        } catch (e: Exception) {
            lastMessage = text
            bgLog(this, "手环 → 手机(后台): $text")
            return
        }
        val type = obj.optString("type")
        if (type == "ping") {
            // 应用级在场探测（0.4.131）：手环触摸表盘/滑到表盘页/亮屏时
            // 发来，最多 5 秒一次。立刻回 pong，不写日志、也不占用
            // lastMessage（那是给手机界面看的“最后一条有内容的上行”）。
            sendPong()
            return
        }
        lastMessage = text
        bgLog(this, "手环 → 手机(后台): $text")
        val now = System.currentTimeMillis()
        when (type) {
            "hello" -> {
                val appliedVersion = obj.optInt("appliedVersion", 0)
                val appliedTag = obj.optString("appliedTag", "")
                rememberBandState(appliedVersion, appliedTag, now)
                bgLog(
                    this,
                    "手环上线，后台检查配置" + bandStateSuffix(appliedVersion, appliedTag)
                )
                maybeSendConfig("手环上线", appliedTag, appliedVersion, now)
            }
            "request_config" -> {
                val appliedVersion = obj.optInt("appliedVersion", 0)
                val appliedTag = obj.optString("appliedTag", "")
                rememberBandState(appliedVersion, appliedTag, now)
                bgLog(
                    this,
                    "手环请求配置，后台检查配置" + bandStateSuffix(appliedVersion, appliedTag)
                )
                maybeSendConfig("手环请求", appliedTag, appliedVersion, now)
            }
            "ack" -> {
                val version = obj.optInt("version", 0)
                val tag = obj.optString("tag", "")
                val ok = obj.optBoolean("ok", true)
                val source = obj.optString("source", "focus")
                val error = obj.optString("error", "")
                val count = obj.optInt("habits", -1)
                val countSuffix = if (count >= 0) "（$count 个）" else ""
                val sourceSuffix = if (source == "settings") "（设置页）" else ""
                val previous = SyncStore.load(this)
                // 手环可能一次补发多条旧 ack（例如 1209、1210、1213 一起到）。
                // 旧包不能把更新的确认状态覆盖回去。
                val tagMatchesSent = tag.isNotEmpty() && tag == previous.lastSentTag
                val newer = version >= previous.lastAckVersion
                if (newer || tagMatchesSent) {
                    val storedTag = if (tag.isNotEmpty()) tag else previous.lastAckTag
                    SyncStore.saveAck(
                        this,
                        maxOf(version, previous.lastAckVersion),
                        storedTag,
                        ok,
                        if (ok) "" else error,
                        now
                    )
                }
                val satisfiesPending =
                    (tag.isNotEmpty() && (tag == pendingAckTag || tagMatchesSent)) ||
                        (pendingAckVersion > 0 && version >= pendingAckVersion)
                val manual = SyncStore.loadManualSync(this)
                if (ok) {
                    // 0.5.01：ack 成功同样代表手环实际已应用该版本，同步更新手环版本，
                    // 避免设置页 hello 留下的旧上报让状态页一直显示「落后 N 版」。
                    val applied = maxOf(version, previous.lastAckVersion)
                    if (applied > 0 && applied >= previous.lastBandVersion &&
                        (newer || tagMatchesSent)
                    ) {
                        SyncStore.saveBand(
                            this,
                            applied,
                            if (tag.isNotEmpty()) tag else previous.lastAckTag,
                            now
                        )
                    }
                    // 手环确认了，说明链路和发送都正常：清掉发送失败退避。
                    sendFailureCount = 0
                    lastSendFailureTag = ""
                    handler.removeCallbacks(sendRetry)
                    if (satisfiesPending) {
                        pendingAckVersion = 0
                        pendingAckTag = ""
                        handler.removeCallbacks(ackCheck)
                        handler.removeCallbacks(manualSyncTimeout)
                        if (manual.state == SyncStore.MANUAL_WAITING &&
                            previous.lastSentAt >= manual.startedAt - 500L
                        ) {
                            SyncStore.finishManualSyncOk(this)
                        }
                    }
                    bgLog(this, "手环确认配置 #${HabitStore.displayVersion(version)}$countSuffix$sourceSuffix")
                } else {
                    if (satisfiesPending) {
                        pendingAckVersion = 0
                        pendingAckTag = ""
                        handler.removeCallbacks(ackCheck)
                        handler.removeCallbacks(manualSyncTimeout)
                        if (manual.state == SyncStore.MANUAL_WAITING) {
                            SyncStore.finishManualSyncFail(
                                this,
                                "手环应用配置失败，请重试" +
                                    if (error.isNotEmpty()) "（$error）" else ""
                            )
                        }
                    }
                    bgLog(
                        this,
                        "手环应用配置失败 #${HabitStore.displayVersion(version)}$countSuffix$sourceSuffix: " +
                            error.ifEmpty { "未知错误" }
                    )
                }
            }
            "done" -> {
                val id = obj.optString("habitId")
                val slotId = obj.optString("slotId", "")
                val date = obj.optString("date", HabitStore.dateKey(java.util.Date()))
                val name = obj.optString("name", id)
                val at = obj.optLong("at", 0L)
                val isTest = obj.optBoolean("test", false)
                if (id.isNotEmpty()) {
                    if (isTest) {
                        // 测试提醒点完成：只清掉这条测试提醒，不写任何真实
                        // 完成状态，也不碰这个时段的真实闹钟/通知。
                        if (slotId.isBlank()) {
                            ReminderState.remove(this, id)
                        } else {
                            ReminderState.removeSlot(this, id, slotId)
                            AlarmScheduler.cancelTestSnooze(this, id, slotId)
                            Notifications.cancelTestReminder(this, id, slotId)
                        }
                        bgLog(this, "测试提醒已完成（不写真实状态）: $name")
                    } else {
                        val updated = HabitStore.markSlotDone(this, id, slotId, date)
                        // 完成即结束这条时段的稍后/自动重复链。
                        if (slotId.isBlank()) {
                            SnoozeStore.removeHabit(this, id)
                        } else {
                            SnoozeStore.removeSlot(this, id, slotId)
                        }
                        if (updated == null) {
                            bgLog(this, "完成事件找不到习惯: $id")
                        } else if (slotId.isBlank()) {
                            // 旧手环只报 habitId：按完成当天所有时段处理。
                            ReminderState.remove(this, id)
                            AlarmScheduler.cancelAllSnoozes(this, updated)
                            Notifications.cancelHabitReminders(this, updated)
                        } else if (HabitStore.isDoneToday(this, updated)) {
                            // 最后一个时段完成：这一天的提醒全部清掉。
                            ReminderState.remove(this, id)
                            AlarmScheduler.cancelAllSnoozes(this, updated)
                            Notifications.cancelHabitReminders(this, updated)
                        } else {
                            // 只清这个时段，其他时段继续保留。
                            ReminderState.removeTriggeredBefore(this, id, slotId, at)
                            AlarmScheduler.cancelSnooze(this, id, slotId)
                            Notifications.cancelReminder(this, id, slotId)
                        }
                        bgLog(this, "手环完成: $name ${if (slotId.isNotBlank()) "slot=$slotId" else ""}")
                    }
                }
                scheduleDoneConfigSend()
            }
            "skip" -> {
                val id = obj.optString("habitId")
                val slotId = obj.optString("slotId", "")
                val date = obj.optString("date", HabitStore.dateKey(java.util.Date()))
                val name = obj.optString("name", id)
                val at = obj.optLong("at", 0L)
                val isTest = obj.optBoolean("test", false)
                if (id.isNotEmpty()) {
                    if (isTest) {
                        if (slotId.isBlank()) {
                            ReminderState.remove(this, id)
                        } else {
                            ReminderState.removeSlot(this, id, slotId)
                            AlarmScheduler.cancelTestSnooze(this, id, slotId)
                            Notifications.cancelTestReminder(this, id, slotId)
                        }
                        bgLog(this, "测试提醒已跳过（不写真实状态）: $name")
                    } else {
                        val updated = HabitStore.markSlotSkipped(this, id, slotId, date)
                        if (slotId.isBlank()) {
                            SnoozeStore.removeHabit(this, id)
                        } else {
                            SnoozeStore.removeSlot(this, id, slotId)
                        }
                        if (updated == null) {
                            bgLog(this, "跳过事件找不到习惯: $id")
                        } else if (slotId.isBlank()) {
                            ReminderState.remove(this, id)
                            AlarmScheduler.cancelAllSnoozes(this, updated)
                            Notifications.cancelHabitReminders(this, updated)
                        } else {
                            ReminderState.removeTriggeredBefore(this, id, slotId, at)
                            AlarmScheduler.cancelSnooze(this, id, slotId)
                            Notifications.cancelReminder(this, id, slotId)
                        }
                        bgLog(this, "手环跳过: $name ${if (slotId.isNotBlank()) "slot=$slotId" else ""}")
                    }
                }
                scheduleDoneConfigSend()
            }
            "snooze" -> {
                val id = obj.optString("habitId")
                val rawSlotId = obj.optString("slotId", "")
                val minutes = obj.optInt("minutes", 5).coerceIn(1, 120)
                val isTest = obj.optBoolean("test", false)
                val until = obj.optLong("until", 0L)
                val habit = HabitStore.get(this, id)
                if (habit == null) {
                    bgLog(this, "稍后事件找不到习惯: $id")
                } else {
                    val slot = resolveSlot(habit, rawSlotId)
                    if (slot == null) {
                        bgLog(this, "稍后事件找不到时段: $id slot=$rawSlotId")
                    } else if (isTest) {
                        // 测试稍后：排一条测试闹钟再走一遍完整提醒，
                        // 不写真实稍后闹钟，也不清真实提醒。
                        AlarmScheduler.scheduleSnooze(this, habit, slot, minutes, isTest = true)
                        ReminderState.removeSlot(this, id, slot.id)
                        Notifications.cancelTestReminder(this, id, slot.id)
                        val time = HabitStore.formatTime(slot.hour, slot.minute)
                        bgLog(this, "已安排测试稍后: ${habit.name} $time +$minutes 分钟")
                        sendConfig("稍后事件")
                    } else if (HabitStore.isSlotSkipped(habit, java.util.Date(), slot.id)) {
                        bgLog(this, "稍后事件对应时段已跳过，忽略: ${habit.name}")
                        SnoozeStore.removeSlot(this, id, slot.id)
                        AlarmScheduler.cancelSnooze(this, id, slot.id)
                        ReminderState.removeSlot(this, id, slot.id)
                        Notifications.cancelReminder(this, id, slot.id)
                    } else if (until > 0L && until <= now + SNOOZE_MIN_LEAD_MS) {
                        // 0.4.47：稍后的 until 已经到（或只剩不到 2 秒）时事件
                        // 才送到，通常是手环离线时点的、在队列里等到重连。判断
                        // 标准是**完成状态**，不是时间：
                        //   已完成 → 本来就没事了，忽略；
                        //   未完成 → 不排「现在 + N 分钟」的闹钟（手环本地在
                        //            until 已经自己弹过，再排只会在几分钟后多响
                        //            一次），但要保证手机留一条 pending，让重连
                        //            自动拉起 / 下次打开配置继续补。
                        // 不在这里主动下发配置：手环此刻正显示这条提醒，再推
                        // 一份会被当成新提醒，把震动重启一次。
                        val done = HabitStore.isDoneToday(this, habit) ||
                            HabitStore.isSlotDone(habit, java.util.Date(), slot.id) ||
                            HabitStore.isSlotSkipped(habit, java.util.Date(), slot.id)
                        if (done) {
                            bgLog(this, "稍后事件对应时段已完成，忽略: ${habit.name}")
                        } else {
                            val hasPending = ReminderState.load(this).any {
                                it.optString("habitId") == id &&
                                    it.optString("slotId") == slot.id
                            }
                            if (hasPending) {
                                bgLog(this, "稍后事件迟到但未完成，保留已有 pending: ${habit.name}")
                            } else {
                                // triggerAt 用现在：它比手环 seenPendingAt 新，下次
                                // 配置到达时手环会重新把这条提醒弹出来。
                                ReminderState.upsert(this, habit, slot, isSnooze = true)
                                bgLog(this, "稍后事件迟到但未完成，补记 pending: ${habit.name}")
                            }
                        }
                    } else {
                        // 未过期（或旧手环没带 until）：按 until 的绝对时间排，
                        // 而不是「收到事件的时刻 + N 分钟」。补发/延迟送达时
                        // 两种算法会差出几分钟，导致手机比手环本地晚响一次。
                        val triggerAt = if (until > now) until
                            else now + minutes * 60_000L
                        AlarmScheduler.scheduleSnoozeAt(this, habit, slot, triggerAt)
                        // 手环选的稍后时刻：常驻通知用它显示「下一条（稍后）」。
                        // 记下时段所属日期，跨天后不能再被当成今天的记录。
                        SnoozeStore.set(
                            this,
                            id,
                            slot.id,
                            triggerAt,
                            HabitStore.dateKey(Date())
                        )
                        // 只清这条时段旧的 pending；其他时段继续保留。
                        ReminderState.removeTriggeredBefore(
                            this,
                            id,
                            rawSlotId,
                            System.currentTimeMillis()
                        )
                        Notifications.cancelReminder(this, id, slot.id)
                        val time = HabitStore.formatTime(slot.hour, slot.minute)
                        bgLog(this, "已安排稍后: ${habit.name} $time（${if (until > now) "按 until" else "按 +$minutes 分钟"}）")
                        sendConfig("稍后事件")
                    }
                }
            }
        }
        // 手环事件可能带回一条没有重复链的待补（例如迟到补发的稍后），
        // 顺手补齐，再刷新通知。
        ensurePendingRepeats()
        refreshServiceNotification()
    }

    /**
     * 应用级在场探测的回包。手环只认“真正收到这条消息”为 App 可达，
     * 所以这里必须走和配置一样的 sendMessage；失败就等手环下一次探测，
     * 不写日志避免每 5 秒刷一条。
     */
    private fun sendPong() {
        val api = messageApi ?: return
        val n = node ?: return
        val payload = JSONObject().apply {
            put("type", "pong")
            put("at", System.currentTimeMillis())
        }
        try {
            api.sendMessage(n.id, payload.toString().toByteArray(Charsets.UTF_8))
                .addOnFailureListener { }
        } catch (e: Throwable) {
            // 忽略：手环等不到 pong 会重试或变空心。
        }
    }

    private data class ServiceStatus(val summary: String, val detail: List<String>)

    private data class UpcomingReminder(
        val at: Long,
        val habit: Habit,
        val slot: ReminderSlot,
        val snooze: Boolean
    )

    private data class MissedReminder(
        val habit: Habit,
        val slot: ReminderSlot,
        val nextAt: Long?
    )

    /**
     * 常驻通知内容：手环连接状态 + 下一条即将提醒 + 今天响过但没处理的「待补」。
     *
     * - 下一条：今天还没到点的未完成时段，以及正在稍后/自动重复等待中的提醒。
     * - 待补：ReminderState 里今天真正响过、还没处理的 pending。按今天的
     *   日期过滤，避免把昨天遗留的 pending 算进来；晚加的习惯因为没响过，
     *   也不会出现在这里。
     */
    private fun buildServiceStatus(): ServiceStatus {
        val habits = HabitStore.load(this).filter { it.enabled }
        val now = System.currentTimeMillis()
        val today = Date(now)
        val todayKey = HabitStore.dateKey(today)
        val waits = SnoozeStore.load(this)
            // 只认今天时段的记录。旧版本记录（slotDate 为空）和昨天的
            // 残留一律不展示，避免出现「今天第一条约 12:30，通知却说 08:28」。
            .filter { it.slotDate == todayKey }
            .associateBy { it.habitId + "#" + it.slotId }
        val dueToday = habits.any { HabitStore.isDueOn(it, today) }

        // 下一条：今天还没到点的常规时段。
        var upcoming: UpcomingReminder? = null
        for (habit in habits) {
            if (!HabitStore.isDueOn(habit, today)) continue
            for (slot in HabitStore.slotsForDate(habit, today)) {
                if (HabitStore.isSlotDone(habit, today, slot.id) || HabitStore.isSlotSkipped(habit, today, slot.id)) continue
                val at = todayAt(slot, now)
                // 当前这一分钟仍算「还没到点」。
                if (now - at >= 60_000L) continue
                if (upcoming == null || at < upcoming.at) {
                    upcoming = UpcomingReminder(at, habit, slot, false)
                }
            }
        }
        // 稍微后 / 自动重复等待中的提醒；它可能比常规时段更早。
        for (wait in waits.values) {
            if (wait.at <= now) continue
            if (HabitStore.dateKey(Date(wait.at)) != todayKey) continue
            val habit = habits.firstOrNull { it.id == wait.habitId } ?: continue
            if (!HabitStore.isDueOn(habit, today)) continue
            val slot = HabitStore.slotsForDate(habit, today)
                .firstOrNull { it.id == wait.slotId } ?: continue
            if (HabitStore.isSlotDone(habit, today, slot.id) || HabitStore.isSlotSkipped(habit, today, slot.id)) continue
            if (upcoming == null || wait.at < upcoming.at) {
                upcoming = UpcomingReminder(wait.at, habit, slot, true)
            }
        }

        // 待补：今天真正响过、还没处理的提醒。
        val missed = mutableListOf<MissedReminder>()
        for (pending in ReminderState.load(this)) {
            if (pending.optBoolean("test", false)) continue
            if (pending.optString("date", todayKey) != todayKey) continue
            val habit = habits.firstOrNull { it.id == pending.optString("habitId") }
                ?: continue
            if (!HabitStore.isDueOn(habit, today)) continue
            val slot = HabitStore.slotsForDate(habit, today)
                .firstOrNull { it.id == pending.optString("slotId") } ?: continue
            if (HabitStore.isSlotDone(habit, today, slot.id) || HabitStore.isSlotSkipped(habit, today, slot.id)) continue
            val waitAt = waits[habit.id + "#" + slot.id]?.at
                // 只认今天还会响的链；不跨天，也不显示明天。
                ?.takeIf { it > now && HabitStore.dateKey(Date(it)) == todayKey }
            missed.add(MissedReminder(habit, slot, waitAt))
        }
        missed.sortBy { it.slot.hour * 60 + it.slot.minute }

        val bandName = nodeName
        val bandConnected = connected && bandName.isNotEmpty()
        // 服务刚启动、还在连接中时不要抢先显示「未连接」。
        val bandLong = when {
            bandConnected -> "手环：已连接 $bandName"
            connecting -> "手环：连接中…"
            else -> "手环：未连接"
        }
        val bandShort = when {
            bandConnected -> "已连接"
            connecting -> "连接中"
            else -> "未连接"
        }

        val upcomingLabel = upcoming?.let {
            "${it.habit.name} ${clockLabel(it.at)}" + if (it.snooze) "（稍后）" else ""
        }
        val missedLine = if (missed.isEmpty()) null else buildMissedLine(missed)

        val summary: String
        val statusLine: String
        when {
            habits.isEmpty() -> {
                summary = "还没有习惯 · 手环$bandShort"
                statusLine = "还没有习惯"
            }
            upcomingLabel != null -> {
                summary = "$upcomingLabel · 手环$bandShort"
                statusLine = "下一条：$upcomingLabel"
            }
            missed.isNotEmpty() -> {
                summary = "${missed.size} 条待补 · 手环$bandShort"
                statusLine = missedLine ?: "${missed.size} 条待补"
            }
            !dueToday -> {
                summary = "今天没有安排 · 手环$bandShort"
                statusLine = "今天没有安排"
            }
            else -> {
                summary = "今天提醒已完成 · 手环$bandShort"
                statusLine = "今天提醒已完成"
            }
        }
        val detail = mutableListOf(bandLong, statusLine)
        // 有下一条时，「待补」单独再占一行。
        if (upcomingLabel != null && missedLine != null) detail.add(missedLine)
        detail.add("正在守护习惯提醒")
        return ServiceStatus(summary = summary, detail = detail)
    }

    /** 「待补」明细：最多列 3 条，其余写「等 N 条」。 */
    private fun buildMissedLine(missed: List<MissedReminder>): String {
        val shown = missed.take(3).joinToString("、") { item ->
            val original = HabitStore.formatTime(item.slot.hour, item.slot.minute)
            // 只有今天还有重复链时才写「下次」；链结束（含接近 24:00）不写，
            // 绝不显示明天的常规闹钟。
            val next = item.nextAt?.let { clockLabel(it) }
            if (next != null) "${item.habit.name} $original（下次 $next）"
            else "${item.habit.name} $original"
        }
        val suffix = if (missed.size > 3) " 等 ${missed.size} 条" else ""
        return "待补：$shown$suffix"
    }

    /** 今天的某个时刻（slot 对应的今天时间戳）。 */
    private fun todayAt(slot: ReminderSlot, now: Long): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = now
        cal.set(Calendar.HOUR_OF_DAY, slot.hour)
        cal.set(Calendar.MINUTE, slot.minute)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun clockLabel(at: Long): String {
        val cal = Calendar.getInstance()
        cal.timeInMillis = at
        return HabitStore.formatTime(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE))
    }

    /**
     * 0.4.51：把「稍后 / 未完成自动重复」闹钟补齐。
     *
     * - 覆盖安装、开机、进程重建会取消 AlarmManager 里所有闹钟，但
     *   SnoozeStore 和待补 pending 还在；不补排就会出现「通知说下次
     *   19:55，实际不响」。
     * - 旧版本留下的待补（今天响过、没处理）也要立刻接上重复链，
     *   这样「下次」是今天 30 分钟后；链结束（接近 24:00）就不显示
     *   「下次」，绝不退回到明天的常规闹钟。
     * - rearmExisting = true 时把已有记录也重新 arm 一遍（服务重建时）；
     *   普通消息处理只补缺失的，避免反复 setAlarmClock。
     */
    private fun ensurePendingRepeats(rearmExisting: Boolean = false) {
        val now = System.currentTimeMillis()
        val today = Date(now)
        val todayKey = HabitStore.dateKey(today)
        val habits = HabitStore.load(this)
        val nextAt = now + AlarmScheduler.AUTO_REPEAT_MINUTES * 60_000L
        val canRepeatToday = HabitStore.dateKey(Date(nextAt)) == todayKey

        // 1) 已有的稍后/重复记录：失效的清掉，未来的（必要时）重新排队。
        for (wait in SnoozeStore.load(this)) {
            val habit = habits.firstOrNull { it.id == wait.habitId }
            if (habit == null || !habit.enabled || !HabitStore.isDueOn(habit, today)) {
                AlarmScheduler.cancelSnooze(this, wait.habitId, wait.slotId)
                SnoozeStore.removeSlot(this, wait.habitId, wait.slotId)
                continue
            }
            val slot = HabitStore.slotsForDate(habit, today)
                .firstOrNull { it.id == wait.slotId }
            if (slot == null || HabitStore.isSlotDone(habit, today, slot.id) ||
                HabitStore.isSlotSkipped(habit, today, slot.id)) {
                AlarmScheduler.cancelSnooze(this, wait.habitId, wait.slotId)
                SnoozeStore.removeSlot(this, wait.habitId, wait.slotId)
                continue
            }
            // 0.4.53：记录必须属于今天的这个时段。旧版本记录没有 slotDate，
            // 昨天的记录 slotDate 也是昨天——它们过点后一律不能「复活」成
            // 今天 now+30 的新链。0.4.51/52 正是这样把 11-29 深夜的重复
            // 等待变成了 11-30 08:28 的「稍后」，而当天第一条其实是 12:30。
            if (wait.slotDate != todayKey) {
                if (wait.slotDate.isEmpty() || wait.at <= now) {
                    AlarmScheduler.cancelSnooze(this, wait.habitId, wait.slotId)
                    SnoozeStore.removeSlot(this, wait.habitId, wait.slotId)
                    continue
                }
                // 跨零点的手动稍后（昨天点 60 分钟、at 落在今天）：保留原时刻。
                if (rearmExisting) {
                    AlarmScheduler.scheduleSnoozeAt(
                        this,
                        habit,
                        slot,
                        wait.at,
                        slotDate = wait.slotDate
                    )
                }
                continue
            }
            if (wait.at > now) {
                if (rearmExisting) {
                    AlarmScheduler.scheduleSnoozeAt(
                        this,
                        habit,
                        slot,
                        wait.at,
                        slotDate = todayKey
                    )
                }
                continue
            }
            // 今天的记录已过点却还没响（闹钟被取消/丢掉）：按重复链接上。
            if (canRepeatToday) {
                AlarmScheduler.scheduleSnoozeAt(
                    this,
                    habit,
                    slot,
                    nextAt,
                    slotDate = todayKey
                )
                SnoozeStore.set(this, habit.id, slot.id, nextAt, todayKey)
                bgLog(
                    this,
                    "补排已过点的稍后/重复: ${habit.name} " +
                        HabitStore.formatTime(slot.hour, slot.minute)
                )
            } else {
                AlarmScheduler.cancelSnooze(this, habit.id, slot.id)
                SnoozeStore.removeSlot(this, habit.id, slot.id)
            }
        }

        // 2) 今天的待补还没有重复链：从 30 分钟后接上。
        if (!canRepeatToday) return
        val waits = SnoozeStore.load(this).associateBy { it.habitId + "#" + it.slotId }
        for (pending in ReminderState.load(this)) {
            if (pending.optBoolean("test", false)) continue
            if (pending.optString("date", todayKey) != todayKey) continue
            val habit = habits.firstOrNull { it.id == pending.optString("habitId") }
                ?: continue
            if (!habit.enabled || !HabitStore.isDueOn(habit, today)) continue
            val slot = HabitStore.slotsForDate(habit, today)
                .firstOrNull { it.id == pending.optString("slotId") } ?: continue
            if (HabitStore.isSlotDone(habit, today, slot.id) || HabitStore.isSlotSkipped(habit, today, slot.id)) continue
            if ((waits[habit.id + "#" + slot.id]?.at ?: 0L) > now) continue
            AlarmScheduler.scheduleSnoozeAt(
                this,
                habit,
                slot,
                nextAt,
                slotDate = todayKey
            )
            SnoozeStore.set(this, habit.id, slot.id, nextAt, todayKey)
            bgLog(
                this,
                "补排未完成提醒: ${habit.name} " +
                    HabitStore.formatTime(slot.hour, slot.minute)
            )
        }
    }

    /** 只在内容真的变化时更新通知，避免亮屏/事件频繁刷新。 */
    private fun refreshServiceNotification() {
        if (!running) return
        val status = buildServiceStatus()
        val key = status.summary + "\n" + status.detail.joinToString("\n")
        if (key == lastServiceStatus) return
        lastServiceStatus = key
        try {
            NotificationManagerCompat.from(this).notify(
                Notifications.SERVICE_NOTIFICATION_ID,
                Notifications.serviceNotification(this, status.summary, status.detail)
            )
        } catch (e: SecurityException) {
            // 通知权限被拒时忽略；前台服务本身仍然运行。
        }
    }

    private fun resolveSlot(habit: Habit, rawSlotId: String): ReminderSlot? {
        if (rawSlotId.isNotBlank()) {
            for (slot in HabitStore.slotsForDate(habit, java.util.Date())) {
                if (slot.id == rawSlotId) return slot
            }
            for (day in habit.days) {
                for (slot in HabitStore.slotsForDay(habit, day)) {
                    if (slot.id == rawSlotId) return slot
                }
            }
        }
        return HabitStore.nextIncompleteSlotToday(habit)
            ?: HabitStore.slotsForDay(habit, habit.days.firstOrNull() ?: 0).firstOrNull()
    }

    private data class BuiltConfig(
        val config: JSONObject,
        val tag: String,
        val habitCount: Int,
        val at: Long
    )

    private fun rememberBandState(version: Int, tag: String, at: Long) {
        if (version <= 0 && tag.isEmpty()) return
        SyncStore.saveBand(this, version, tag, at)
    }

    private fun bandStateSuffix(version: Int, tag: String): String {
        if (version <= 0 && tag.isEmpty()) return ""
        val v = if (version > 0) " #${HabitStore.displayVersion(version)}" else ""
        val t = if (tag.isNotEmpty()) " tag=${tag.take(8)}" else ""
        return "（手环已应用$v$t）"
    }

    private fun buildConfig(now: Long = System.currentTimeMillis()): BuiltConfig {
        val habits = HabitStore.load(this)
        // 手环可以同时保留多条未处理的提醒（例如 10:48 的 A 和 10:49 的 B）。
        // 逐条清理已完成/已删除/已停用/超过 2 小时的 pending，再全部下发。
        val pendingAll = ReminderState.load(this@TickoffService)
        val validPending = mutableListOf<JSONObject>()
        var pendingChanged = false
        for (pending in pendingAll) {
            val pendingId = pending.optString("habitId")
            val pendingHabit = habits.firstOrNull { it.id == pendingId }
            val triggerAt = pending.optLong("triggerAt", 0L)
            val isTest = pending.optBoolean("test", false)
            // 测试提醒只验证链路，完成状态不能挡住它，也不能让它留到很久以后
            // 又把提醒弹出来；10 分钟后按过期清理。
            // 0.4.46：非测试 pending 从「固定 2 小时」改成「到当天 24:00
            // 截止」。原来 2 小时太短：稍后到点那一刻链路正好断着，超过
            // 两小时才重连就永远补不回来。用日期而不是时长，是为了绝不
            // 跨天——pending 不记录可信的日期，跨天的旧 pending 会被当成
            // 今天同一时段的提醒重新弹出来。
            val stale = if (isTest) {
                triggerAt > 0L && now - triggerAt > TEST_PENDING_TTL_MS
            } else {
                triggerAt > 0L && !isSameDay(triggerAt, now)
            }
            if (pendingHabit == null || !pendingHabit.enabled || stale ||
                (!isTest && HabitStore.isDoneToday(this@TickoffService, pendingHabit))) {
                pendingChanged = true
                continue
            }
            val rawSlotId = pending.optString("slotId", "")
            val slot = resolveSlot(pendingHabit, rawSlotId)
            if (slot == null) {
                pendingChanged = true
                continue
            }
            if (!isTest && (HabitStore.isSlotDone(pendingHabit, java.util.Date(), slot.id) ||
                    HabitStore.isSlotSkipped(pendingHabit, java.util.Date(), slot.id))) {
                pendingChanged = true
                continue
            }
            if (rawSlotId.isBlank()) pendingChanged = true
            val normalized = JSONObject(pending.toString()).apply {
                put("slotId", slot.id)
                put("slotHour", slot.hour)
                put("slotMinute", slot.minute)
                put("slotTime", HabitStore.formatTime(slot.hour, slot.minute))
                put("hour", slot.hour)
                put("minute", slot.minute)
                put("name", pendingHabit.name)
                if (!has("date")) put("date", HabitStore.dateKey(java.util.Date()))
            }
            validPending.add(normalized)
        }
        if (pendingChanged) {
            ReminderState.save(this@TickoffService, validPending)
            bgLog(this@TickoffService, "后台清理/补全提醒状态")
        }
        validPending.sortBy { it.optLong("triggerAt", 0L) }
        val settings = SettingsStore.load(this@TickoffService)
        val todayKey = HabitStore.dateKey(java.util.Date(now))
        val habitArr = JSONArray()
        for (habit in habits) {
            // 0.4.54：下发给手环的是瘦身版（doneSlots 只带今天、
            // history 截到 60 天、去掉旧 dayTimes）。tag 也从这份数据
            // 算，保证「手环已应用的指纹」和实际下发内容一致。
            val item = HabitStore.toBandJson(habit, todayKey)
            // 手机和手环对“下一次触发”的理解必须一致：今天已过的
            // 时间要排到明天，而不是让手环按时间点立刻提醒。
            if (habit.enabled) {
                AlarmScheduler.nextTrigger(habit, now)?.let { next ->
                    item.put("nextTriggerAt", next.at)
                    item.put("nextSlotId", next.slot.id)
                }
            }
            habitArr.put(item)
        }
        val settingsObj = JSONObject().apply {
            put("vibrateMinutes", settings.vibrateMinutes)
            // 0.4.33：提醒震动模式（手环端 store.VIBRATE_MODES 白名单）。
            put("vibrateMode", settings.vibrateMode)
            // 表盘时间字体：手环按这个 id 切 class，见 band 端 store.WATCH_FONTS。
            put("font", settings.watchFont)
            put("fontSize", settings.watchFontSize)
            put("fontGap", settings.watchFontGap)
            put("dateOffset", settings.watchDateOffset)
            // 0.4.30：上拉/下拉色带颜色，任意 #RRGGBB；手环端会再校验一次。
            put("bandColor", settings.bandColor)
        }
        val pendingArr = JSONArray()
        for (pending in validPending) pendingArr.put(pending)

        // 内容指纹不包含 version / sentAt，只包含会影响手环行为的数据。
        val tagSource = JSONObject().apply {
            put("habits", habitArr)
            put("settings", settingsObj)
            put("pendingReminders", pendingArr)
        }
        val tag = ConfigTag.of(tagSource)

        val config = JSONObject().apply {
            put("type", "config")
            put("tag", tag)
            // 能力位：手环据此启用 ping/pong 应用级在场判定。
            // 不放进 tagSource，避免因为这个常量字段触发一次无意义的全量重发。
            put("appPresence", 1)
            put("habits", habitArr)
            put("settings", settingsObj)
            // 始终下发数组（空数组也发），手环以它为准；
            // 同时保留旧字段 = 最新一条，兼容 0.4.7 手环。
            put("pendingReminders", pendingArr)
            if (validPending.isNotEmpty()) {
                put("pendingReminder", validPending.last())
            }
        }
        return BuiltConfig(config, tag, habits.size, now)
    }

    /** 两个时刻是不是同一个本地自然日（补提醒窗口的边界）。 */
    private fun isSameDay(a: Long, b: Long): Boolean =
        HabitStore.dateKey(java.util.Date(a)) == HabitStore.dateKey(java.util.Date(b))

    /**
     * 0.4.46：到点那一刻链路断着的情况。手机当时已经把 pending 存下来了，
     * 但手环收不到任何推送（interconnect 监听只存在于手环 app 里）。连接
     * 一恢复就主动把 Tickoff 拉到前台，手环打开后会请求配置，把这条迟到
     * 的提醒补上。
     *
     * 只处理非测试、当天、未完成的 pending；每条 pending 只会自动拉起一次
     * （拉起成功时记下 triggerAt，到点那次成功拉起也会记，避免重连时重复
     * 拉起已经送到的手环）。
     */
    private fun maybeLaunchForPending() {
        val target = node ?: return
        val api = nodeApi ?: return
        val now = System.currentTimeMillis()
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val launchedAt = prefs.getLong(KEY_PENDING_LAUNCHED_AT, 0L)
        val habits = HabitStore.load(this)

        var best: JSONObject? = null
        for (pending in ReminderState.load(this)) {
            if (pending.optBoolean("test", false)) continue
            val triggerAt = pending.optLong("triggerAt", 0L)
            // 只补当天的；跨天的旧 pending 已经在 buildConfig 里被清掉。
            if (triggerAt <= launchedAt || !isSameDay(triggerAt, now)) continue
            val habit = habits.firstOrNull { it.id == pending.optString("habitId") }
            if (habit == null || !habit.enabled) continue
            if (HabitStore.isDoneToday(this, habit)) continue
            val slotId = pending.optString("slotId", "")
            if (slotId.isBlank()) continue
            val slot = resolveSlot(habit, slotId) ?: continue
            if (HabitStore.isSlotDone(habit, java.util.Date(), slot.id) ||
                HabitStore.isSlotSkipped(habit, java.util.Date(), slot.id)) continue
            if (best == null || triggerAt > best.optLong("triggerAt", 0L)) best = pending
        }
        val pending = best ?: return
        val triggerAt = pending.optLong("triggerAt", 0L)
        val name = pending.optString("name", "")
        try {
            api.launchWearApp(target.id, "pages/focus")
                .addOnSuccessListener {
                    // 记在拉起成功之后：失败（例如手环刚好又走远了）下次
                    // 重连还会再试。
                    prefs.edit().putLong(KEY_PENDING_LAUNCHED_AT, triggerAt).apply()
                    bgLog(this, "重连补提醒：已拉起手环（$name）")
                    // 手环冷启动时页面还没绑定 onmessage，拉起那一刻的配置
                    // 很可能丢，和到点拉起时同样延迟补推几次。
                    requestSendConfig(this, 1000L)
                    requestSendConfig(this, 3000L)
                }
                .addOnFailureListener { e ->
                    bgLog(this, "重连补提醒拉起失败: ${e.message}")
                }
        } catch (e: Throwable) {
            bgLog(this, "重连补提醒异常: ${e.message}")
        }
    }

    /**
     * 手环请求配置时的对账入口：手环上报的 appliedTag 和手机当前内容
     * 一致时，只发一条轻量 config_current 让手环停止重试，不重复写存储；
     * 不一致（或旧手环没有 tag）才完整下发。
     */
    private fun maybeSendConfig(
        reason: String,
        appliedTag: String,
        appliedVersion: Int,
        now: Long
    ) {
        val built = buildConfig(now)
        if (appliedTag.isNotEmpty() && appliedTag == built.tag) {
            val previous = SyncStore.load(this)
            val ackVersion = maxOf(appliedVersion, previous.lastAckVersion)
            SyncStore.saveAck(this, ackVersion, appliedTag, true, "", now)
            if (ackVersion > 0 && ackVersion >= previous.lastBandVersion) {
                SyncStore.saveBand(this, ackVersion, appliedTag, now)
            }
            bgLog(
                this,
                "手环已应用配置 #${HabitStore.displayVersion(appliedVersion)}（${appliedTag.take(8)}），内容一致，跳过下发"
            )
            sendConfigCurrent(built, reason)
            return
        }
        sendConfig(reason, built)
    }

    private fun sendConfigCurrent(built: BuiltConfig, reason: String) {
        val api = messageApi
        val n = node
        if (api == null || n == null) {
            sendConfig(reason, built)
            return
        }
        val state = SyncStore.load(this)
        val payload = JSONObject().apply {
            put("type", "config_current")
            put("tag", built.tag)
            put("version", state.lastSentVersion)
            put("sentAt", System.currentTimeMillis())
            // 能力位：和完整 config 保持一致。旧手环会忽略这个字段。
            put("appPresence", 1)
        }
        api.sendMessage(n.id, payload.toString().toByteArray(Charsets.UTF_8))
            .addOnSuccessListener {
                val suffix = if (reason.isNotEmpty()) " · $reason" else ""
                bgLog(
                    this,
                    "手环配置已是最新（${built.tag.take(8)}），跳过重复下发$suffix"
                )
            }
            .addOnFailureListener { e ->
                bgLog(this, "通知手环配置已是最新失败: ${e.message}，改为完整下发")
                sendConfig(reason, built)
            }
    }

    /**
     * 0.4.55：完成事件触发的配置下发合并 1.5 秒。连续完成时只发最后一份，
     * 手环不会在滑动习惯库时被多份整配置连续打断。
     */
    private fun scheduleDoneConfigSend() {
        doneConfigPending = true
        handler.removeCallbacks(doneConfigSend)
        handler.postDelayed(doneConfigSend, DONE_CONFIG_COALESCE_MS)
    }

    private fun sendConfig(reason: String = "", prepared: BuiltConfig? = null) {
        // 任何一次完整下发都包含最新习惯状态，顺带取消待触发的习惯变更合并。
        if (habitConfigPending) {
            habitConfigPending = false
            handler.removeCallbacks(habitConfigSend)
        }
        val api = messageApi
        val n = node
        if (api == null) {
            bgLog(this, "后台消息 API 未就绪，配置未发送")
            SyncStore.saveSendError(this, "消息 API 未就绪", System.currentTimeMillis())
            SyncStore.finishManualSyncFail(this, "同步失败，请稍后重试")
            return
        }
        if (n == null) {
            bgLog(this, "后台未连接手环，配置排队等待重连")
            SyncStore.saveSendError(this, "未连接手环", System.currentTimeMillis())
            if (reason.isNotEmpty()) connect(reason) else connect()
            return
        }
        val built = prepared ?: buildConfig()
        // 0.4.32：手环已确认过同一份内容（内容 tag 相同）时，重复补发直接跳过。
        // 到点后手机会按计划延迟补推几次；手环 0.4.253 起对同 tag 只回确认，
        // 这里再省掉整轮 连接 → 重注册监听 → 下发，减少拖动中的中断。
        // 只对“补发”类原因生效：手环重装后 appliedTag 为空时会走
        // maybeSendConfig → “手环请求”，那条路必须照常完整下发。
        // 这些原因都是“把同一份内容再送一遍”或连接流程自动触发的重发；
        // 手环已确认过同样内容时没有下发必要。内容真变了（完成/稍后事件）
        // 或手环主动请求（手环请求/手环上线，已按它上报的 appliedTag 对过账）
        // 都不在这张表里，照常完整下发。
        if (RESEND_REASONS.contains(reason)) {
            val state = SyncStore.load(this)
            if (state.lastAckOk && state.lastAckTag.isNotEmpty() &&
                state.lastAckTag == built.tag
            ) {
                pendingAckVersion = 0
                pendingAckTag = ""
                if (state.lastAckVersion > 0 && state.lastAckVersion >= state.lastBandVersion) {
                    SyncStore.saveBand(this, state.lastAckVersion, state.lastAckTag, System.currentTimeMillis())
                }
                bgLog(
                    this,
                    "配置内容已被手环确认（${built.tag.take(8)}），跳过$reason"
                )
                handler.removeCallbacks(manualSyncTimeout)
                SyncStore.finishManualSyncOk(this)
                return
            }
        }
        // 内容变了（tag 变了）就重新给一轮重试预算；内容没变、只是重复
        // 失败时不重置，避免手环每 2 秒一次的 request_config 把退避刷掉。
        if (built.tag != lastSendFailureTag) sendFailureCount = 0
        val version = HabitStore.nextConfigVersion(this)
        built.config.put("version", version)
        built.config.put("sentAt", built.at)
        val payload = built.config.toString().toByteArray(Charsets.UTF_8)
        val sizeText = formatConfigSize(payload.size)
        api.sendMessage(n.id, payload)
            .addOnSuccessListener {
                connectAttempts = 0
                sendFailureCount = 0
                lastSendFailureTag = ""
                handler.removeCallbacks(connectRetry)
                handler.removeCallbacks(sendRetry)
                SyncStore.saveSent(this, version, built.tag, built.at)
                scheduleAckCheck(version, built.tag)
                val suffix = if (reason.isNotEmpty()) " · $reason" else ""
                bgLog(
                    this,
                    "后台已发送配置 #${HabitStore.displayVersion(version)}（${built.habitCount} 个习惯，" +
                        "$sizeText，${built.tag.take(8)}）$suffix（等待手环确认）"
                )
            }
            .addOnFailureListener { e ->
                val message = e.message ?: "未知错误"
                SyncStore.saveSendError(
                    this,
                    "$message（配置 $sizeText）",
                    System.currentTimeMillis()
                )
                sendFailureCount += 1
                lastSendFailureTag = built.tag
                bgLog(this, "后台发送配置失败（$sizeText）: $message")
                SyncStore.finishManualSyncFail(this, "发送失败，请检查手环连接后重试")
                scheduleSendRetry()
            }
    }

    private fun formatConfigSize(bytes: Int): String =
        if (bytes >= 1024) {
            String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0)
        } else {
            "$bytes B"
        }

    private fun scheduleAckCheck(version: Int, tag: String) {
        pendingAckVersion = version
        pendingAckTag = tag
        if (tag != ackRetryTag) {
            ackRetryTag = tag
            ackRetryCount = 0
        }
        handler.removeCallbacks(ackCheck)
        handler.postDelayed(ackCheck, ACK_TIMEOUT_MS)
    }

    companion object {
        const val ACTION_SEND_CONFIG = "com.tickoff.app.action.SEND_CONFIG"
        const val ACTION_SEND_CONFIG_COALESCED = "com.tickoff.app.action.SEND_CONFIG_COALESCED"
        const val ACTION_CONNECT = "com.tickoff.app.action.CONNECT"

        private const val EXTRA_DELAY_MS = "delayMs"
        private const val EXTRA_MANUAL_SYNC = "manualSync"
        private const val MANUAL_SYNC_TIMEOUT_MS = 15_000L
        private const val TEST_PENDING_TTL_MS = 10 * 60 * 1000L
        // 稍后事件到达时距它自己的 until 不足这个余量，就认为手环本地已经
        // 自己弹出（或马上弹出）这条提醒，手机不再排新的闹钟。只留 2 秒是
        // 给两端时钟偏差兜底：原来定 30 秒，会把「还剩 10 秒才连上」这种
        // 正常可救的情况误判成迟到——用户若在这几秒里退出 app，到点就没人
        // 拉起。到点重复触发本来在正常稍后里就存在（手环本地弹 + 手机闹钟
        // 同一刻拉起，手环停震再起震一次），不需要靠这个阈值去防。
        private const val SNOOZE_MIN_LEAD_MS = 2_000L
        // 0.4.55：连续完成事件的配置下发合并窗口。
        private const val DONE_CONFIG_COALESCE_MS = 1_500L
        // 0.5.10：习惯变更（增删改 + 启用开关）配置下发合并窗口。
        private const val HABIT_CONFIG_COALESCE_MS = 1_500L
        private const val ACK_TIMEOUT_MS = 10_000L
        private const val LISTENER_HEALTH_MS = 10 * 60 * 1000L
        // 0.4.70：从最近任务被移除后，隔多久自动把后台守护拉回来。
        private const val TASK_REMOVED_RESTART_DELAY_MS = 2_000L
        private const val RESTART_REQUEST_CODE = 7100
        // 0.4.54：同一份配置连续发送失败到这个次数就停止自动重试。
        // 主要是防止「连接正常、但这一包发不出去」时退化成无限重连。
        private const val MAX_SEND_FAILURES = 6
        // 最近一次成功拉起手环时对应的 pending.triggerAt。重连补提醒用它
        // 保证同一条 pending 只拉起一次。
        private const val PREFS = "tickoff"
        private const val KEY_PENDING_LAUNCHED_AT = "pending_launched_at"
        // 常驻通知内容依赖的 prefs key：习惯列表、今天响过的 pending、
        // 稍后/自动重复的下次时刻。任何写入都重算一次通知。
        private val NOTIFY_PREFS_KEYS = setOf(
            "habits",
            "pending_reminders",
            "snooze_until"
        )

        /** 到点拉起成功时也记一笔，避免重连时重复拉起已经送到的手环。 */
        fun markPendingLaunched(context: Context) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putLong(KEY_PENDING_LAUNCHED_AT, System.currentTimeMillis())
                .apply()
        }
        // 连接/重连流程自动触发的重发原因：内容已被确认时跳过。
        private val RESEND_REASONS = setOf(
            "延迟补发", "确认超时重发", "重连补发", "穿戴服务重连",
            "连接成功", "连接", "请求下发", "监听注册"
        )

        @Volatile
        var running = false
            private set

        @Volatile
        var connected = false
            private set

        @Volatile
        var nodeName = ""
            private set

        @Volatile
        var lastMessage = ""

        fun start(context: Context) {
            val intent = Intent(context, TickoffService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, TickoffService::class.java))
        }

        /** 0.5.10：习惯变更后的配置下发，连续操作会合并成停手 1.5 秒后的最后一次。 */
        fun requestSendConfigCoalesced(context: Context) {
            val intent = Intent(context, TickoffService::class.java)
                .setAction(ACTION_SEND_CONFIG_COALESCED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun requestSendConfig(context: Context, delayMs: Long = 0L, manual: Boolean = false) {
            val intent = Intent(context, TickoffService::class.java).setAction(ACTION_SEND_CONFIG)
            if (delayMs > 0L) intent.putExtra(EXTRA_DELAY_MS, delayMs)
            if (manual) intent.putExtra(EXTRA_MANUAL_SYNC, true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun requestConnect(context: Context) {
            val intent = Intent(context, TickoffService::class.java).setAction(ACTION_CONNECT)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
