package net.nateshome.rootmanager.app

import android.app.Application
import net.nateshome.rootmanager.core.apps.InstalledApps
import net.nateshome.rootmanager.core.data.AuditLog
import net.nateshome.rootmanager.core.data.Settings
import net.nateshome.rootmanager.core.engine.RootEngine
import net.nateshome.rootmanager.core.shell.RootShell
import net.nateshome.rootmanager.feature.ask.AskHost

/** Holds the [AppGraph] and hands the Ask activity what it needs. */
class RootManagerApp : Application(), AskHost {
	val graph: AppGraph by lazy { AppGraph(this, demo = BuildConfig.DEBUG && isDemo()) }

	override fun onCreate() {
		super.onCreate()
		StartupTrace.init(this)
		// The graph (settings read, objects, snapshot file) is built off the main thread; the first activity picks it up.
		Thread({ graph; StartupTrace.mark("graph built") }, "graph-init").start()
	}

	override val askEngine: RootEngine? get() = graph.askEngine
	override val askShell: RootShell get() = graph.askShell
	override val askAuditLog: AuditLog get() = graph.askAuditLog
	override val askSettings: Settings get() = graph.askSettings
	override val askApps: InstalledApps get() = graph.askApps

	/** Debug builds only: run on fake data (`rootmanager://demo/on` and `.../off`). */
	fun isDemo(): Boolean = getSharedPreferences(DEBUG_PREFS, MODE_PRIVATE).getBoolean(DEMO_KEY, false)

	fun setDemo(on: Boolean) {
		getSharedPreferences(DEBUG_PREFS, MODE_PRIVATE).edit().putBoolean(DEMO_KEY, on).commit()
	}

	private companion object {
		const val DEBUG_PREFS = "debug"
		const val DEMO_KEY = "demo"
	}
}
