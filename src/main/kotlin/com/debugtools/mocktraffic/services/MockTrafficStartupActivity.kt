package com.debugtools.mocktraffic.services

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity

class MockTrafficStartupActivity : ProjectActivity {
    override suspend fun execute(project: Project) {
        ApplicationManager.getApplication().getService(HelperServerService::class.java).startIfNeeded()
    }
}
