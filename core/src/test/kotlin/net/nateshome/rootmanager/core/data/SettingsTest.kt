package net.nateshome.rootmanager.core.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SettingsTest {
    private val dir: File = Files.createTempDirectory("settings").toFile()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val settings = Settings.create(File(dir, "s.preferences_pb"), scope)

    @After fun cleanup() {
        scope.cancel()
        dir.deleteRecursively()
    }

    @Test fun defaultsAreMaterialYouOnAndSystemTheme() = runBlocking {
        val s = settings.flow.first()
        assertEquals(ThemeMode.SYSTEM, s.themeMode)
        assertTrue(s.dynamicColor)
        assertEquals(30, s.askTimeoutSeconds)
    }

    @Test fun updatesPersistAndLeaveOtherFieldsAlone() = runBlocking {
        settings.update { it.copy(themeMode = ThemeMode.DARK, ignoredModuleUpdates = setOf("encore")) }
        settings.update { it.copy(dynamicColor = false, updateChannel = UpdateChannel.CUSTOM, customChannelUrl = "https://x/y.json") }
        val s = settings.flow.first()
        assertEquals(ThemeMode.DARK, s.themeMode)
        assertEquals(false, s.dynamicColor)
        assertEquals(UpdateChannel.CUSTOM, s.updateChannel)
        assertEquals("https://x/y.json", s.customChannelUrl)
        assertEquals(setOf("encore"), s.ignoredModuleUpdates)
    }
}
