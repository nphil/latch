package net.nateshome.rootmanager.app.setup

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat

/** [DeviceFacts] read from the running device. */
class AndroidDeviceFacts(private val context: Context) : DeviceFacts {
	override val packageName: String get() = context.packageName

	override val isHyperOs: Boolean
		get() = Build.MANUFACTURER.equals("xiaomi", ignoreCase = true) || Build.BRAND.equals("redmi", ignoreCase = true) ||
			Build.BRAND.equals("poco", ignoreCase = true)

	override fun notificationsAllowed(): Boolean =
		Build.VERSION.SDK_INT < 33 ||
			ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

	override fun canDrawOverlays(): Boolean = Settings.canDrawOverlays(context)

	override fun ignoresBatteryOptimizations(): Boolean =
		context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
}

/** The system page for a check, for when the one-tap fix does not work. Falls back to this app's details page. */
object SetupLinks {
	fun intent(context: Context, id: CheckId): Intent {
		val pkg = context.packageName
		val candidates = when (id) {
			CheckId.AUTOSTART -> listOf(
				Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")),
				Intent("miui.intent.action.APP_PERM_EDITOR").setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity").putExtra("extra_pkgname", pkg)
			)
			CheckId.POPUP -> listOf(
				Intent("miui.intent.action.APP_PERM_EDITOR").setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity").putExtra("extra_pkgname", pkg)
			)
			CheckId.OVERLAY -> listOf(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$pkg")))
			CheckId.BATTERY -> listOf(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
			CheckId.NOTIFICATIONS -> listOf(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg))
			else -> emptyList()
		}
		val found = candidates.firstOrNull { it.resolveActivity(context.packageManager) != null }
		return (found ?: Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
	}
}
