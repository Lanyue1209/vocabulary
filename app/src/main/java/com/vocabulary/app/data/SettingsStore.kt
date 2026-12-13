package com.vocabulary.app.data

import android.content.Context
import java.security.SecureRandom

/** 应用设置：Agent 接入相关的端口、token、自动关闭时长*/
class SettingsStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var apiPort: Int
        get() = prefs.getInt(KEY_PORT, DEFAULT_PORT)
        set(value) = prefs.edit().putInt(KEY_PORT, value).apply()

    /** 无请求多久后自动关闭接入，0 表示不自动关闭 */
    var autoStopMinutes: Int
        get() = prefs.getInt(KEY_AUTO_STOP, DEFAULT_AUTO_STOP_MINUTES)
        set(value) = prefs.edit().putInt(KEY_AUTO_STOP, value).apply()

    var apiToken: String
        get() {
            prefs.getString(KEY_TOKEN, null)?.takeIf { it.isNotBlank() }?.let { return it }
            return generateToken().also { prefs.edit().putString(KEY_TOKEN, it).apply() }
        }
        set(value) = prefs.edit().putString(KEY_TOKEN, value).apply()

    fun resetToken(): String = generateToken().also { apiToken = it }

    private fun generateToken(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString(separator = "") { "%02x".format(it) }
    }

    companion object {
        private const val PREFS_NAME = "vocab_settings"
        private const val KEY_PORT = "api_port"
        private const val KEY_TOKEN = "api_token"
        private const val KEY_AUTO_STOP = "auto_stop_minutes"

        const val DEFAULT_PORT = 8721
        const val DEFAULT_AUTO_STOP_MINUTES = 30
    }
}
