package net.nateshome.rootmanager.feature.engines

import android.content.Context
import android.content.pm.PackageManager
import java.io.File
import java.security.MessageDigest

/**
 * Reads an APK's signing certificates with the system's own package parser
 * (`PackageManager.getPackageArchiveInfo` with signing info), which also checks the APK's
 * signature blocks. Nothing is installed.
 */
class PackageManagerApkSigners(private val context: Context) : ApkSigners {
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
			signerSha256 = signers.map { ReleaseDownloader.hex(digest.digest(it.toByteArray())) }.toSet()
		)
	}
}
