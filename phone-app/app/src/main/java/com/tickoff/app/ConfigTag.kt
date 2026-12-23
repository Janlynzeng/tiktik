package com.tickoff.app

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/**
 * 配置内容指纹。只对真正影响手环行为的内容做哈希，排除 version / sentAt
 * 这类每次发送都会变的字段。手环保存这个指纹并在 request_config / hello /
 * ack 里带回，手机就能判断「手环现在的内容是不是已经和手机一致」。
 */
object ConfigTag {

    fun of(value: Any?): String {
        val canonical = canonical(value)
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(Charsets.UTF_8))
        val hex = StringBuilder()
        for (i in 0 until 8) {
            val b = digest[i].toInt() and 0xFF
            hex.append(HEX[b ushr 4])
            hex.append(HEX[b and 0x0F])
        }
        return hex.toString()
    }

    private val HEX = "0123456789abcdef".toCharArray()

    /**
     * JSONObject 的 key 顺序在不同实现里不保证一致，先按键名排序再拼字符串。
     * 数组保持原顺序（habits 是用户顺序，pending 已按触发时间排序）。
     */
    private fun canonical(value: Any?): String = when (value) {
        null, JSONObject.NULL -> "null"
        is JSONObject -> {
            val keys = value.keys().asSequence().sorted().toList()
            val sb = StringBuilder("{")
            for ((index, key) in keys.withIndex()) {
                if (index > 0) sb.append(',')
                sb.append(JSONObject.quote(key))
                sb.append(':')
                sb.append(canonical(value.opt(key)))
            }
            sb.append('}')
            sb.toString()
        }
        is JSONArray -> {
            val sb = StringBuilder("[")
            for (i in 0 until value.length()) {
                if (i > 0) sb.append(',')
                sb.append(canonical(value.opt(i)))
            }
            sb.append(']')
            sb.toString()
        }
        is String -> JSONObject.quote(value)
        is Boolean -> value.toString()
        is Number -> value.toString()
        else -> JSONObject.quote(value.toString())
    }
}
