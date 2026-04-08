package com.debugtools.mocktraffic.helper

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors

class LocalHelperServer(
    private val controlPort: Int = 17879,
    private val proxyPort: Int = 17878,
    private val state: HelperState = HelperState(),
) {
    @Volatile
    private var server: HttpServer? = null
    private val proxyServer = HttpProxyServer(port = proxyPort, state = state)

    fun start() {
        if (server != null) {
            return
        }
        proxyServer.start()
        val httpServer = HttpServer.create(InetSocketAddress("127.0.0.1", controlPort), 0)
        httpServer.createContext("/traffic") { exchange ->
            if (exchange.requestMethod == "GET") {
                exchange.respond(200, JsonCodec.traffic(state.listTraffic()))
            } else {
                exchange.respond(405, """{"error":"method not allowed"}""")
            }
        }
        httpServer.createContext("/mocks") { exchange ->
            when (exchange.requestMethod) {
                "GET" -> exchange.respond(200, JsonCodec.mocks(state.listMocks()))
                "POST" -> {
                    val body = exchange.readBody()
                    val rule = state.addMock(JsonCodec.parseMockRule(body))
                    exchange.respond(201, JsonCodec.mocks(listOf(rule)))
                }
                else -> {
                    val path = exchange.requestURI.path.removePrefix("/mocks/")
                    if (exchange.requestMethod == "DELETE" && path.contains("/")) {
                        val method = path.substringBefore("/")
                        val route = "/" + URLDecoder.decode(path.substringAfter("/"), StandardCharsets.UTF_8)
                        val removed = state.removeMock(method, route)
                        exchange.respond(if (removed) 204 else 404, "")
                    } else {
                        exchange.respond(405, """{"error":"method not allowed"}""")
                    }
                }
            }
        }
        httpServer.createContext("/attach") { exchange ->
            if (exchange.requestMethod == "POST") {
                val attach = state.attach(JsonCodec.parseAttachRequest(exchange.readBody()))
                exchange.respond(200, JsonCodec.attachState(attach))
            } else if (exchange.requestMethod == "GET") {
                exchange.respond(200, JsonCodec.attachState(state.currentAttachState()))
            } else {
                exchange.respond(405, """{"error":"method not allowed"}""")
            }
        }
        httpServer.executor = Executors.newFixedThreadPool(4)
        httpServer.start()
        server = httpServer
    }

    fun stop() {
        server?.stop(0)
        server = null
        proxyServer.stop()
    }

    fun isRunning(): Boolean = server != null && proxyServer.isRunning()
}

private fun HttpExchange.readBody(): String =
    requestBody.use(InputStream::readBytes).toString(StandardCharsets.UTF_8)

private fun HttpExchange.respond(status: Int, body: String) {
    responseHeaders.add("Content-Type", "application/json; charset=utf-8")
    val bytes = body.toByteArray(StandardCharsets.UTF_8)
    sendResponseHeaders(status, bytes.size.toLong())
    responseBody.use { it.write(bytes) }
}
