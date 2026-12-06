package net.nateshome.rootmanager.app

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.collection.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.nateshome.rootmanager.adapter.vector.ModuleDiscovery
import net.nateshome.rootmanager.adapter.vector.ModuleManifest
import net.nateshome.rootmanager.adapter.vector.recommendedScope
import net.nateshome.rootmanager.feature.xposed.XposedHints

/**
 * What the scope picker knows from the packages themselves: a module's own scope list, whether
 * it is fixed, which apps are games, and app icons. Reads the current Android user only.
 * [autoAdd] stays off: that switch belongs to the framework, not to PackageManager.
 */
class PackageXposedHints(private val pm: PackageManager) : XposedHints {
	private val discovery = ModuleDiscovery(pm)
	private val icons = LruCache<String, ImageBitmap>(96)

	private suspend fun manifest(module: String): ModuleManifest? = withContext(Dispatchers.IO) {
		val info = runCatching {
			if (Build.VERSION.SDK_INT >= 33) {
				pm.getApplicationInfo(module, PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong()))
			} else {
				@Suppress("DEPRECATION")
				pm.getApplicationInfo(module, PackageManager.GET_META_DATA)
			}
		}.getOrNull() ?: return@withContext null
		runCatching { discovery.inspect(info) }.getOrNull()
	}

	override suspend fun recommendedScope(module: String): List<String>? =
		manifest(module)?.recommendedScope?.packages?.takeIf { it.isNotEmpty() }

	override suspend fun isStaticScope(module: String): Boolean =
		manifest(module)?.recommendedScope?.let { it.staticScope && !it.isEmpty } ?: false

	override fun isGame(packageName: String): Boolean {
		val info = runCatching {
			if (Build.VERSION.SDK_INT >= 33) {
				pm.getApplicationInfo(packageName, PackageManager.ApplicationInfoFlags.of(0))
			} else {
				@Suppress("DEPRECATION")
				pm.getApplicationInfo(packageName, 0)
			}
		}.getOrNull() ?: return false
		return info.category == ApplicationInfo.CATEGORY_GAME
	}

	override suspend fun icon(packageName: String): ImageBitmap? {
		icons[packageName]?.let { return it }
		return withContext(Dispatchers.IO) {
			runCatching { pm.getApplicationIcon(packageName).toBitmap(96, 96).asImageBitmap() }.getOrNull()
		}?.also { icons.put(packageName, it) }
	}
}
