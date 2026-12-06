package net.nateshome.rootmanager.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.nateshome.rootmanager.core.shell.Quote
import net.nateshome.rootmanager.ui.shell.Destinations
import java.net.URLDecoder

/** A place in the app: a [dest] from [Dest] and an optional [arg] (a uid, module id, package or tab). */
data class Route(val dest: String, val arg: String? = null)

/** Every destination a deep link can name. The five tabs come from the shell; the rest open over their parent tab. */
object Dest {
	const val HOME = Destinations.HOME
	const val ROOT = Destinations.ROOT
	const val MODULES = Destinations.MODULES
	const val XPOSED = Destinations.XPOSED
	const val SETTINGS = Destinations.SETTINGS
	const val DISCOVER = Destinations.DISCOVER
	const val ENGINES = Destinations.ENGINES
	const val DENYLIST = "denylist"
	const val SCOPE = "scope"
	const val SETUP = "setup"
	const val AUDIT = "audit"
	const val ASK_PREVIEW = "ask-preview"
	const val DEMO = "demo"

	/** The tab a destination sits under: what the shell highlights and where Back leads. */
	fun parentTab(dest: String): String = when (dest) {
		HOME, ENGINES -> HOME
		ROOT, DENYLIST -> ROOT
		MODULES, DISCOVER -> MODULES
		XPOSED, SCOPE -> XPOSED
		else -> SETTINGS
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
		val dest = match.groupValues[1]
		val arg = match.groupValues[2].takeIf { it.isNotEmpty() }?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() ?: return null }
		val valid = when (dest) {
			Dest.HOME, Dest.XPOSED, Dest.SETTINGS, Dest.ENGINES, Dest.DENYLIST, Dest.SETUP, Dest.AUDIT, Dest.ASK_PREVIEW -> arg == null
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

	/** Switches tab: no history. */
	fun selectTab(id: String) {
		back.clear()
		route = Route(id)
	}

	/** Opens [next] over the current place; Back returns here. */
	fun open(next: Route) {
		if (next == route) return
		back.addLast(route)
		if (back.size > MAX_HISTORY) back.removeFirst()
		route = next
	}

	fun open(dest: String, arg: String? = null) = open(Route(dest, arg))

	fun back() {
		route = back.removeLastOrNull() ?: return
	}

	/** A deep link lands on its place with its parent tab behind it. */
	fun jump(target: Route) {
		back.clear()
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
