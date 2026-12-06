package net.nateshome.rootmanager.feature.discover

import android.content.Context
import android.content.pm.PackageManager
import java.io.File
import java.security.MessageDigest

/** Who an APK says it is, as read by the system's package parser: package, version and signing certificates. */
data class ApkIdentity(
	val packageName: String,
	val versionName: String,
	val versionCode: Long,
	/** Lower-case hex SHA-256 of each signing certificate. Empty when the APK is not validly signed. */
	val signerSha256: Set<String>
)

/** Reads an APK file's [ApkIdentity] without installing it; null when it cannot be read. */
fun interface ApkInspector {
	fun inspect(file: File): ApkIdentity?

	companion object {
		/** Reads nothing, so nothing can be verified and no catalogue APK is installed. */
		val Unavailable = ApkInspector { null }
	}
}

/** The system's own parser (`PackageManager.getPackageArchiveInfo`), which also checks the APK's signature blocks. */
class PackageManagerApkInspector(private val context: Context) : ApkInspector {
	@Suppress("DEPRECATION")
	override fun inspect(file: File): ApkIdentity? {
		val info = try {
			context.packageManager.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES)
		} catch (e: Exception) {
			null
		} ?: return null
		val signers = info.signingInfo?.apkContentsSigners ?: return null
		val digest = MessageDigest.getInstance("SHA-256")
		return ApkIdentity(
			packageName = info.packageName.orEmpty(),
			versionName = info.versionName.orEmpty(),
			versionCode = info.longVersionCode,
			signerSha256 = signers.map { cert -> digest.digest(cert.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet()
		)
	}
}

/** What the Xposed catalogue promised and what the downloaded APK really is. */
object XposedApkCheck {
	/** Why [identity] is not the APK the user selected ([entry], its [release]); null when it is. */
	fun verify(entry: XModuleEntry, release: XRelease?, identity: ApkIdentity?): String? {
		if (identity == null) return "Could not read the downloaded APK, so it was not installed"
		if (identity.packageName != entry.name) {
			return "The download is a different app (${identity.packageName.ifBlank { "unknown" }}, not ${entry.name}); it was not installed"
		}
		if (identity.signerSha256.isEmpty()) return "The downloaded APK has no valid signature; it was not installed"
		if (!versionMatches(release, identity)) {
			return "The download is version ${identity.versionName.ifBlank { "unknown" }}, not the selected ${release?.name ?: release?.tagName ?: entry.version}; it was not installed"
		}
		return null
	}

	/** The APK's version name or code appears as a whole token in the release's name or tag. */
	fun versionMatches(release: XRelease?, identity: ApkIdentity): Boolean {
		val labels = listOfNotNull(release?.name, release?.tagName).map { it.trim().lowercase().removePrefix("v") }
		val wanted = listOf(identity.versionName.trim().lowercase().removePrefix("v"), identity.versionCode.toString()).filter { it.isNotEmpty() }
		return wanted.any { w ->
			val token = Regex("(^|[^0-9a-z.])" + Regex.escape(w) + "($|[^0-9a-z.])")
			labels.any { token.containsMatchIn(it) || it.removePrefix("v").let { bare -> token.containsMatchIn(bare) } }
		}
	}

	/** Words for the audit trail: the identity that was verified. */
	fun describe(identity: ApkIdentity, sha256: String): String =
		"package ${identity.packageName} version ${identity.versionName} (${identity.versionCode}) signer ${identity.signerSha256.sorted().joinToString(",")} apk sha256 $sha256"
}
