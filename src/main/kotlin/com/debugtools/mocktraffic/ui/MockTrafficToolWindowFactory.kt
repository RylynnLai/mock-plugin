package com.debugtools.mocktraffic.ui

import com.debugtools.mocktraffic.client.HelperApiClient
import com.debugtools.mocktraffic.model.AttachRequest
import com.debugtools.mocktraffic.model.DeviceInfo
import com.debugtools.mocktraffic.model.MockRule
import com.debugtools.mocktraffic.model.TrafficItem
import com.debugtools.mocktraffic.services.AdbDeviceService
import com.debugtools.mocktraffic.services.HelperServerService
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.ui.components.JBList
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.content.ContentFactory
import java.awt.BorderLayout
import java.awt.GridLayout
import javax.swing.DefaultListCellRenderer
import javax.swing.DefaultListModel
import javax.swing.JButton
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JSplitPane
import javax.swing.JTabbedPane
import javax.swing.JTextArea
import javax.swing.JTextField
import javax.swing.JList
import javax.swing.ListSelectionModel

class MockTrafficToolWindowFactory : ToolWindowFactory, DumbAware {
    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val client = HelperApiClient()
        val helperService = ApplicationManager.getApplication().getService(HelperServerService::class.java)
        val adbDeviceService = ApplicationManager.getApplication().getService(AdbDeviceService::class.java)

        val trafficModel = DefaultListModel<TrafficItem>()
        val rulesModel = DefaultListModel<MockRule>()
        val devicesModel = DefaultListModel<DeviceInfo>()
        val trafficList = JBList(trafficModel)
        val rulesList = JBList(rulesModel)
        val devicesList = JBList(devicesModel)
        val detailsArea = JTextArea().apply {
            isEditable = false
            lineWrap = true
            wrapStyleWord = true
        }

        trafficList.selectionMode = ListSelectionModel.SINGLE_SELECTION
        trafficList.addListSelectionListener {
            val item = trafficList.selectedValue
            detailsArea.text = if (item == null) {
                "Select a traffic item to inspect details."
            } else {
                buildTrafficDetails(item)
            }
        }

        val emulatorField = JTextField("emulator-5554")
        val packageField = JTextField("com.example.debug")
        val attachStatus = JLabel("Not attached")
        val helperProxyField = JTextField("10.0.2.2:17878")

        val refreshAll = {
            trafficModel.clear()
            client.fetchTraffic().forEach(trafficModel::addElement)
            rulesModel.clear()
            client.fetchMocks().forEach(rulesModel::addElement)
            devicesModel.clear()
            runCatching { adbDeviceService.listDevices() }
                .getOrElse {
                    listOf(
                        DeviceInfo(
                            serial = "adb unavailable",
                            state = it.message ?: "unknown error",
                        ),
                    )
                }
                .forEach(devicesModel::addElement)
            val attachState = client.fetchAttachState()
            attachStatus.text = if (attachState.emulatorId == null) {
                "Not attached"
            } else {
                "Attached to ${attachState.emulatorId} / ${attachState.appPackage}"
            }
        }

        val root = JPanel(BorderLayout())
        val toolbar = JPanel().apply {
            add(JButton("Start Capture").apply {
                addActionListener {
                    helperService.startIfNeeded()
                    refreshAll()
                }
            })
            add(JButton("Refresh").apply {
                addActionListener { refreshAll() }
            })
        }
        root.add(toolbar, BorderLayout.NORTH)

        val tabs = JTabbedPane()
        tabs.addTab("Traffic", buildTrafficPanel(trafficList, detailsArea, client, refreshAll))
        tabs.addTab("Mock Rules", buildRulesPanel(rulesList, client, refreshAll))
        tabs.addTab(
            "Devices",
            buildDevicesPanel(
                devicesList,
                emulatorField,
                packageField,
                helperProxyField,
                attachStatus,
                adbDeviceService,
                client,
                refreshAll,
            ),
        )
        root.add(tabs, BorderLayout.CENTER)

        val content = ContentFactory.getInstance().createContent(root, "", false)
        toolWindow.contentManager.addContent(content)

        helperService.startIfNeeded()
        refreshAll()
    }

    private fun buildTrafficPanel(
        trafficList: JBList<TrafficItem>,
        detailsArea: JTextArea,
        client: HelperApiClient,
        refreshAll: () -> Unit,
    ): JPanel {
        val panel = JPanel(BorderLayout())
        trafficList.cellRenderer = object : DefaultListCellRenderer() {
            override fun getListCellRendererComponent(
                list: JList<*>?,
                value: Any?,
                index: Int,
                isSelected: Boolean,
                cellHasFocus: Boolean,
            ) = super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus).also {
                val item = value as? TrafficItem
                text = item?.let { "${it.method} ${it.path}  ${it.statusCode ?: "-"}  ${it.host}" } ?: ""
            }
        }
        val actions = JPanel().apply {
            add(JButton("Mock This API").apply {
                addActionListener {
                    val item = trafficList.selectedValue ?: return@addActionListener
                    client.createMock(
                        MockRule(
                            method = item.method,
                            path = item.path,
                            statusCode = item.statusCode ?: 200,
                            body = item.responseBodyPreview ?: "",
                        ),
                    )
                    refreshAll()
                }
            })
        }
        panel.add(actions, BorderLayout.NORTH)
        panel.add(
            JSplitPane(JSplitPane.VERTICAL_SPLIT, JBScrollPane(trafficList), JBScrollPane(detailsArea)).apply {
                resizeWeight = 0.7
            },
            BorderLayout.CENTER,
        )
        return panel
    }

    private fun buildRulesPanel(
        rulesList: JBList<MockRule>,
        client: HelperApiClient,
        refreshAll: () -> Unit,
    ): JPanel {
        val panel = JPanel(BorderLayout())
        rulesList.cellRenderer = object : DefaultListCellRenderer() {
            override fun getListCellRendererComponent(
                list: JList<*>?,
                value: Any?,
                index: Int,
                isSelected: Boolean,
                cellHasFocus: Boolean,
            ) = super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus).also {
                val item = value as? MockRule
                text = item?.let { "${it.method} ${it.path} -> ${it.statusCode}" } ?: ""
            }
        }
        val actions = JPanel().apply {
            add(JButton("Disable Mock").apply {
                addActionListener {
                    val rule = rulesList.selectedValue ?: return@addActionListener
                    client.removeMock(rule.method, rule.path)
                    refreshAll()
                }
            })
        }
        panel.add(actions, BorderLayout.NORTH)
        panel.add(JBScrollPane(rulesList), BorderLayout.CENTER)
        return panel
    }

    private fun buildDevicesPanel(
        devicesList: JBList<DeviceInfo>,
        emulatorField: JTextField,
        packageField: JTextField,
        helperProxyField: JTextField,
        attachStatus: JLabel,
        adbDeviceService: AdbDeviceService,
        client: HelperApiClient,
        refreshAll: () -> Unit,
    ): JPanel {
        val panel = JPanel(BorderLayout())
        devicesList.selectionMode = ListSelectionModel.SINGLE_SELECTION
        devicesList.cellRenderer = object : DefaultListCellRenderer() {
            override fun getListCellRendererComponent(
                list: JList<*>?,
                value: Any?,
                index: Int,
                isSelected: Boolean,
                cellHasFocus: Boolean,
            ) = super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus).also {
                val item = value as? DeviceInfo
                text = item?.let {
                    val name = it.avdName ?: it.model ?: it.deviceName ?: "Unknown"
                    val proxy = it.proxy ?: "no proxy"
                    "${it.serial}  [$name]  Android ${it.androidVersion ?: "?"}  proxy=$proxy"
                } ?: ""
            }
        }
        devicesList.addListSelectionListener {
            val selected = devicesList.selectedValue ?: return@addListSelectionListener
            emulatorField.text = selected.serial
        }

        val form = JPanel(GridLayout(4, 2, 8, 8)).apply {
            add(JLabel("Emulator"))
            add(emulatorField)
            add(JLabel("App Package"))
            add(packageField)
            add(JLabel("Helper Proxy"))
            add(helperProxyField)
            add(JLabel("Status"))
            add(attachStatus)
        }
        val actions = JPanel().apply {
            add(JButton("Discover Devices").apply {
                addActionListener { refreshAll() }
            })
            add(JButton("Use Selected").apply {
                addActionListener {
                    val selected = devicesList.selectedValue ?: return@addActionListener
                    emulatorField.text = selected.serial
                }
            })
            add(JButton("Set Emulator Proxy").apply {
                addActionListener {
                    val serial = emulatorField.text.trim()
                    val proxyValue = helperProxyField.text.trim()
                    val host = proxyValue.substringBefore(":", "")
                    val port = proxyValue.substringAfter(":", "").toIntOrNull()
                    if (!serial.startsWith("emulator-") || host.isBlank() || port == null) {
                        Messages.showErrorDialog("Select an emulator and provide proxy as host:port.", "Mock Traffic")
                        return@addActionListener
                    }
                    runCatching { adbDeviceService.setEmulatorProxy(serial, host, port) }
                        .onSuccess {
                            refreshAll()
                            Messages.showInfoMessage("Proxy set to $it", "Mock Traffic")
                        }
                        .onFailure {
                            Messages.showErrorDialog(it.message ?: "Failed to set emulator proxy.", "Mock Traffic")
                        }
                }
            })
            add(JButton("Clear Proxy").apply {
                addActionListener {
                    val serial = emulatorField.text.trim()
                    if (!serial.startsWith("emulator-")) {
                        Messages.showErrorDialog("Select an emulator first.", "Mock Traffic")
                        return@addActionListener
                    }
                    runCatching { adbDeviceService.clearEmulatorProxy(serial) }
                        .onSuccess {
                            refreshAll()
                            Messages.showInfoMessage("Proxy cleared.", "Mock Traffic")
                        }
                        .onFailure {
                            Messages.showErrorDialog(it.message ?: "Failed to clear emulator proxy.", "Mock Traffic")
                        }
                }
            })
            add(JButton("Attach App").apply {
                addActionListener {
                    client.attach(
                        AttachRequest(
                            emulatorId = emulatorField.text.trim(),
                            appPackage = packageField.text.trim(),
                        ),
                    )
                    refreshAll()
                    Messages.showInfoMessage("Attach request sent to helper.", "Mock Traffic")
                }
            })
        }
        panel.add(form, BorderLayout.NORTH)
        panel.add(JBScrollPane(devicesList), BorderLayout.CENTER)
        panel.add(actions, BorderLayout.SOUTH)
        return panel
    }

    private fun buildTrafficDetails(item: TrafficItem): String = """
        Method: ${item.method}
        Scheme: ${item.scheme}
        Host: ${item.host}
        Path: ${item.path}
        Status: ${item.statusCode ?: "-"}
        Mocked: ${item.mocked}

        Request Preview:
        ${item.requestBodyPreview ?: "(empty)"}

        Response Preview:
        ${item.responseBodyPreview ?: "(empty)"}
    """.trimIndent()

    override fun shouldBeAvailable(project: Project): Boolean = true
}
