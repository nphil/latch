package net.nateshome.rootmanager.feature.xposed

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.nateshome.rootmanager.core.Outcome
import net.nateshome.rootmanager.core.apps.InstalledApps
import net.nateshome.rootmanager.core.data.AuditEntry
import net.nateshome.rootmanager.core.data.AuditLog
import net.nateshome.rootmanager.core.xposed.XposedFramework

/** What the app does when the Xposed screens ask. [onSoftReboot] null hides the "soft reboot" action. */
data class XposedCallbacks(
	val onSoftReboot: (() -> Unit)? = null,
)

/**
 * Facts about modules and apps that only the app side can read (manifest meta-data, package
 * categories, icons, a stored switch). Every default says "not known", and each screen hides what
 * is not known, so a bare `XposedHints` is a valid choice.
 */
interface XposedHints {
	/** Packages the module asks to be scoped to (its manifest list); null when it names none. */
	suspend fun recommendedScope(module: String): List<String>? = null

	/** The module fixes its scope to [recommendedScope]; nothing else may be added. */
	suspend fun isStaticScope(module: String): Boolean = false

	fun isGame(packageName: String): Boolean = false

	/** Whether new installs are added to the module's scope; null when this cannot be done. */
	suspend fun autoAdd(module: String): Boolean? = null
	suspend fun setAutoAdd(module: String, enabled: Boolean): Outcome<Unit> = Outcome.unit

	suspend fun icon(packageName: String): ImageBitmap? = null
}

/** What the Xposed destination needs from the app. */
class XposedEnvironment(
	val framework: XposedFramework,
	val apps: InstalledApps,
	val audit: AuditLog,
	val callbacks: XposedCallbacks = XposedCallbacks(),
	val hints: XposedHints = object : XposedHints {},
	val clockMillis: () -> Long = System::currentTimeMillis,
) {
	private val _rebootPending = MutableStateFlow(false)

	/** True once a module or scope write needs a soft reboot to take effect. */
	val rebootPending: StateFlow<Boolean> = _rebootPending.asStateFlow()

	fun markChanged() { _rebootPending.value = true }

	/** Runs the soft-reboot callback and clears the pending flag. */
	fun softReboot() {
		callbacks.onSoftReboot?.invoke()
		_rebootPending.value = false
	}

	/** Appends one write to the audit log (source `xposed`). */
	suspend fun record(action: String, target: String, result: Outcome<*>, detail: String = "") {
		val err = result.errorOrNull()?.message
		audit.append(AuditEntry(clockMillis(), SOURCE, action, target, err ?: detail, ok = result.isOk))
	}

	companion object {
		const val SOURCE = "xposed"
	}
}
