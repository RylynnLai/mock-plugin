package com.debugtools.mocktraffic.helper

import com.debugtools.mocktraffic.model.AttachRequest
import com.debugtools.mocktraffic.model.AttachState
import com.debugtools.mocktraffic.model.MockRule
import com.debugtools.mocktraffic.model.TrafficItem

object JsonCodec {
    fun traffic(items: List<TrafficItem>): String = items.joinToJson { item ->
        """
        {
          "id":"${escape(item.id)}",
          "timestampMs":${item.timestampMs},
          "method":"${escape(item.method)}",
          "host":"${escape(item.host)}",
          "path":"${escape(item.path)}",
          "query":${nullable(item.query)},
          "statusCode":${item.statusCode ?: "null"},
          "requestBodyPreview":${nullable(item.requestBodyPreview)},
          "responseBodyPreview":${nullable(item.responseBodyPreview)},
          "mocked":${item.mocked},
          "scheme":"${escape(item.scheme)}"
        }
        """.trimIndent()
    }

    fun mocks(items: List<MockRule>): String = items.joinToJson { rule ->
        """
        {
          "method":"${escape(rule.method)}",
          "hostPattern":${nullable(rule.hostPattern)},
          "path":"${escape(rule.path)}",
          "statusCode":${rule.statusCode},
          "body":${nullable(rule.body)},
          "enabled":${rule.enabled}
        }
        """.trimIndent()
    }

    fun attachState(state: AttachState): String = """
        {
          "emulatorId":${nullable(state.emulatorId)},
          "appPackage":${nullable(state.appPackage)},
          "attachedAtMs":${state.attachedAtMs ?: "null"}
        }
    """.trimIndent()

    fun parseMockRule(json: String): MockRule {
        val map = parseFlatObject(json)
        return MockRule(
            method = map["method"] ?: "GET",
            hostPattern = map["hostPattern"],
            path = map["path"] ?: "/",
            statusCode = map["statusCode"]?.toIntOrNull() ?: 200,
            body = map["body"] ?: "",
            enabled = map["enabled"]?.toBooleanStrictOrNull() ?: true,
        )
    }

    fun parseAttachRequest(json: String): AttachRequest {
        val map = parseFlatObject(json)
        return AttachRequest(
            emulatorId = map["emulatorId"] ?: "unknown-emulator",
            appPackage = map["appPackage"] ?: "unknown.package",
        )
    }

    private fun parseFlatObject(json: String): Map<String, String?> {
        val body = json.trim().removePrefix("{").removeSuffix("}")
        if (body.isBlank()) {
            return emptyMap()
        }
        return splitTopLevel(body).mapNotNull { entry ->
            val pair = entry.split(':', limit = 2)
            if (pair.size != 2) {
                null
            } else {
                val key = pair[0].trim().removeSurrounding("\"")
                val rawValue = pair[1].trim()
                val value = when (rawValue) {
                    "null" -> null
                    "true", "false" -> rawValue
                    else -> unescape(rawValue.removeSurrounding("\""))
                }
                key to value
            }
        }.toMap()
    }

    private fun nullable(value: String?): String = if (value == null) "null" else "\"${escape(value)}\""

    private fun escape(value: String): String = buildString {
        value.forEach { ch ->
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }

    private fun unescape(value: String): String =
        value
            .replace("\\n", "\n")
            .replace("\\r", "\r")
            .replace("\\t", "\t")
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")

    private fun splitTopLevel(input: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var quoted = false
        var escaped = false
        var depth = 0
        input.forEach { ch ->
            when {
                escaped -> {
                    current.append(ch)
                    escaped = false
                }
                ch == '\\' -> {
                    current.append(ch)
                    escaped = true
                }
                ch == '"' -> {
                    quoted = !quoted
                    current.append(ch)
                }
                !quoted && (ch == '{' || ch == '[') -> {
                    depth++
                    current.append(ch)
                }
                !quoted && (ch == '}' || ch == ']') -> {
                    depth--
                    current.append(ch)
                }
                !quoted && depth == 0 && ch == ',' -> {
                    result.add(current.toString())
                    current.setLength(0)
                }
                else -> current.append(ch)
            }
        }
        if (current.isNotBlank()) {
            result.add(current.toString())
        }
        return result
    }

    private fun <T> List<T>.joinToJson(transform: (T) -> String): String =
        joinToString(prefix = "[", postfix = "]", separator = ",") { transform(it) }
}
