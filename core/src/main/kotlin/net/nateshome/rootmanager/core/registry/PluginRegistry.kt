package net.nateshome.rootmanager.core.registry

import net.nateshome.rootmanager.core.engine.RootEngine
import net.nateshome.rootmanager.core.xposed.XposedFramework

/**
 * Holds the adapters the app registered. The app never lists a tool that has no working
 * adapter: [engines] and [frameworks] only contain adapters whose id is in the [catalog].
 */
class PluginRegistry(val catalog: EngineCatalog = EngineCatalog.bundled()) {
    private val engineList = ArrayList<RootEngine>()
    private val frameworkList = ArrayList<XposedFramework>()

    val engines: List<RootEngine> get() = engineList.toList()
    val frameworks: List<XposedFramework> get() = frameworkList.toList()

    /** Throws when the id is not in the catalog (no release feed to update from) or already registered. */
    fun register(engine: RootEngine) {
        requireEntry(engine.id, PluginKind.ENGINE)
        require(engineList.none { it.id == engine.id }) { "Engine ${engine.id} already registered" }
        engineList += engine
    }

    fun register(framework: XposedFramework) {
        requireEntry(framework.id, PluginKind.FRAMEWORK)
        require(frameworkList.none { it.id == framework.id }) { "Framework ${framework.id} already registered" }
        frameworkList += framework
    }

    fun engine(id: String): RootEngine? = engineList.firstOrNull { it.id == id }
    fun framework(id: String): XposedFramework? = frameworkList.firstOrNull { it.id == id }
    fun entry(id: String): PluginEntry? = catalog.entry(id)

    private fun requireEntry(id: String, kind: PluginKind) {
        val entry = catalog.entry(id)
        require(entry != null && entry.kind == kind) { "No $kind entry '$id' in engines.json" }
    }
}
