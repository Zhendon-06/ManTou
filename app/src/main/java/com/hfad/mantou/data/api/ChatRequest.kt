package com.hfad.mantou.data.api

import com.google.gson.annotations.SerializedName
import com.hfad.mantou.data.logging.ApiDiagnosticContext

/**
 * Chat API 请求
 *
 * model 必须由调用方显式提供（来源：用户在 ModelSettingActivity 选中的 Provider + 模型）。
 * 项目不再内置任何默认模型 —— 未配置时上层会直接拦截并提示用户去配置。
 */
data class ChatRequest(
    @SerializedName("model")
    val model: String,

    @SerializedName("messages")
    val messages: List<ApiMessage>,
    
    @SerializedName("stream")
    val stream: Boolean = false,  // 是否流式返回
    
    @SerializedName("max_tokens")
    val maxTokens: Int = ApiConfig.MAX_TOKENS,
    
    @SerializedName("stream_options")
    val streamOptions: StreamOptions? = if (stream) StreamOptions() else null,

    @SerializedName("response_format")
    val responseFormat: Map<String, String>? = null,

    @SerializedName("reasoning_effort")
    val reasoningEffort: String? = null,

    @Transient
    val diagnosticContext: ApiDiagnosticContext? = null,

    @Transient
    val allowLowerOutputLimit: Boolean = false,

    @Transient
    val tokenUsageListener: ((ModelTokenUsage) -> Unit)? = null,

    @Transient
    val streamMetricsListener: ((StreamRequestMetrics) -> Unit)? = null,

    @Transient
    val cacheSystemPrompt: Boolean = false,

    // Original message index. Only the text before any image blocks in this message is reusable.
    @Transient
    val cacheThroughMessageIndex: Int? = null,

    @Transient
    val disableDeepSeekThinking: Boolean = false
)

data class StreamRequestMetrics(
    val outputLimit: Int,
    val finishReason: String?,
    val inputTokens: Long?,
    val outputTokens: Long?,
    val totalTokens: Long?,
    val reasoningTokens: Long?,
    val cachedInputTokens: Long? = null,
    val cacheWriteInputTokens: Long? = null
)

data class StreamOptions(
    @SerializedName("include_usage")
    val includeUsage: Boolean = true
)
