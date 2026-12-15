package net.nateshome.rootmanager.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.nateshome.rootmanager.core.shell.Quote
import net.nateshome.rootmanager.feature.hide.HideDestinations
import net.nateshome.rootmanager.ui.shell.Destinations
import java.net.URLDecoder

/** A place in the app: a [dest] from [Dest] and an optional [arg] (a uid, module id, package or tab). */
data class Route(val dest: String, val arg: String? = null)

/** Every destination a deep link can name. The four tabs come from the shell; the rest open over their parent tab. */
object Dest {
	const val HOME = Destinations.HOME
	const val ROOT = Destinations.ROOT
	const val MODULES = Destinations.MODULES
	const val SETTINGS = Destinations.SETTINGS
	const val DISCOVER = Destinations.DISCOVER
	const val ENGINES = Destinations.ENGINES
	const val DENYLIST = "denylist"
	const val HIDE = HideDestinations.ID
	const val SCOPE = "scope"
	const val XPOSED_LOGS = "xposed-logs"
	const val XPOSED_SETTINGS = "xposed-settings"
	const val SETUP = "setup"
	const val AUDIT = "audit"
	const val ASK_PREVIEW = "ask-preview"
	const val DEMO = "demo"

	/** The tab a destination sits under: what the shell highlights and where Back leads. */
	fun parentTab(dest: String): String = when (dest) {
		HOME, ENGINES, XPOSED_LOGS, XPOSED_SETTINGS -> HOME
		ROOT, DENYLIST, HIDE -> ROOT
		MODULES, DISCOVER, SCOPE -> MODULES
		else -> SETTINGS
	}

	/** How many steps in a place sits: tabs 0, what opens from a tab 1, what opens from that 2. Decides slide direction. */
	fun depth(dest: String): Int = when (dest) {
		XPOSED_LOGS, XPOSED_SETTINGS -> 2
		ENGINES, DISCOVER, SCOPE, DENYLIST, HIDE, SETUP, AUDIT, ASK_PREVIEW -> 1
		else -> 0
	}

	fun isTab(dest: String): Boolean = dest in Destinations.all.map { it.id }
}

/** `rootmanager://<destination>[/<arg>]`, as used by `tools/tablet-check.sh`. */
object DeepLink {
	const val SCHEME = "rootmanager"
	private val shape = Regex("^$SCHEME://([a-z-]+)(?:/([^/?#]+))?/?(?:[?#].*)?$")
	private val discoverTabs = setOf("browse", "repos", "updates", "xposed")

	/** The route a link names, or null for anything that is not a destination with a valid argument. */
	fun parse(link: String?): Route? {
		val match = shape.matchEntire(link?.trim().orEmpty()) ?: return null
		// `xposed` is the old tab; the framework now lives on the Engines screen.
		val dest = match.groupValues[1].let { if (it == "xposed") Dest.ENGINES else it }
		val arg = match.groupValues[2].takeIf { it.isNotEmpty() }?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() ?: return null }
		val valid = when (dest) {
			Dest.HOME, Dest.SETTINGS, Dest.ENGINES, Dest.XPOSED_LOGS, Dest.XPOSED_SETTINGS, Dest.DENYLIST, Dest.HIDE, Dest.SETUP, Dest.AUDIT, Dest.ASK_PREVIEW -> arg == null
			Dest.ROOT -> arg == null || arg.toIntOrNull()?.let { it >= 0 } == true
			Dest.MODULES -> arg == null || Quote.isValidModuleId(arg)
			Dest.SCOPE -> arg != null && Quote.isValidPackageName(arg)
			Dest.DISCOVER -> arg == null || arg in discoverTabs
			Dest.DEMO -> arg == "on" || arg == "off"
			else -> false
		}
		return if (valid) Route(dest, arg) else null
	}
}

/**
 * Where the app is. Lives with the process (not the activity), so a rotation keeps the place,
 * and callbacks given to long-lived view models always reach the current state.
 */
class Navigator {
	var route by mutableStateOf(Route(Dest.HOME))
		private set
	private val back = ArrayDeque<Route>()

	val canGoBack: Boolean get() = back.isNotEmpty()

	/** The last move was a tab switch (the bar or rail), not a step in or back: it fades through instead of sliding. */
	var switchedTab = false
		private set

	/** The tab to highlight: the one this place was reached from, else the destination's own parent. */
	val tab: String
		get() = if (Dest.isTab(route.dest)) route.dest else back.firstOrNull { Dest.isTab(it.dest) }?.dest ?: Dest.parentTab(route.dest)

	/** Where Back would lead. */
	val previous: Route? get() = back.lastOrNull()

	/** Switches tab: no history. */
	fun selectTab(id: String) {
		back.clear()
		switchedTab = true
		route = Route(id)
	}

	/** Opens [next] over the current place; Back returns here. */
	fun open(next: Route) {
		if (next == route) return
		switchedTab = false
		back.addLast(route)
		if (back.size > MAX_HISTORY) back.removeFirst()
		route = next
	}

	fun open(dest: String, arg: String? = null) = open(Route(dest, arg))

	fun back() {
		switchedTab = false
		route = back.removeLastOrNull() ?: return
	}

	/** A deep link lands on its place with its parent tab behind it. */
	fun jump(target: Route) {
		back.clear()
		switchedTab = false
		if (Dest.isTab(target.dest)) {
			route = target
		} else {
			val parent = Route(Dest.parentTab(target.dest))
			back.addLast(parent)
			route = target
		}
	}

	private companion object {
		const val MAX_HISTORY = 12
	}
}
