package net.nateshome.rootmanager.app

import kotlinx.coroutines.runBlocking
import net.nateshome.rootmanager.app.home.HomeAttention
import net.nateshome.rootmanager.app.home.HomeData
import net.nateshome.rootmanager.app.setup.CheckId
import net.nateshome.rootmanager.app.setup.CheckState
import net.nateshome.rootmanager.app.setup.Fix
import net.nateshome.rootmanager.app.setup.SetupCheck
import net.nateshome.rootmanager.core.data.AuditEntry
import net.nateshome.rootmanager.core.engine.countAt
import net.nateshome.rootmanager.core.fake.FakeData
import net.nateshome.rootmanager.core.fake.FakeEngine
import net.nateshome.rootmanager.core.fake.FakeFramework

/** Fake data from core's FakeEngine and FakeFramework, read the way the app reads the real ones. */
object Fixtures {
	private val engine = FakeEngine()
	private val framework = FakeFramework()

	/** Hand-built setup checks: the helper, autostart and battery still need work. */
	val checks = listOf(
		SetupCheck(CheckId.ROOT, "Root access", CheckState.OK, "Granted"),
		SetupCheck(CheckId.HELPER_INSTALLED, "Helper module", CheckState.OK, "Installed, current"),
		SetupCheck(CheckId.HELPER_RUNNING, "Helper running", CheckState.MISSING, "Not running. Reboot after installing.", Fix.NONE),
		SetupCheck(CheckId.NOTIFICATIONS, "Notifications", CheckState.OK, "Allowed"),
		SetupCheck(CheckId.AUTOSTART, "Autostart", CheckState.MISSING, "Blocked", Fix.ROOT_COMMAND, canOpenSettings = true),
		SetupCheck(CheckId.POPUP, "Pop-ups while in background", CheckState.OK, "Allowed"),
		SetupCheck(CheckId.BATTERY, "Battery unrestricted", CheckState.MISSING, "Restricted", Fix.ROOT_COMMAND, canOpenSettings = true)
	)

	fun home(withAttention: Boolean = true): HomeData = runBlocking {
		val modules = engine.modules().getOrThrow()
		val update = FakeData.magiskUpdate
		val updates = FakeData.moduleUpdates.size
		HomeData(
			engineName = engine.displayName,
			engine = engine.status().getOrThrow(),
			engineUpdate = update,
			capabilities = engine.capabilities,
			frameworkName = framework.displayName,
			framework = framework.status().getOrThrow(),
			modules = modules,
			moduleUpdateCount = updates,
			grantCounts = engine.grants().getOrThrow().countAt(FakeData.NOW_MILLIS / 1000),
			appVersion = "0.1.0",
			attention = if (withAttention) HomeAttention.build(engine.displayName, true, update, updates, modules, checks) else emptyList()
		)
	}

	val audit = listOf(
		AuditEntry(FakeData.NOW_MILLIS - 3_600_000, "root", "grant", "com.example.probe"),
		AuditEntry(FakeData.NOW_MILLIS - 1_800_000, "modules", "install", "Encore Tweaks"),
		AuditEntry(FakeData.NOW_MILLIS - 900_000, "setup", "fix", "Autostart", "Autostart: still blocked", ok = false),
		AuditEntry(FakeData.NOW_MILLIS - 600_000, "ask", "allow once", "com.example.files"),
		AuditEntry(FakeData.NOW_MILLIS - 120_000, "home", "reboot", "recovery"),
		AuditEntry(FakeData.NOW_MILLIS, "settings", "backup")
	)
}
