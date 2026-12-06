package net.nateshome.rootmanager.feature.root

import net.nateshome.rootmanager.core.apps.AppInfo
import net.nateshome.rootmanager.core.apps.InstalledApps
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.nateshome.rootmanager.core.data.AuditLog
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.Grant
import net.nateshome.rootmanager.core.engine.Policy
import net.nateshome.rootmanager.core.engine.RootEngine
import net.nateshome.rootmanager.core.engine.supports
import net.nateshome.rootmanager.ui.components.Loadable

/** One app (or uid) in the Root list. [label] is the app name, or its package when the app is unknown. */
data class RootRow(val grant: Grant, val label: String) {
	val uid: Int get() = grant.uid
	val packageName: String get() = grant.packages.firstOrNull().orEmpty()
}

data class RefusedRow(val uid: Int, val label: String, val timeMillis: Long)

/** Everything the Root list and detail show. [nowSeconds] drives the remaining-time labels. */
data class RootData(
	val rows: List<RootRow>,
	val refused: List<RefusedRow> = emptyList(),
	val capabilities: Set<Capability> = Capability.entries.toSet(),
	val nowSeconds: Long = 0
)

/** Expiry choices offered on a grant, in seconds. 0 = no expiry. */
object Expiry {
	const val FOREVER = 0L
	const val TEN_MINUTES = 600L
	const val ONE_HOUR = 3600L
	const val ONE_DAY = 86_400L
	val choices = listOf(FOREVER, TEN_MINUTES, ONE_HOUR, ONE_DAY)
}

/**
 * Root access list: who may use root, for how long, and the refused attempts.
 * [authenticate] runs before a grant is allowed or revoked (the app backs it with the device lock).
 */
class RootViewModel(
	engine: RootEngine,
	audit: AuditLog,
	private val apps: InstalledApps,
	clockMillis: () -> Long = System::currentTimeMillis,
	private val authenticate: suspend () -> Boolean = { true },
	dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate
) : OpViewModel(engine, audit, "root", clockMillis, dispatcher) {
	private val _state = MutableStateFlow<Loadable<RootData>>(Loadable.Loading)
	val state: StateFlow<Loadable<RootData>> = _state.asStateFlow()

	private var known: List<AppInfo> = emptyList()
	private val refused = MutableStateFlow<List<Pair<Int, Long>>>(emptyList())

	init {
		refresh()
		if (engine.supports(Capability.REFUSED_ATTEMPTS)) {
			launchBackground {
				engine.refusedAttempts().collect { a ->
					refused.update { (listOf(a.uid to a.timeMillis) + it.filter { p -> p.first != a.uid }).take(MAX_REFUSED) }
					publishRefused()
				}
			}
		}
	}

	fun refresh() {
		scope.launch {
			if (!engine.supports(Capability.GRANTS)) {
				_state.value = Loadable.Ready(RootData(emptyList(), capabilities = engine.capabilities, nowSeconds = now() / 1000))
				return@launch
			}
			known = apps.load()
			when (val r = engine.grants()) {
				is net.nateshome.rootmanager.core.Outcome.Ok -> _state.value = Loadable.Ready(build(r.value))
				is net.nateshome.rootmanager.core.Outcome.Err -> _state.value = Loadable.Error(r.error.message)
			}
		}
	}

	private fun labelFor(uid: Int, packages: List<String> = emptyList()): String =
		known.firstOrNull { it.uid == uid }?.label
			?: packages.firstNotNullOfOrNull { p -> known.firstOrNull { it.packageName == p }?.label }
			?: packages.firstOrNull() ?: "uid $uid"

	private fun build(grants: List<Grant>) = RootData(
		rows = grants.filter { it.policy != Policy.QUERY }.map { RootRow(it, labelFor(it.uid, it.packages)) }
			.sortedWith(compareByDescending<RootRow> { it.grant.isAllowed }.thenBy { it.label.lowercase() }),
		refused = refusedRows(),
		capabilities = engine.capabilities,
		nowSeconds = now() / 1000
	)

	private fun refusedRows() = refused.value.map { (uid, t) -> RefusedRow(uid, labelFor(uid), t) }

	private fun publishRefused() {
		(_state.value as? Loadable.Ready)?.let { _state.value = it.copy(value = it.value.copy(refused = refusedRows())) }
	}

	private fun grantOf(uid: Int): Grant? =
		((_state.value as? Loadable.Ready)?.value?.rows)?.firstOrNull { it.uid == uid }?.grant

	private fun change(uid: Int, action: String, detail: String = "", needs: Capability = Capability.GRANTS, edit: (Grant) -> Grant) {
		val current = grantOf(uid) ?: return
		scope.launch {
			if (write(needs, action, uid.toString(), detail) { engine.setGrant(edit(current)) }) refresh()
		}
	}

	/** Allow (keeping a restriction and expiry already set) or deny the app. */
	fun setAllowed(uid: Int, allowed: Boolean) {
		val current = grantOf(uid) ?: return
		scope.launch {
			if (allowed && !authenticate()) return@launch
			val policy = if (allowed) Policy.ALLOW else Policy.DENY
			val next = current.copy(policy = policy, until = if (allowed) current.until else 0)
			if (write(Capability.GRANTS, if (allowed) "allow" else "deny", uid.toString()) { engine.setGrant(next) }) refresh()
		}
	}

	fun setRestricted(uid: Int, restricted: Boolean) = change(
		uid, if (restricted) "restrict" else "unrestrict", needs = Capability.GRANT_RESTRICT
	) { it.copy(policy = if (restricted) Policy.RESTRICT else Policy.ALLOW) }

	/** Grant for [seconds] from now, or [Expiry.FOREVER]. */
	fun setExpiry(uid: Int, seconds: Long) = change(
		uid, "expiry", if (seconds == Expiry.FOREVER) "forever" else "${seconds}s", needs = Capability.GRANT_EXPIRY
	) { it.copy(until = if (seconds == Expiry.FOREVER) 0 else now() / 1000 + seconds) }

	fun setLogging(uid: Int, on: Boolean) = change(uid, if (on) "logging on" else "logging off") { it.copy(logging = on) }
	fun setNotify(uid: Int, on: Boolean) = change(uid, if (on) "notify on" else "notify off") { it.copy(notify = on) }

	fun revoke(uid: Int) {
		scope.launch {
			if (!authenticate()) return@launch
			if (write(Capability.GRANTS, "revoke", uid.toString()) { engine.revokeGrant(uid) }) refresh()
		}
	}

	/** Allow an app that was just refused. */
	fun allowRefused(uid: Int) {
		scope.launch {
			if (!authenticate()) return@launch
			val packages = known.filter { it.uid == uid }.map { it.packageName }
			val grant = Grant(uid, packages, Policy.ALLOW)
			if (write(Capability.GRANTS, "allow", uid.toString(), "after refused attempt") { engine.setGrant(grant) }) {
				refused.update { it.filter { p -> p.first != uid } }
				refresh()
			}
		}
	}

	fun clearRefused() {
		refused.value = emptyList()
		publishRefused()
	}

	companion object {
		const val MAX_REFUSED = 20

		fun factory(
			engine: RootEngine,
			audit: AuditLog,
			apps: InstalledApps,
			clockMillis: () -> Long = System::currentTimeMillis,
			authenticate: suspend () -> Boolean = { true }
		): ViewModelProvider.Factory = viewModelFactory {
			initializer { RootViewModel(engine, audit, apps, clockMillis, authenticate) }
		}
	}
}
