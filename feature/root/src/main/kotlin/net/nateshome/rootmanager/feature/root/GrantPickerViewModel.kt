package net.nateshome.rootmanager.feature.root

import net.nateshome.rootmanager.core.apps.AppInfo
import net.nateshome.rootmanager.core.apps.AppSigners
import net.nateshome.rootmanager.core.apps.InstalledApps
import net.nateshome.rootmanager.core.apps.UidOwner
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.data.AuditLog
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.Grant
import net.nateshome.rootmanager.core.engine.Policy
import net.nateshome.rootmanager.core.engine.RootEngine
import net.nateshome.rootmanager.ui.components.Loadable

data class PickerState(
	val query: String = "",
	val showSystem: Boolean = false,
	/** Apps without a grant that match the search, by name. */
	val apps: List<AppInfo> = emptyList()
)

/**
 * Pick an app to give root. Apps that already have a grant row are left out. Picking names who would
 * get root (every package on the uid, the Android user, the duration); the allow is written only
 * after the owner confirms, the lock is passed, and the uid still belongs to the same app.
 */
class GrantPickerViewModel(
	engine: RootEngine,
	audit: AuditLog,
	private val installed: InstalledApps,
	private val signers: AppSigners,
	clockMillis: () -> Long = System::currentTimeMillis,
	private val authenticate: suspend () -> Boolean = { true },
	dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate
) : OpViewModel(engine, audit, "root", clockMillis, dispatcher) {
	private val _state = MutableStateFlow<Loadable<PickerState>>(Loadable.Loading)
	val state: StateFlow<Loadable<PickerState>> = _state.asStateFlow()

	private var all: List<AppInfo> = emptyList()
	private var query = ""
	private var showSystem = false

	init { refresh() }

	fun refresh() {
		scope.launch {
			val granted = engine.grants().getOrNull()?.map { it.uid }?.toSet().orEmpty()
			all = installed.load().filter { it.uid !in granted }
			publish()
		}
	}

	fun setQuery(q: String) { query = q; publish() }
	fun setShowSystem(on: Boolean) { showSystem = on; publish() }

	private fun publish() {
		_state.value = Loadable.Ready(
			PickerState(
				query, showSystem,
				all.filter { (showSystem || !it.isSystem) && it.matches(query) }.sortedBy { it.label.lowercase() }
			)
		)
	}

	private val _confirm = MutableStateFlow<GrantConfirm?>(null)

	/** The allow waiting for the owner's OK, or null. */
	val confirm: StateFlow<GrantConfirm?> = _confirm.asStateFlow()

	/** Look up who owns [app]'s uid right now and ask the owner to confirm giving it root. */
	fun pick(app: AppInfo) {
		scope.launch {
			val owner = UidOwner.resolve(app.uid, installed, signers)
			if (owner == null) report(OpError.Failed("That app is not installed any more")) else _confirm.value = GrantConfirm(owner)
		}
	}

	fun cancel() { _confirm.value = null }

	/** The owner confirmed the shown allow: lock, then the uid's owner again, then the write. [onDone] runs once stored. */
	fun confirmGrant(onDone: () -> Unit = {}) {
		val pending = _confirm.value ?: return
		_confirm.value = null
		val uid = pending.owner.uid
		scope.launch {
			if (!authenticate()) return@launch
			if (!pending.owner.sameAs(UidOwner.resolve(uid, installed, signers))) {
				report(OpError.Failed("The app behind this uid changed. Nothing was allowed."))
				return@launch
			}
			val until = if (pending.expirySeconds == Expiry.FOREVER) 0 else now() / 1000 + pending.expirySeconds
			val detail = "${pending.owner.packageText}; user ${pending.owner.userId}"
			val ok = write(Capability.GRANTS, "grant", uid.toString(), detail) {
				engine.setGrant(Grant(uid, pending.owner.packages, Policy.ALLOW, until))
			}
			if (ok) {
				all = all.filter { it.uid != uid }
				publish()
				onDone()
			}
		}
	}

	companion object {
		fun factory(
			engine: RootEngine,
			audit: AuditLog,
			installed: InstalledApps,
			signers: AppSigners,
			clockMillis: () -> Long = System::currentTimeMillis,
			authenticate: suspend () -> Boolean = { true }
		): ViewModelProvider.Factory = viewModelFactory {
			initializer { GrantPickerViewModel(engine, audit, installed, signers, clockMillis, authenticate) }
		}
	}
}
