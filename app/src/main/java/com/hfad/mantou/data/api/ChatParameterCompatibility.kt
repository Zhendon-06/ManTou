package com.hfad.mantou.data.api

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.hfad.mantou.data.api.ChatHttpRequest.ChatBody
import com.hfad.mantou.data.api.ChatHttpRequest.postChatBody
import okhttp3.Interceptor
import okhttp3.Response

internal class ChatParameterCompatibility : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val original = request.tag(ChatBody::class.java)
        var response = chain.proceed(request)
        if (original == null || !response.isValidationRejection) return response

        val payload = original.json.deepCopy()
        var tokenFieldSwitched = false
        var outputLimitReduced = false
        // A retry is only possible after an HTTP validation rejection, before any stream was accepted.
        repeat(3) {
            if (!response.isValidationRejection || chain.call().isCanceled()) return response
            val errorBody = runCatching { response.peekBody(4096).string() }.getOrDefault("")
            val rejection = ParameterRejection(errorBody)
            val tokenField = if (payload.has("max_completion_tokens")) "max_completion_tokens" else "max_tokens"
            val lowerLimit = if (original.allowLowerOutputLimit && !outputLimitReduced) {
                rejection.lowerOutputLimit(tokenField, payload[tokenField].asInt)
            } else null
            when {
                lowerLimit != null -> {
                    payload.addProperty(tokenField, lowerLimit)
                    outputLimitReduced = true
                }

                original.isOpenAi && payload.has("stream_options") &&
                    rejection.rejects("stream_options", allowValueError = true) ->
                    payload.remove("stream_options")

                original.isOpenAi && !tokenFieldSwitched && rejection.rejects(tokenField) -> {
                    val alternate = if (tokenField == "max_tokens") "max_completion_tokens" else "max_tokens"
                    payload.add(alternate, payload.remove(tokenField))
                    tokenFieldSwitched = true
                }

                else -> return response
            }
            response.close()
            // Keep the diagnostic ID for the logical call. The logging interceptor records each attempt.
            response = chain.proceed(request.newBuilder().postChatBody(original.copy(json = payload)).build())
        }
        return response
    }

    private class ParameterRejection(body: String) {
        private val root = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull()
        private val error = root?.get("error")?.takeIf { it.isJsonObject }?.asJsonObject ?: root
        private val parameter = error?.string("param")?.substringBefore('.')?.substringBefore('[')
        private val code = error?.string("code") ?: error?.string("type")
        private val message = error?.string("message") ?: root?.string("detail") ?: body

        fun lowerOutputLimit(field: String, requested: Int): Int? {
            if (parameter != null && parameter != field) return null
            val details = root?.get("detail")?.takeIf { it.isJsonArray }?.asJsonArray
            details?.forEach { item ->
                if (!item.isJsonObject) return@forEach
                val detail = item.asJsonObject
                val location = detail.get("loc")?.takeIf { it.isJsonArray }?.asJsonArray
                if (detail.string("type") == "less_than_equal" &&
                    location?.size() == 2 && location[0].toString() == "\"body\"" &&
                    location[1].toString() == "\"$field\""
                ) {
                    val limit = detail.get("ctx")?.takeIf { it.isJsonObject }?.asJsonObject
                        ?.get("le")?.toString()?.toIntOrNull()
                    if (limit != null && limit in 1 until requested) return limit
                }
            }
            if (!namesField(field) || contextLengthError.containsMatchIn(message)) return null
            val advertisedLimit = upperBound.find(message)?.groupValues?.get(1)
                ?: allowedRange.find(message)?.groupValues?.get(1)
                ?: capComparison.find(message)?.groupValues?.get(1)
            if (advertisedLimit != null) {
                return advertisedLimit.replace(",", "").toIntOrNull()?.takeIf { it in 1 until requested }
            }
            return ApiConfig.MAX_TOKENS.takeIf {
                it < requested && explicitOutputLimitError.containsMatchIn(message)
            }
        }

        private fun namesField(field: String): Boolean = parameter == field ||
            Regex("(?<![\\w.])${Regex.escape(field)}(?!\\w)", RegexOption.IGNORE_CASE).containsMatchIn(message)

        fun rejects(field: String, allowValueError: Boolean = false): Boolean {
            if (parameter != null && parameter != field) return false
            val rejectsValue = code in invalidValueCodes || valueError.containsMatchIn(message)
            val rejectsParameter = code in unsupportedCodes || unsupported.containsMatchIn(message)
            if (namesField(field) && (allowValueError || !rejectsValue) &&
                (rejectsParameter || (allowValueError && code == "unsupported_value"))
            ) return true

            // Some OpenAI-compatible gateways return FastAPI's structured 422 error.
            val errors = root?.get("detail")?.takeIf { it.isJsonArray }?.asJsonArray ?: return false
            return errors.any { detail ->
                val item = detail.takeIf { it.isJsonObject }?.asJsonObject
                val location = item?.get("loc")?.takeIf { it.isJsonArray }?.asJsonArray
                item?.string("type") in extraFieldTypes && location != null &&
                    location.size() >= 2 && location[0].toString() == "\"body\"" &&
                    location[1].toString() == "\"$field\""
            }
        }

        private fun JsonObject.string(field: String): String? =
            get(field)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString

        private companion object {
            val unsupportedCodes = setOf("unsupported_parameter", "unknown_parameter", "unrecognized_parameter")
            val invalidValueCodes = setOf("unsupported_value", "invalid_value", "invalid_parameter_value")
            val extraFieldTypes = setOf("extra_forbidden", "value_error.extra")
            val contextLengthError = Regex("""context[_ ]length|context window|上下文""", RegexOption.IGNORE_CASE)
            val upperBound = Regex(
                """(?:at most|less than or equal to|cannot exceed|must not exceed|between\s+\d+\s+and|最大(?:值|为)?|不[能得]超过)\s*[:=]?\s*([0-9,]+)\b""",
                RegexOption.IGNORE_CASE
            )
            val allowedRange = Regex(
                """(?:range|范围)[^\[\r\n]*\[\s*\d+\s*,\s*(\d+)\s*]""",
                RegexOption.IGNORE_CASE
            )
            val capComparison = Regex(
                """\d+\s*>\s*([0-9,]+)\s*[,，]?\s*(?:which is (?:the )?)?max(?:imum)?\b""",
                RegexOption.IGNORE_CASE
            )
            val explicitOutputLimitError = Regex(
                """too (?:large|high)|exceeds? (?:the )?(?:allowed |model(?:'s)? )?max(?:imum)?|超过上限""",
                RegexOption.IGNORE_CASE
            )
            val unsupported = Regex(
                """\b(unsupported|unknown|unrecognized|unexpected|not supported|does not support|not allowed|not permitted)\b|不支持|未知参数""",
                RegexOption.IGNORE_CASE
            )
            val valueError = Regex(
                """\b(unsupported|invalid) value\b|\bnot allowed to (be|exceed)\b""",
                RegexOption.IGNORE_CASE
            )
        }
    }

    private val Response.isValidationRejection: Boolean get() = code == 400 || code == 422
}
