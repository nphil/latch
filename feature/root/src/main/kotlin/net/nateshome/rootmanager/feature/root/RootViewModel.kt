package net.nateshome.rootmanager.feature.root

import net.nateshome.rootmanager.core.apps.AdbShell
import net.nateshome.rootmanager.core.apps.AppInfo
import net.nateshome.rootmanager.core.apps.AppSigners
import net.nateshome.rootmanager.core.apps.InstalledApps
import net.nateshome.rootmanager.core.apps.UidOwner
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.data.AuditLog
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.Grant
import net.nateshome.rootmanager.core.engine.Policy
import net.nateshome.rootmanager.core.engine.RootEngine
import net.nateshome.rootmanager.core.engine.supports
import net.nateshome.rootmanager.ui.components.Loadable

/** One app (or uid) in the Root list. [label] is the app name, or its package when the app is unknown. */
@Serializable
data class RootRow(val grant: Grant, val label: String) {
	val uid: Int get() = grant.uid
	val packageName: String get() = grant.packages.firstOrNull().orEmpty()
}

/**
 * The last Root list read from the engine, kept by the app so the next start opens on it and refreshes in place.
 * [at] is when it was read (epoch milliseconds).
 */
@Serializable
data class RootSnapshot(val rows: List<RootRow>, val lastUsed: Map<Int, Long> = emptyMap(), val at: Long)

data class RefusedRow(val uid: Int, val label: String, val timeMillis: Long)

/** Everything the Root list and detail show. [nowSeconds] drives the remaining-time labels. */
data class RootData(
	val rows: List<RootRow>,
	val refused: List<RefusedRow> = emptyList(),
	val capabilities: Set<Capability> = Capability.entries.toSet(),
	val nowSeconds: Long = 0,
	/** Newest recorded allowed use per uid, in epoch milliseconds. Empty when no history exists. */
	val lastUsed: Map<Int, Long> = emptyMap(),
	/** Uids whose "Notify when it uses root" switch is off (it is on by default). */
	val noticeOff: Set<Int> = emptySet()
)

/** Expiry choices offered on a grant, in seconds. 0 = no expiry. */
object Expiry {
	const val FOREVER = 0L
	const val TEN_MINUTES = 600L
	const val ONE_HOUR = 3600L
	const val ONE_DAY = 86_400L
	val choices = listOf(FOREVER, TEN_MINUTES, ONE_HOUR, ONE_DAY)
}

/** [Policy.RESTRICT] is less than [Policy.ALLOW]; denied and asking-again rows grant nothing. */
private fun Policy.rank(): Int = when (this) {
	Policy.ALLOW -> 2
	Policy.RESTRICT -> 1
	else -> 0
}

/** Seconds a row stays usable, with "no expiry" as the longest. */
private fun Grant.expiryRank(): Long = if (until == 0L) Long.MAX_VALUE else until

/**
 * True when [next] gives [old]'s app more than it has: a stronger policy (denied to restricted or
 * allowed, restricted to allowed), or the same access for longer (a later expiry, or none).
 * Anything else only takes access away or leaves it alone.
 */
internal fun isPrivilegeIncrease(old: Grant, next: Grant): Boolean =
	next.policy.rank() > old.policy.rank() || (next.isAllowed && next.expiryRank() > old.expiryRank())

/** An allow waiting for the owner's OK: exactly who would get root, and for how long. */
data class GrantConfirm(val owner: UidOwner, val expirySeconds: Long = Expiry.FOREVER) {
	val durationText: String get() = if (expirySeconds == Expiry.FOREVER) "Until you revoke it" else formatRemaining(expirySeconds)
}

/**
 * Root access list: who may use root, for how long, and the refused attempts.
 * [authenticate] runs before access grows: allowing, lifting a restriction, a longer expiry (the
 * app backs it with the device lock). Taking access away needs no confirmation. Every edit is a
 * compare-and-set against the row the screen showed, so a stale screen cannot undo a revoke.
 * A new allow (from the refused list) names its owner first and checks the uid still belongs to
 * the same app, signed the same way, right before it writes.
 */
class RootViewModel(
	engine: RootEngine,
	audit: AuditLog,
	private val apps: InstalledApps,
	private val signers: AppSigners,
	clockMillis: () -> Long = System::currentTimeMillis,
	private val authenticate: suspend () -> Boolean = { true },
	dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
	/** The uids whose root-use notice is off, and how to change one. Stored by the app, not the engine. */
	private val noticeOff: Flow<Set<Int>> = emptyFlow(),
	private val setNotice: suspend (uid: Int, on: Boolean) -> Unit = { _, _ -> },
	/** The list as last read, shown at once (no loading screen) until the first fresh read replaces it. */
	initial: RootSnapshot? = null,
	/** Called with every successful read, for the app to keep. */
	private val onSnapshot: (RootSnapshot) -> Unit = {}
) : OpViewModel(engine, audit, "root", clockMillis, dispatcher) {
	private val _state = MutableStateFlow<Loadable<RootData>>(
		if (initial == null) Loadable.Loading else Loadable.Ready(
			RootData(initial.rows, capabilities = engine.capabilities, nowSeconds = clockMillis() / 1000, lastUsed = initial.lastUsed)
		)
	)
	/** When the list on screen was read from the engine; 0 before the first read of this kind. */
	private var shownAt = initial?.at ?: 0L
	val state: StateFlow<Loadable<RootData>> = _state.asStateFlow()

	private var known: List<AppInfo> = emptyList()
	private var latestOff: Set<Int> = emptySet()
	private val refused = MutableStateFlow<List<Pair<Int, Long>>>(emptyList())

	init {
		refresh()
		launchBackground {
			noticeOff.collect { off ->
				(_state.value as? Loadable.Ready)?.let { _state.value = it.copy(value = it.value.copy(noticeOff = off)) }
				latestOff = off
			}
		}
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
			// The app list, the use history and the grants are independent reads.
			val (listing, used, grants) = coroutineScope {
				val listing = async { apps.load() }
				val history = async { lastUsed() }
				Triple(listing, history, engine.grants())
			}.let { Triple(it.first.await(), it.second.await(), it.third) }
			known = listing
			when (val r = grants) {
				is net.nateshome.rootmanager.core.Outcome.Ok -> {
					val data = build(r.value, used)
					_state.value = Loadable.Ready(data)
					shownAt = now()
					onSnapshot(RootSnapshot(data.rows, used, shownAt))
				}
				// A list that was read before stays, marked old: it is never shown as current.
				is net.nateshome.rootmanager.core.Outcome.Err -> _state.value = (_state.value as? Loadable.Ready)
					?.copy(staleAge = formatAgo((now() - shownAt).coerceAtLeast(0) / 1000))
					?: Loadable.Error(r.error.message)
			}
		}
	}

	private fun labelFor(uid: Int, packages: List<String> = emptyList()): String =
		AdbShell.labelOf(uid)
			?: known.firstOrNull { it.uid == uid }?.label
			?: packages.firstNotNullOfOrNull { p -> known.firstOrNull { it.packageName == p }?.label }
			?: packages.firstOrNull() ?: "uid $uid"

	/** Newest allowed request per uid from the recorded history; any read problem just means no times. */
	private suspend fun lastUsed(): Map<Int, Long> {
		if (!engine.supports(Capability.SU_LOG)) return emptyMap()
		val log = (engine.suLog() as? net.nateshome.rootmanager.core.Outcome.Ok)?.value ?: return emptyMap()
		val out = HashMap<Int, Long>()
		for (e in log) if (e.action == net.nateshome.rootmanager.core.engine.SuAction.ALLOW) out.merge(e.fromUid, e.timeMillis, ::maxOf)
		return out
	}

	private fun build(grants: List<Grant>, used: Map<Int, Long> = emptyMap()) = RootData(
		rows = grants.filter { it.policy != Policy.QUERY }.map { RootRow(it, labelFor(it.uid, it.packages)) }
			.sortedWith(compareByDescending<RootRow> { it.grant.isAllowed }.thenBy { it.label.lowercase() }),
		refused = refusedRows(),
		capabilities = engine.capabilities,
		nowSeconds = now() / 1000,
		lastUsed = used,
		noticeOff = latestOff
	)

	private fun refusedRows() = refused.value.map { (uid, t) -> RefusedRow(uid, labelFor(uid), t) }

	private fun publishRefused() {
		(_state.value as? Loadable.Ready)?.let { _state.value = it.copy(value = it.value.copy(refused = refusedRows())) }
	}

	private fun grantOf(uid: Int): Grant? =
		((_state.value as? Loadable.Ready)?.value?.rows)?.firstOrNull { it.uid == uid }?.grant

	/**
	 * Edits one row to the result of [edit], against the row as shown. Asks for the device lock first
	 * when the edit gives more access than the row has. The list reloads either way, so a row that
	 * changed underneath shows its real state.
	 */
	private fun change(uid: Int, action: String, detail: String = "", needs: Capability = Capability.GRANTS, edit: (Grant) -> Grant) {
		val current = grantOf(uid) ?: return
		scope.launch {
			val next = edit(current)
			if (isPrivilegeIncrease(current, next) && engine.supports(needs) && !authenticate()) return@launch
			// Expiry counts from the moment the lock is passed.
			write(needs, action, uid.toString(), detail) { engine.updateGrant(current, edit(current)) }
			refresh()
		}
	}

	/** Allow (keeping a restriction and expiry already set) or deny the app. */
	fun setAllowed(uid: Int, allowed: Boolean) {
		val current = grantOf(uid) ?: return
		scope.launch {
			if (allowed && !authenticate()) return@launch
			val policy = if (allowed) Policy.ALLOW else Policy.DENY
			val next = current.copy(policy = policy, until = if (allowed) current.until else 0)
			write(Capability.GRANTS, if (allowed) "allow" else "deny", uid.toString()) { engine.updateGrant(current, next) }
			refresh()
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
	fun setUseNotice(uid: Int, on: Boolean) {
		scope.launch { setNotice(uid, on) }
	}

	fun revoke(uid: Int) {
		scope.launch {
			if (!authenticate()) return@launch
			if (write(Capability.GRANTS, "revoke", uid.toString()) { engine.revokeGrant(uid) }) refresh()
		}
	}

	private val _confirm = MutableStateFlow<GrantConfirm?>(null)

	/** The allow waiting for the owner's OK, or null. */
	val confirm: StateFlow<GrantConfirm?> = _confirm.asStateFlow()

	/** Start allowing an app that was just refused: looks up who owns [uid] now and asks the owner to confirm. */
	fun requestAllowRefused(uid: Int) {
		scope.launch {
			val owner = UidOwner.resolve(uid, apps, signers)
			if (owner == null) report(OpError.Failed("That app is not installed any more")) else _confirm.value = GrantConfirm(owner)
		}
	}

	fun cancelConfirm() { _confirm.value = null }

	/** The owner confirmed the shown allow: lock, then the uid's owner again, then the write. */
	fun confirmAllow() {
		val pending = _confirm.value ?: return
		_confirm.value = null
		val uid = pending.owner.uid
		scope.launch {
			if (!authenticate()) return@launch
			val now = UidOwner.resolve(uid, apps, signers)
			if (!pending.owner.sameAs(now)) {
				report(OpError.Failed("The app behind this uid changed. Nothing was allowed."))
				return@launch
			}
			val until = if (pending.expirySeconds == Expiry.FOREVER) 0 else now() / 1000 + pending.expirySeconds
			val grant = Grant(uid, pending.owner.packages, Policy.ALLOW, until)
			val detail = "after refused attempt; ${pending.owner.packageText}; user ${pending.owner.userId}"
			if (write(Capability.GRANTS, "allow", uid.toString(), detail) { engine.setGrant(grant) }) {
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
			signers: AppSigners,
			clockMillis: () -> Long = System::currentTimeMillis,
			authenticate: suspend () -> Boolean = { true },
			noticeOff: Flow<Set<Int>> = emptyFlow(),
			setNotice: suspend (uid: Int, on: Boolean) -> Unit = { _, _ -> },
			initial: RootSnapshot? = null,
			onSnapshot: (RootSnapshot) -> Unit = {}
		): ViewModelProvider.Factory = viewModelFactory {
			initializer { RootViewModel(engine, audit, apps, signers, clockMillis, authenticate, noticeOff = noticeOff, setNotice = setNotice, initial = initial, onSnapshot = onSnapshot) }
		}
	}
}
