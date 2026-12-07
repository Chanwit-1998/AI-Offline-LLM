package com.druk.ai_offline_llm.termux

import android.content.Context
import androidx.core.content.edit

class TermuxPreferences(context: Context) {

    private val prefs = context.getSharedPreferences("termux_ssh_prefs", Context.MODE_PRIVATE)

    var host: String
        get() = prefs.getString(KEY_HOST, DEFAULT_HOST) ?: DEFAULT_HOST
        set(value) = prefs.edit { putString(KEY_HOST, value.trim().ifEmpty { DEFAULT_HOST }) }

    var port: Int
        get() = prefs.getInt(KEY_PORT, DEFAULT_PORT)
        set(value) = prefs.edit { putInt(KEY_PORT, value.coerceIn(1, 65535)) }

    var username: String
        get() = prefs.getString(KEY_USERNAME, "") ?: ""
        set(value) = prefs.edit { putString(KEY_USERNAME, value.trim()) }

    var password: String
        get() = prefs.getString(KEY_PASSWORD, "") ?: ""
        set(value) = prefs.edit { putString(KEY_PASSWORD, value) }

    var autoConnect: Boolean
        get() = prefs.getBoolean(KEY_AUTO_CONNECT, true)
        set(value) = prefs.edit { putBoolean(KEY_AUTO_CONNECT, value) }

    fun isConfigured(): Boolean = host.isNotBlank() && username.isNotBlank()

    companion object {
        const val DEFAULT_HOST = "127.0.0.1"
        const val DEFAULT_PORT = 8022
        private const val KEY_HOST = "ssh_host"
        private const val KEY_PORT = "ssh_port"
        private const val KEY_USERNAME = "ssh_username"
        private const val KEY_PASSWORD = "ssh_password"
        private const val KEY_AUTO_CONNECT = "ssh_auto_connect"
    }
}
