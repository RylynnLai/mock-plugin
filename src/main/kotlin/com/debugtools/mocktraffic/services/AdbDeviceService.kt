package com.debugtools.mocktraffic.services

import com.debugtools.mocktraffic.model.DeviceInfo
import com.intellij.openapi.components.Service
import java.io.File
import java.util.Properties

@Service(Service.Level.APP)
class AdbDeviceService {
    fun listDevices(): List<DeviceInfo> {
        val output = runAdb("devices", "-l")
        return output.lineSequence()
            .drop(1)
            .map(String::trim)
            .filter { it.isNotBlank() }
            .mapNotNull(::parseDeviceLine)
            .map(::enrichDeviceInfo)
            .toList()
    }

    fun setEmulatorProxy(serial: String, host: String, port: Int): String {
        require(serial.startsWith("emulator-")) { "Proxy configuration is only supported for emulator devices." }
        runAdb("-s", serial, "shell", "settings", "put", "global", "http_proxy", "$host:$port")
        return readProxy(serial).orEmpty()
    }

    fun clearEmulatorProxy(serial: String): String? {
        require(serial.startsWith("emulator-")) { "Proxy configuration is only supported for emulator devices." }
        runAdb("-s", serial, "shell", "settings", "put", "global", "http_proxy", ":0")
        val proxy = readProxy(serial)
        return proxy?.takeUnless { it == ":0" || it == "null" }
    }

    private fun enrichDeviceInfo(device: DeviceInfo): DeviceInfo {
        val proxy = if (device.isEmulator) readProxy(device.serial) else null
        val avdName = if (device.isEmulator) readAvdName(device.serial) else null
        val androidVersion = readAndroidVersion(device.serial)
        return device.copy(
            avdName = avdName,
            androidVersion = androidVersion,
            proxy = proxy,
        )
    }

    private fun readAvdName(serial: String): String? =
        runAdb("-s", serial, "emu", "avd", "name")
            .lineSequence()
            .map(String::trim)
            .firstOrNull { it.isNotBlank() && it != "OK" }

    private fun readProxy(serial: String): String? =
        runAdb("-s", serial, "shell", "settings", "get", "global", "http_proxy")
            .trim()
            .takeUnless { it.isBlank() || it == "null" }

    private fun readAndroidVersion(serial: String): String? =
        runAdb("-s", serial, "shell", "getprop", "ro.build.version.release")
            .trim()
            .takeUnless { it.isBlank() }

    private fun parseDeviceLine(line: String): DeviceInfo? {
        val parts = line.split(Regex("\\s+"))
        if (parts.size < 2) {
            return null
        }
        val serial = parts[0]
        val state = parts[1]
        val attributes = parts
            .drop(2)
            .mapNotNull { token ->
                val pair = token.split(':', limit = 2)
                if (pair.size == 2) pair[0] to pair[1] else null
            }
            .toMap()

        return DeviceInfo(
            serial = serial,
            state = state,
            model = attributes["model"],
            product = attributes["product"],
            deviceName = attributes["device"],
            transportId = attributes["transport_id"],
        )
    }

    private fun runAdb(vararg args: String): String {
        val adb = findAdbExecutable()
        val process = ProcessBuilder(listOf(adb) + args)
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().readText()
        val exitCode = process.waitFor()
        if (exitCode != 0) {
            error("adb ${args.joinToString(" ")} failed with exit code $exitCode:\n$output")
        }
        return output
    }

    private fun findAdbExecutable(): String {
        val sdkRoot = System.getProperty("android.sdk.path")
            ?: readSdkDirFromLocalProperties()
            ?: System.getenv("ANDROID_SDK_ROOT")
            ?: System.getenv("ANDROID_HOME")
        if (sdkRoot != null) {
            val adb = File(sdkRoot, "platform-tools/adb")
            if (adb.exists()) {
                return adb.absolutePath
            }
        }
        return File("/opt/homebrew/bin/adb").takeIf(File::exists)?.absolutePath
            ?: File("/usr/local/bin/adb").takeIf(File::exists)?.absolutePath
            ?: "adb"
    }

    private fun readSdkDirFromLocalProperties(): String? {
        val localProperties = File(System.getProperty("user.dir"), "local.properties")
        if (!localProperties.exists()) {
            return null
        }
        return runCatching {
            Properties().apply {
                localProperties.inputStream().use(::load)
            }.getProperty("sdk.dir")
        }.getOrNull()
    }
}
