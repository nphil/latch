package net.nateshome.rootmanager.feature.root

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.data.AuditEntry
import net.nateshome.rootmanager.core.data.AuditLog
import net.nateshome.rootmanager.core.engine.Capability
import net.nateshome.rootmanager.core.engine.RootEngine
import net.nateshome.rootmanager.core.engine.supports
import net.nateshome.rootmanager.core.engine.unsupported

/**
 * Base for the Root view models: a scope on [dispatcher], a one-line [message] for the last
 * failure, and [write], the single path every engine write takes (capability check, call, audit).
 */
abstract class OpViewModel internal constructor(
	protected val engine: RootEngine,
	private val audit: AuditLog,
	private val source: String,
	private val clockMillis: () -> Long,
	dispatcher: CoroutineDispatcher
) : ViewModel() {
	protected val scope = CoroutineScope(SupervisorJob() + dispatcher)
	private val _message = MutableStateFlow<String?>(null)

	/** Why the last action failed, or null. */
	val message: StateFlow<String?> = _message.asStateFlow()
	fun consumeMessage() { _message.value = null }

	private val background = mutableSetOf<Job>()

	/** Starts work that runs as long as the view model does (a hot stream); [settle] does not wait for it. */
	protected fun launchBackground(block: suspend CoroutineScope.() -> Unit) {
		background += scope.launch(block = block)
	}

	/** Waits until every started action, including the refresh it triggers, has finished. For tests. */
	internal suspend fun settle() {
		while (true) {
			val pending = scope.coroutineContext.job.children.filter { it !in background }.toList()
			if (pending.isEmpty()) return
			pending.joinAll()
		}
	}

	protected fun report(error: OpError) { _message.value = error.message }
	protected fun now(): Long = clockMillis()

	/** Runs [call] only when the engine has [needs] (null: always); appends one audit entry; returns success. */
	protected suspend fun write(
		needs: Capability?,
		action: String,
		target: String,
		detail: String = "",
		call: suspend () -> Outcome<*>
	): Boolean {
		if (needs != null && !engine.supports(needs)) {
			report(unsupported(needs).error)
			return false
		}
		val result = call()
		audit.append(AuditEntry(clockMillis(), source, action, target, detail, result.isOk))
		(result as? Outcome.Err)?.let { report(it.error) }
		return result.isOk
	}

	override fun onCleared() { scope.cancel() }
}
