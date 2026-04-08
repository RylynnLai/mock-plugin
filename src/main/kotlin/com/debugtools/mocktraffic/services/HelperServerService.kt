package com.debugtools.mocktraffic.services

import com.debugtools.mocktraffic.helper.LocalHelperServer
import com.intellij.openapi.Disposable
import com.intellij.openapi.components.Service

@Service(Service.Level.APP)
class HelperServerService : Disposable {
    private val server = LocalHelperServer()

    fun startIfNeeded() {
        if (!server.isRunning()) {
            server.start()
        }
    }

    fun isRunning(): Boolean = server.isRunning()

    override fun dispose() {
        server.stop()
    }
}
