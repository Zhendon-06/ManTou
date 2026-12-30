package com.hfad.mantou.data

import com.google.gson.Gson

data class ChatExecutionDetails(
    val turnId: Long,
    val steps: List<ExecutionStep>,
    val modelText: String,
    val chatOnly: Boolean = false
) {
    companion object {
        private val gson = Gson()

        internal fun encode(details: ChatExecutionDetails?): String? = details?.let(gson::toJson)

        internal fun decode(value: String?): ChatExecutionDetails? =
            value?.let { runCatching { gson.fromJson(it, ChatExecutionDetails::class.java) }.getOrNull() }
    }
}

data class ExecutionStep(
    val id: Long,
    val kind: Kind,
    val title: String,
    val status: Status,
    val detail: String = "",
    val durationMs: Long? = null
) {
    enum class Kind { TASK, TOOL, MODEL_REQUEST, NARRATION }

    enum class Status { RUNNING, COMPLETED, FAILED, RETRYING, STOPPED }
}
