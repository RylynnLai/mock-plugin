package com.debugtools.mocktraffic.model

data class TrafficItem(
    val id: String,
    val timestampMs: Long,
    val method: String,
    val host: String,
    val path: String,
    val query: String? = null,
    val statusCode: Int? = null,
    val requestHeaders: Map<String, String> = emptyMap(),
    val requestBodyPreview: String? = null,
    val responseHeaders: Map<String, String> = emptyMap(),
    val responseBodyPreview: String? = null,
    val mocked: Boolean = false,
    val scheme: String = "http",
)

data class MockRule(
    val method: String,
    val hostPattern: String? = null,
    val path: String,
    val statusCode: Int = 200,
    val headers: Map<String, String> = emptyMap(),
    val body: String = "",
    val enabled: Boolean = true,
)

data class AttachRequest(
    val emulatorId: String,
    val appPackage: String,
)

data class AttachState(
    val emulatorId: String? = null,
    val appPackage: String? = null,
    val attachedAtMs: Long? = null,
)

data class DeviceInfo(
    val serial: String,
    val state: String,
    val model: String? = null,
    val product: String? = null,
    val deviceName: String? = null,
    val transportId: String? = null,
    val avdName: String? = null,
    val androidVersion: String? = null,
    val proxy: String? = null,
) {
    val isEmulator: Boolean
        get() = serial.startsWith("emulator-")
}
