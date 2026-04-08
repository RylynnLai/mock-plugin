package com.debugtools.mocktraffic.helper

import com.debugtools.mocktraffic.model.TrafficItem
import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class HttpProxyServer(
    private val port: Int = 17878,
    private val state: HelperState,
) {
    private val executor: ExecutorService = Executors.newCachedThreadPool()
    private val httpClient = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build()

    @Volatile
    private var serverSocket: ServerSocket? = null

    fun start() {
        if (serverSocket != null) {
            return
        }
        val socket = ServerSocket(port)
        serverSocket = socket
        executor.submit {
            while (!socket.isClosed) {
                runCatching { socket.accept() }
                    .onSuccess { client -> executor.submit { handleClient(client) } }
            }
        }
    }

    fun stop() {
        serverSocket?.close()
        serverSocket = null
        executor.shutdownNow()
    }

    fun isRunning(): Boolean = serverSocket?.isClosed == false

    private fun handleClient(client: Socket) {
        client.use { socket ->
            socket.tcpNoDelay = true
            val input = socket.getInputStream()
            val output = socket.getOutputStream()
            val headerBytes = readUntilHeaderEnd(input)
            if (headerBytes.isEmpty()) {
                return
            }
            val headerText = headerBytes.toString(StandardCharsets.ISO_8859_1)
            val lines = headerText.split("\r\n")
            val requestLine = lines.firstOrNull() ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 3) {
                writeError(output, 400, "Bad Request")
                return
            }
            val method = parts[0]
            val target = parts[1]
            val headers = parseHeaders(lines.drop(1))
            when (method.uppercase(Locale.US)) {
                "CONNECT" -> handleConnect(socket, output, target)
                else -> handleHttp(method, target, headers, input, output)
            }
        }
    }

    private fun handleConnect(client: Socket, output: java.io.OutputStream, target: String) {
        val host = target.substringBefore(":")
        val port = target.substringAfter(":", "443").toIntOrNull() ?: 443
        val upstream = Socket(host, port)
        upstream.tcpNoDelay = true
        state.addTraffic(
            TrafficItem(
                id = UUID.randomUUID().toString(),
                timestampMs = System.currentTimeMillis(),
                method = "CONNECT",
                host = host,
                path = port.toString(),
                statusCode = 200,
                scheme = "https",
                responseBodyPreview = "HTTPS tunnel passthrough",
            ),
        )
        output.write("HTTP/1.1 200 Connection Established\r\n\r\n".toByteArray(StandardCharsets.ISO_8859_1))
        output.flush()
        val upstreamInput = upstream.getInputStream()
        val upstreamOutput = upstream.getOutputStream()
        val copyA = executor.submit { client.getInputStream().copyTo(upstreamOutput) }
        val copyB = executor.submit { upstreamInput.copyTo(output) }
        runCatching { copyA.get() }
        runCatching { copyB.get() }
        upstream.close()
    }

    private fun handleHttp(
        method: String,
        target: String,
        headers: Map<String, String>,
        input: java.io.InputStream,
        output: java.io.OutputStream,
    ) {
        val uri = buildRequestUri(target, headers["host"] ?: headers["Host"])
        if (uri == null) {
            writeError(output, 400, "Invalid Target")
            return
        }
        val contentLength = headers.entries.firstOrNull { it.key.equals("Content-Length", ignoreCase = true) }?.value?.toIntOrNull() ?: 0
        val requestBody = if (contentLength > 0) input.readNBytes(contentLength) else ByteArray(0)
        val path = uri.rawPath.ifBlank { "/" } + (uri.rawQuery?.let { "?$it" } ?: "")
        val host = uri.host ?: headers["host"] ?: ""
        val mock = state.findMock(method, uri.rawPath.ifBlank { "/" }, host)

        if (mock != null) {
            val bodyBytes = mock.body.toByteArray(StandardCharsets.UTF_8)
            output.write("HTTP/1.1 ${mock.statusCode} OK\r\n".toByteArray(StandardCharsets.ISO_8859_1))
            output.write("Content-Type: application/json; charset=utf-8\r\n".toByteArray(StandardCharsets.ISO_8859_1))
            output.write("Content-Length: ${bodyBytes.size}\r\n\r\n".toByteArray(StandardCharsets.ISO_8859_1))
            output.write(bodyBytes)
            output.flush()
            state.addTraffic(
                TrafficItem(
                    id = UUID.randomUUID().toString(),
                    timestampMs = System.currentTimeMillis(),
                    method = method,
                    host = host,
                    path = uri.rawPath.ifBlank { "/" },
                    query = uri.rawQuery,
                    statusCode = mock.statusCode,
                    requestHeaders = headers,
                    requestBodyPreview = requestBody.preview(),
                    responseBodyPreview = mock.body.take(4_000),
                    mocked = true,
                    scheme = uri.scheme ?: "http",
                ),
            )
            return
        }

        val builder = HttpRequest.newBuilder(uri)
        headers.forEach { (name, value) ->
            if (!name.equals("Host", ignoreCase = true) &&
                !name.equals("Content-Length", ignoreCase = true) &&
                !name.equals("Proxy-Connection", ignoreCase = true) &&
                !name.equals("Connection", ignoreCase = true)
            ) {
                builder.header(name, value)
            }
        }
        val request = builder.method(
            method,
            if (requestBody.isEmpty()) HttpRequest.BodyPublishers.noBody() else HttpRequest.BodyPublishers.ofByteArray(requestBody),
        ).build()
        val response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray())
        val body = response.body()
        output.write("HTTP/1.1 ${response.statusCode()} OK\r\n".toByteArray(StandardCharsets.ISO_8859_1))
        response.headers().map().forEach { (name, values) ->
            if (!name.equals("transfer-encoding", ignoreCase = true) && !name.equals("connection", ignoreCase = true)) {
                values.forEach { value ->
                    output.write("$name: $value\r\n".toByteArray(StandardCharsets.ISO_8859_1))
                }
            }
        }
        output.write("Content-Length: ${body.size}\r\n\r\n".toByteArray(StandardCharsets.ISO_8859_1))
        output.write(body)
        output.flush()

        state.addTraffic(
            TrafficItem(
                id = UUID.randomUUID().toString(),
                timestampMs = System.currentTimeMillis(),
                method = method,
                host = host,
                path = uri.rawPath.ifBlank { "/" },
                query = uri.rawQuery,
                statusCode = response.statusCode(),
                requestHeaders = headers,
                requestBodyPreview = requestBody.preview(),
                responseHeaders = response.headers().map().mapValues { it.value.joinToString(",") },
                responseBodyPreview = body.preview(),
                mocked = false,
                scheme = uri.scheme ?: "http",
            ),
        )
    }

    private fun buildRequestUri(target: String, hostHeader: String?): URI? =
        runCatching {
            if (target.startsWith("http://") || target.startsWith("https://")) {
                URI.create(target)
            } else {
                URI.create("http://${hostHeader.orEmpty()}$target")
            }
        }.getOrNull()

    private fun parseHeaders(lines: List<String>): Map<String, String> =
        lines
            .takeWhile { it.isNotBlank() }
            .mapNotNull { line ->
                val index = line.indexOf(':')
                if (index <= 0) {
                    null
                } else {
                    line.substring(0, index).trim() to line.substring(index + 1).trim()
                }
            }
            .toMap()

    private fun readUntilHeaderEnd(input: java.io.InputStream): ByteArray {
        val buffer = ByteArrayOutputStream()
        var matched = 0
        while (true) {
            val next = input.read()
            if (next == -1) {
                break
            }
            buffer.write(next)
            matched = when {
                matched == 0 && next == '\r'.code -> 1
                matched == 1 && next == '\n'.code -> 2
                matched == 2 && next == '\r'.code -> 3
                matched == 3 && next == '\n'.code -> 4
                next == '\r'.code -> 1
                else -> 0
            }
            if (matched == 4) {
                break
            }
        }
        return buffer.toByteArray()
    }

    private fun writeError(output: java.io.OutputStream, status: Int, message: String) {
        val body = """{"error":"$message"}""".toByteArray(StandardCharsets.UTF_8)
        output.write("HTTP/1.1 $status $message\r\n".toByteArray(StandardCharsets.ISO_8859_1))
        output.write("Content-Type: application/json; charset=utf-8\r\n".toByteArray(StandardCharsets.ISO_8859_1))
        output.write("Content-Length: ${body.size}\r\n\r\n".toByteArray(StandardCharsets.ISO_8859_1))
        output.write(body)
        output.flush()
    }
}

private fun ByteArray.preview(): String? =
    if (isEmpty()) null else toString(StandardCharsets.UTF_8).take(4_000)
