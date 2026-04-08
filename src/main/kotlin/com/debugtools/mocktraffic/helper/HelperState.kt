package com.debugtools.mocktraffic.helper

import com.debugtools.mocktraffic.model.AttachRequest
import com.debugtools.mocktraffic.model.AttachState
import com.debugtools.mocktraffic.model.MockRule
import com.debugtools.mocktraffic.model.TrafficItem
import java.util.concurrent.CopyOnWriteArrayList

class HelperState {
    private val traffic = CopyOnWriteArrayList(seedTraffic())
    private val mocks = CopyOnWriteArrayList<MockRule>()

    @Volatile
    private var attachState = AttachState()

    fun listTraffic(): List<TrafficItem> = traffic.sortedByDescending { it.timestampMs }

    fun listMocks(): List<MockRule> = mocks.sortedBy { "${it.method} ${it.path}" }

    fun addTraffic(item: TrafficItem) {
        traffic.add(item)
        while (traffic.size > 200) {
            traffic.removeFirstOrNull()
        }
    }

    fun findMock(method: String, path: String, host: String? = null): MockRule? =
        mocks.firstOrNull {
            it.enabled &&
                it.method.equals(method, ignoreCase = true) &&
                it.path == path &&
                (it.hostPattern == null || it.hostPattern == host)
        }

    fun addMock(rule: MockRule): MockRule {
        mocks.removeIf { it.method.equals(rule.method, ignoreCase = true) && it.path == rule.path }
        mocks.add(rule)
        traffic.replaceAll { item ->
            if (item.method.equals(rule.method, ignoreCase = true) && item.path == rule.path) {
                item.copy(mocked = true)
            } else {
                item
            }
        }
        return rule
    }

    fun removeMock(method: String, path: String): Boolean {
        val removed = mocks.removeIf { it.method.equals(method, ignoreCase = true) && it.path == path }
        if (removed) {
            traffic.replaceAll { item ->
                if (item.method.equals(method, ignoreCase = true) && item.path == path) {
                    item.copy(mocked = false)
                } else {
                    item
                }
            }
        }
        return removed
    }

    fun attach(request: AttachRequest): AttachState {
        attachState = AttachState(
            emulatorId = request.emulatorId,
            appPackage = request.appPackage,
            attachedAtMs = System.currentTimeMillis(),
        )
        return attachState
    }

    fun currentAttachState(): AttachState = attachState

    private fun seedTraffic(): List<TrafficItem> {
        val now = System.currentTimeMillis()
        return listOf(
            TrafficItem(
                id = "seed-1",
                timestampMs = now - 45_000,
                method = "GET",
                host = "api.example.com",
                path = "/v1/profile",
                statusCode = 200,
                responseBodyPreview = """{"name":"Taylor","tier":"pro"}""",
            ),
            TrafficItem(
                id = "seed-2",
                timestampMs = now - 30_000,
                method = "POST",
                host = "api.example.com",
                path = "/v1/orders",
                statusCode = 201,
                requestBodyPreview = """{"sku":"coffee","count":2}""",
                responseBodyPreview = """{"id":"ord_42","status":"created"}""",
            ),
            TrafficItem(
                id = "seed-3",
                timestampMs = now - 10_000,
                method = "CONNECT",
                host = "secure.example.com",
                path = "443",
                statusCode = 200,
                scheme = "https",
                responseBodyPreview = "HTTPS tunnel passthrough",
            ),
        )
    }
}
