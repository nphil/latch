package net.nateshome.rootmanager.feature.ask

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import net.nateshome.rootmanager.core.data.AppSettings
import java.security.MessageDigest

/** The "confirm with device lock before a grant changes" setting, and the lock prompt itself. */
interface AskAuth {
	/** True when the setting is on. */
	suspend fun required(): Boolean

	/** Asks for the device lock. False when it was cancelled, failed or ran out. */
	suspend fun confirm(title: String): Boolean
}

/**
 * Who owns a uid, beyond the package names: digests of the packages' signing certificates. A uid
 * handed to a different package, or to the same name signed by someone else, changes the list.
 */
fun interface AskSigners {
	fun digests(packages: List<String>): List<String>
}

/**
 * The device PIN, pattern or password through the system confirm screen. The activity in front
 * gives [launch] (an activity-result launcher) while it exists; with none, nothing can be asked and
 * the answer is no. A device with no screen lock has nothing to ask, so that case passes.
 */
internal class DeviceLockAuth(context: Context, private val settings: Flow<AppSettings>) : AskAuth {
	private val keyguard = context.getSystemService(KeyguardManager::class.java)
	private var pending: CompletableDeferred<Boolean>? = null

	@Volatile
	var launch: ((Intent) -> Unit)? = null

	override suspend fun required(): Boolean = settings.first().requireAuthForGrants

	override suspend fun confirm(title: String): Boolean {
		val start = launch ?: return false
		@Suppress("DEPRECATION")
		val intent = keyguard?.createConfirmDeviceCredentialIntent(title, null) ?: return true
		val result = CompletableDeferred<Boolean>().also { pending = it }
		try {
			start(intent)
			return result.await()
		} finally {
			pending = null
		}
	}

	/** The confirm screen closed. */
	fun onResult(confirmed: Boolean) {
		pending?.complete(confirmed)
	}
}

/** Digests of the signing certificates of the packages as this user sees them. */
internal class PackageSigners(private val packageManager: PackageManager) : AskSigners {
	override fun digests(packages: List<String>): List<String> = packages.sorted().flatMap { name ->
		try {
			val info = packageManager.getPackageInfo(name, PackageManager.GET_SIGNING_CERTIFICATES)
			val signers = info.signingInfo?.apkContentsSigners.orEmpty()
			if (signers.isEmpty()) listOf("$name:unsigned") else signers.map { "$name:${sha256(it.toByteArray())}" }.sorted()
		} catch (_: PackageManager.NameNotFoundException) {
			listOf("$name:missing")
		}
	}

	private fun sha256(bytes: ByteArray): String =
		MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
