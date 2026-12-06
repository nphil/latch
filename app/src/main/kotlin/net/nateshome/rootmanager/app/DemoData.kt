package net.nateshome.rootmanager.app

import net.nateshome.rootmanager.core.fake.FakeData
import net.nateshome.rootmanager.core.fake.FakeEngine
import net.nateshome.rootmanager.core.fake.FakeFramework
import net.nateshome.rootmanager.ui.screens.HomeData
import net.nateshome.rootmanager.ui.screens.ModulesData

/** Shell-phase data: the fake engine and framework stand in until the adapters are wired in. */
object DemoData {
	private val engine = FakeEngine()
	private val framework = FakeFramework()

	suspend fun home(): HomeData = HomeData(
		engineName = engine.displayName,
		engine = engine.status().getOrThrow(),
		engineUpdate = FakeData.magiskUpdate,
		capabilities = engine.capabilities,
		frameworkName = framework.displayName,
		framework = framework.status().getOrThrow(),
		modules = engine.modules().getOrThrow(),
		moduleUpdateCount = FakeData.moduleUpdates.size,
		grants = engine.grants().getOrThrow(),
		appVersion = BuildConfig.VERSION_NAME
	)

	suspend fun modules(): ModulesData = ModulesData(
		modules = engine.modules().getOrThrow(),
		updates = FakeData.moduleUpdates,
		capabilities = engine.capabilities
	)
}
