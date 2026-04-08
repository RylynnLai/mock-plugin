package com.debugtools.mocktraffic.client

import com.debugtools.mocktraffic.model.AttachRequest
import com.debugtools.mocktraffic.model.AttachState
import com.debugtools.mocktraffic.model.MockRule
import com.debugtools.mocktraffic.model.TrafficItem
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets

class HelperApiClient(private val baseUrl: String = "http://127.0.0.1:17879") {
    private val client = HttpClient.newHttpClient()

    fun fetchTraffic(): List<TrafficItem> =
        parseObjects(sendGet("/traffic")).map { obj ->
            TrafficItem(
                id = obj["id"].orEmpty(),
                timestampMs = obj["timestampMs"]?.toLongOrNull() ?: 0L,
                method = obj["method"].orEmpty(),
                host = obj["host"].orEmpty(),
                path = obj["path"].orEmpty(),
                query = obj["query"],
                statusCode = obj["statusCode"]?.toIntOrNull(),
                requestBodyPreview = obj["requestBodyPreview"],
                responseBodyPreview = obj["responseBodyPreview"],
                mocked = obj["mocked"]?.toBooleanStrictOrNull() ?: false,
                scheme = obj["scheme"] ?: "http",
            )
        }

    fun fetchMocks(): List<MockRule> =
        parseObjects(sendGet("/mocks")).map { obj ->
            MockRule(
                method = obj["method"].orEmpty(),
                hostPattern = obj["hostPattern"],
                path = obj["path"].orEmpty(),
                statusCode = obj["statusCode"]?.toIntOrNull() ?: 200,
                body = obj["body"].orEmpty(),
                enabled = obj["enabled"]?.toBooleanStrictOrNull() ?: true,
            )
        }

    fun fetchAttachState(): AttachState {
        val obj = parseObject(sendGet("/attach"))
        return AttachState(
            emulatorId = obj["emulatorId"],
            appPackage = obj["appPackage"],
            attachedAtMs = obj["attachedAtMs"]?.toLongOrNull(),
        )
    }

    fun createMock(rule: MockRule) {
        sendPost(
            "/mocks",
            """
            {
              "method":"${escape(rule.method)}",
              "hostPattern":${nullable(rule.hostPattern)},
              "path":"${escape(rule.path)}",
              "statusCode":${rule.statusCode},
              "body":${nullable(rule.body)},
              "enabled":${rule.enabled}
            }
            """.trimIndent(),
        )
    }

    fun removeMock(method: String, path: String) {
        val encodedPath = URLEncoder.encode(path.removePrefix("/"), StandardCharsets.UTF_8)
        val request = HttpRequest.newBuilder(URI.create("$baseUrl/mocks/$method/$encodedPath"))
            .DELETE()
            .build()
        client.send(request, HttpResponse.BodyHandlers.discarding())
    }

    fun attach(request: AttachRequest) {
        sendPost(
            "/attach",
            """{"emulatorId":"${escape(request.emulatorId)}","appPackage":"${escape(request.appPackage)}"}""",
        )
    }

    private fun sendGet(path: String): String {
        val request = HttpRequest.newBuilder(URI.create(baseUrl + path)).GET().build()
        return client.send(request, HttpResponse.BodyHandlers.ofString()).body()
    }

    private fun sendPost(path: String, body: String): String {
        val request = HttpRequest.newBuilder(URI.create(baseUrl + path))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build()
        return client.send(request, HttpResponse.BodyHandlers.ofString()).body()
    }

    private fun nullable(value: String?): String = if (value == null) "null" else "\"${escape(value)}\""

    private fun escape(value: String): String = value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")

    private fun parseObjects(json: String): List<Map<String, String?>> {
        val trimmed = json.trim().removePrefix("[").removeSuffix("]")
        if (trimmed.isBlank()) {
            return emptyList()
        }
        return splitTopLevel(trimmed).map(::parseObject)
    }

    private fun parseObject(json: String): Map<String, String?> {
        val body = json.trim().removePrefix("{").removeSuffix("}")
        if (body.isBlank()) {
            return emptyMap()
        }
        return splitTopLevel(body).mapNotNull { entry ->
            val parts = entry.split(':', limit = 2)
            if (parts.size != 2) {
                null
            } else {
                val key = parts[0].trim().removeSurrounding("\"")
                val raw = parts[1].trim()
                val value = when (raw) {
                    "null" -> null
                    "true", "false" -> raw
                    else -> raw.removeSurrounding("\"").replace("\\n", "\n").replace("\\\"", "\"").replace("\\\\", "\\")
                }
                key to value
            }
        }.toMap()
    }

    private fun splitTopLevel(input: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var depth = 0
        var quoted = false
        var escaped = false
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
}
