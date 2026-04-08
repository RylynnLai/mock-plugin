package com.debugtools.mocktraffic.helper

fun main() {
    val server = LocalHelperServer()
    server.start()
    println("Mock Traffic control API listening on http://127.0.0.1:17879")
    println("Mock Traffic HTTP proxy listening on 0.0.0.0:17878")
    Thread.currentThread().join()
}
