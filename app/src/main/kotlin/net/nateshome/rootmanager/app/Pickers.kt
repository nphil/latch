package net.nateshome.rootmanager.app

import android.Manifest
import android.app.KeyguardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import android.widget.Toast
import net.nateshome.rootmanager.core.io.PickLimits
import net.nateshome.rootmanager.core.io.copyToFileLimited
import net.nateshome.rootmanager.core.io.readBytesLimited
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume

/**
 * Everything that needs the activity to ask the system for something: the file picker, "save
 * as", the notification permission and the device-credential prompt. The launchers are
 * registered when the activity is created (before it starts), and a request still open when the
 * activity goes away ends with "nothing chosen".
 */
class Pickers(private val activity: FragmentActivity) {
	private var openRequest: CompletableDeferred<Uri?>? = null
	private var textRequest: CompletableDeferred<Uri?>? = null
	private var jsonRequest: CompletableDeferred<Uri?>? = null
	private var folderRequest: CompletableDeferred<Uri?>? = null
	private var permissionRequest: CompletableDeferred<Boolean>? = null
	private var credentialRequest: CompletableDeferred<Boolean>? = null

	private val open = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { openRequest?.complete(it) }
	private val saveText = activity.registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { textRequest?.complete(it) }
	private val saveJson = activity.registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { jsonRequest?.complete(it) }
	private val folder = activity.registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { folderRequest?.complete(it) }
	private val permission = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { permissionRequest?.complete(it) }
	private val credential = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
		credentialRequest?.complete(it.resultCode == FragmentActivity.RESULT_OK)
	}

	init {
		activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
			override fun onDestroy(owner: LifecycleOwner) {
				openRequest?.complete(null)
				textRequest?.complete(null)
				jsonRequest?.complete(null)
				folderRequest?.complete(null)
				permissionRequest?.complete(false)
				credentialRequest?.complete(false)
			}
		})
	}

	/** Lets the user choose a file and returns a readable copy of it in the cache, or null when nothing was chosen. */
	suspend fun pickImage(): String? {
		val uri = chooseFile() ?: return null
		return withContext(Dispatchers.IO) {
			val dir = File(activity.cacheDir, "picked").apply { deleteRecursively(); mkdirs() }
			val out = File(dir, "image.img")
			val input = activity.contentResolver.openInputStream(uri) ?: return@withContext null
			try {
				input.use { it.copyToFileLimited(out, PickLimits.IMAGE) }
				out.absolutePath
			} catch (e: IOException) {
				out.delete()
				tell(e.message ?: "The file could not be read")
				null
			}
		}
	}

	/** Lets the user choose a folder to write into; the grant is kept across restarts. Null when nothing was chosen. */
	suspend fun pickFolder(): Uri? {
		val uri = withContext(Dispatchers.Main) {
			val request = CompletableDeferred<Uri?>().also { folderRequest = it }
			folder.launch(null)
			request.await()
		} ?: return null
		val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
		return if (runCatching { activity.contentResolver.takePersistableUriPermission(uri, flags) }.isSuccess) uri else null
	}

	/** The text of a file the user chooses, or null. */
	suspend fun readText(): String? {
		val uri = chooseFile() ?: return null
		return withContext(Dispatchers.IO) {
			try {
				activity.contentResolver.openInputStream(uri)?.use { it.readBytesLimited(PickLimits.BACKUP).decodeToString() }
			} catch (e: IOException) {
				tell(e.message ?: "The file could not be read")
				null
			}
		}
	}

	private suspend fun tell(message: String) = withContext(Dispatchers.Main) { Toast.makeText(activity, message, Toast.LENGTH_LONG).show() }

	private suspend fun chooseFile(): Uri? = withContext(Dispatchers.Main) {
		val request = CompletableDeferred<Uri?>().also { openRequest = it }
		open.launch(arrayOf("*/*"))
		request.await()
	}

	/** Asks for a place to save [text] as [name]. Returns whether it was written. */
	suspend fun save(name: String, text: String, json: Boolean = false): Boolean {
		val uri = withContext(Dispatchers.Main) {
			val request = CompletableDeferred<Uri?>()
			if (json) {
				jsonRequest = request
				saveJson.launch(name)
			} else {
				textRequest = request
				saveText.launch(name)
			}
			request.await()
		} ?: return false
		return withContext(Dispatchers.IO) {
			runCatching { activity.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) } != null }.getOrDefault(false)
		}
	}

	/** The Android notification permission prompt (Android 13+). True when allowed afterwards. */
	suspend fun requestNotifications(): Boolean {
		if (Build.VERSION.SDK_INT < 33) return true
		return withContext(Dispatchers.Main) {
			val request = CompletableDeferred<Boolean>().also { permissionRequest = it }
			permission.launch(Manifest.permission.POST_NOTIFICATIONS)
			request.await()
		}
	}

	/**
	 * Fingerprint, face or the device's PIN/pattern. A device with no screen lock has nothing to
	 * ask, so that case passes; a locked device whose prompt cannot be built fails closed.
	 */
	suspend fun authenticate(title: String): Boolean = withContext(Dispatchers.Main) {
		val allowed = BIOMETRIC_WEAK or DEVICE_CREDENTIAL
		val keyguard = activity.getSystemService(KeyguardManager::class.java)
		when {
			BiometricManager.from(activity).canAuthenticate(allowed) == BiometricManager.BIOMETRIC_SUCCESS -> prompt(title, allowed)
			keyguard.isDeviceSecure -> confirmCredential(keyguard, title)
			else -> true
		}
	}

	private suspend fun prompt(title: String, allowed: Int): Boolean = suspendCancellableCoroutine { cont ->
		val callback = object : BiometricPrompt.AuthenticationCallback() {
			override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
				if (cont.isActive) cont.resume(true)
			}

			override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
				if (cont.isActive) cont.resume(false)
			}
		}
		val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), callback)
		prompt.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle(title).setAllowedAuthenticators(allowed).build())
		cont.invokeOnCancellation { prompt.cancelAuthentication() }
	}

	private suspend fun confirmCredential(keyguard: KeyguardManager, title: String): Boolean {
		@Suppress("DEPRECATION")
		val intent: Intent = keyguard.createConfirmDeviceCredentialIntent(title, null) ?: return false
		val request = CompletableDeferred<Boolean>().also { credentialRequest = it }
		credential.launch(intent)
		return request.await()
	}
}
