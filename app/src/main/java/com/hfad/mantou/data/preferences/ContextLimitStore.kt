package com.hfad.mantou.data.preferences

import android.content.Context
import com.hfad.mantou.utils.AppGenerator

/**
 * 聊天上下文阈值和单次回复额度。
 */
object ContextLimitStore {
    const val MIN_TOKEN_LIMIT = 10_000
    const val MAX_TOKEN_LIMIT = 1_000_000
    const val DEFAULT_TOKEN_LIMIT = AppGenerator.APP_GEN_MAX_TOKENS
    val TOKEN_OPTIONS = intArrayOf(32_000, 64_000, 128_000, 256_000, 512_000, 1_000_000)
    const val DEFAULT_CHAT_OUTPUT_LIMIT = 16_384
    val CHAT_OUTPUT_OPTIONS = listOf(4_096, 8_192, DEFAULT_CHAT_OUTPUT_LIMIT, 32_768)

    private const val PREF_NAME = "context_limit_pref"
    private const val KEY_TOKEN_LIMIT = "token_limit"
    private const val KEY_CHAT_OUTPUT_LIMIT = "chat_output_limit"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun getTokenLimit(context: Context): Int {
        val saved = prefs(context).getInt(KEY_TOKEN_LIMIT, DEFAULT_TOKEN_LIMIT)
        return saved.coerceIn(MIN_TOKEN_LIMIT, MAX_TOKEN_LIMIT)
    }

    fun setTokenLimit(context: Context, limit: Int) {
        prefs(context).edit()
            .putInt(KEY_TOKEN_LIMIT, limit.coerceIn(MIN_TOKEN_LIMIT, MAX_TOKEN_LIMIT))
            .apply()
    }

    fun getChatOutputLimit(context: Context): Int =
        prefs(context).getInt(KEY_CHAT_OUTPUT_LIMIT, DEFAULT_CHAT_OUTPUT_LIMIT)
            .takeIf { it in CHAT_OUTPUT_OPTIONS } ?: DEFAULT_CHAT_OUTPUT_LIMIT

    fun setChatOutputLimit(context: Context, limit: Int) {
        require(limit in CHAT_OUTPUT_OPTIONS)
        prefs(context).edit().putInt(KEY_CHAT_OUTPUT_LIMIT, limit).apply()
    }
}
