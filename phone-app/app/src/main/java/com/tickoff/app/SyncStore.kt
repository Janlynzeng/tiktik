package com.tickoff.app

import android.content.Context

/**
 * 配置下发/确认状态。0.4.15 起手机不再把「sendMessage 成功」当成送达：
 * 真正表示手环应用成功的是带内容 tag 的 ack。
 *
 * lastSentTag 是最近一次完整下发的配置内容指纹；
 * lastAckTag 是手环确认应用成功的内容指纹；
 * lastBandTag 是手环自己上报的「已应用内容指纹」，用来在打开手环时对账。
 */
data class SyncState(
    val lastSentVersion: Int = 0,
    val lastSentTag: String = "",
    val lastSentAt: Long = 0L,
    val lastAckVersion: Int = 0,
    val lastAckTag: String = "",
    val lastAckOk: Boolean = false,
    val lastAckError: String = "",
    val lastAckAt: Long = 0L,
    val lastBandVersion: Int = 0,
    val lastBandTag: String = "",
    val lastBandAt: Long = 0L,
    val lastSendError: String = "",
    val lastSendErrorAt: Long = 0L
)

data class ManualSyncState(
    val state: String = "",
    val startedAt: Long = 0L,
    val finishedAt: Long = 0L,
    val message: String = ""
)

object SyncStore {

    private const val PREFS = "tickoff"

    const val MANUAL_NONE = ""
    const val MANUAL_WAITING = "waiting"
    const val MANUAL_OK = "ok"
    const val MANUAL_FAILED = "failed"

    private const val KEY_SENT_VERSION = "sync_sent_version"
    private const val KEY_SENT_TAG = "sync_sent_tag"
    private const val KEY_SENT_AT = "sync_sent_at"
    private const val KEY_ACK_VERSION = "sync_ack_version"
    private const val KEY_ACK_TAG = "sync_ack_tag"
    private const val KEY_ACK_OK = "sync_ack_ok"
    private const val KEY_ACK_ERROR = "sync_ack_error"
    private const val KEY_ACK_AT = "sync_ack_at"
    private const val KEY_BAND_VERSION = "sync_band_version"
    private const val KEY_BAND_TAG = "sync_band_tag"
    private const val KEY_BAND_AT = "sync_band_at"
    private const val KEY_SEND_ERROR = "sync_send_error"
    private const val KEY_SEND_ERROR_AT = "sync_send_error_at"
    private const val KEY_MANUAL_STATE = "sync_manual_state"
    private const val KEY_MANUAL_STARTED_AT = "sync_manual_started_at"
    private const val KEY_MANUAL_FINISHED_AT = "sync_manual_finished_at"
    private const val KEY_MANUAL_MESSAGE = "sync_manual_message"

    fun load(context: Context): SyncState {
        val p = prefs(context)
        return SyncState(
            lastSentVersion = p.getInt(KEY_SENT_VERSION, 0),
            lastSentTag = p.getString(KEY_SENT_TAG, "") ?: "",
            lastSentAt = p.getLong(KEY_SENT_AT, 0L),
            lastAckVersion = p.getInt(KEY_ACK_VERSION, 0),
            lastAckTag = p.getString(KEY_ACK_TAG, "") ?: "",
            lastAckOk = p.getBoolean(KEY_ACK_OK, false),
            lastAckError = p.getString(KEY_ACK_ERROR, "") ?: "",
            lastAckAt = p.getLong(KEY_ACK_AT, 0L),
            lastBandVersion = p.getInt(KEY_BAND_VERSION, 0),
            lastBandTag = p.getString(KEY_BAND_TAG, "") ?: "",
            lastBandAt = p.getLong(KEY_BAND_AT, 0L),
            lastSendError = p.getString(KEY_SEND_ERROR, "") ?: "",
            lastSendErrorAt = p.getLong(KEY_SEND_ERROR_AT, 0L)
        )
    }

    /** 完整配置已经从手机发出。这不代表手环收到。 */
    fun saveSent(context: Context, version: Int, tag: String, at: Long) {
        prefs(context).edit()
            .putInt(KEY_SENT_VERSION, version)
            .putString(KEY_SENT_TAG, tag)
            .putLong(KEY_SENT_AT, at)
            .remove(KEY_SEND_ERROR)
            .remove(KEY_SEND_ERROR_AT)
            .apply()
    }

    /** 手环确认应用成功/失败。tag 为空表示旧版手环或设置页回包。 */
    fun saveAck(
        context: Context,
        version: Int,
        tag: String,
        ok: Boolean,
        error: String,
        at: Long
    ) {
        prefs(context).edit()
            .putInt(KEY_ACK_VERSION, version)
            .putString(KEY_ACK_TAG, tag)
            .putBoolean(KEY_ACK_OK, ok)
            .putString(KEY_ACK_ERROR, error)
            .putLong(KEY_ACK_AT, at)
            .apply()
    }

    /** 手环在 hello / request_config 里上报的已应用内容。 */
    fun saveBand(context: Context, version: Int, tag: String, at: Long) {
        prefs(context).edit()
            .putInt(KEY_BAND_VERSION, version)
            .putString(KEY_BAND_TAG, tag)
            .putLong(KEY_BAND_AT, at)
            .apply()
    }

    fun saveSendError(context: Context, error: String, at: Long) {
        prefs(context).edit()
            .putString(KEY_SEND_ERROR, error)
            .putLong(KEY_SEND_ERROR_AT, at)
            .apply()
    }

    /** 手动同步会话状态：进行中 / 已确认 / 未确认或失败。 */
    fun loadManualSync(context: Context): ManualSyncState {
        val p = prefs(context)
        return ManualSyncState(
            state = p.getString(KEY_MANUAL_STATE, MANUAL_NONE) ?: MANUAL_NONE,
            startedAt = p.getLong(KEY_MANUAL_STARTED_AT, 0L),
            finishedAt = p.getLong(KEY_MANUAL_FINISHED_AT, 0L),
            message = p.getString(KEY_MANUAL_MESSAGE, "") ?: ""
        )
    }

    fun manualSyncWaiting(context: Context): Boolean =
        loadManualSync(context).state == MANUAL_WAITING

    fun startManualSync(context: Context, at: Long = System.currentTimeMillis()) {
        prefs(context).edit()
            .putString(KEY_MANUAL_STATE, MANUAL_WAITING)
            .putLong(KEY_MANUAL_STARTED_AT, at)
            .putLong(KEY_MANUAL_FINISHED_AT, 0L)
            .remove(KEY_MANUAL_MESSAGE)
            .apply()
    }

    fun finishManualSyncOk(context: Context, at: Long = System.currentTimeMillis()) {
        if (!manualSyncWaiting(context)) return
        prefs(context).edit()
            .putString(KEY_MANUAL_STATE, MANUAL_OK)
            .putLong(KEY_MANUAL_FINISHED_AT, at)
            .remove(KEY_MANUAL_MESSAGE)
            .apply()
    }

    fun finishManualSyncFail(
        context: Context,
        message: String,
        at: Long = System.currentTimeMillis()
    ) {
        if (!manualSyncWaiting(context)) return
        prefs(context).edit()
            .putString(KEY_MANUAL_STATE, MANUAL_FAILED)
            .putLong(KEY_MANUAL_FINISHED_AT, at)
            .putString(KEY_MANUAL_MESSAGE, message)
            .apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
