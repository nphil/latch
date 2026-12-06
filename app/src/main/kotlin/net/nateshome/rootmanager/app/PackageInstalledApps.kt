package net.nateshome.rootmanager.app

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import net.nateshome.rootmanager.core.apps.AppInfo
import net.nateshome.rootmanager.core.apps.InstalledApps
import net.nateshome.rootmanager.core.shell.RootShell

/**
 * Installed apps from PackageManager: labels, uid, system and core flags, install and update
 * times, and every process name a package declares. Other Android users (work profile, second
 * space) are listed through root `pm`; their packages take the label of the same package in the
 * current user when there is one. The list is kept for [ttlMillis] because collecting process
 * names asks PackageManager once per package.
 */
class PackageInstalledApps(
	private val context: Context,
	private val shell: RootShell,
	private val ttlMillis: Long = 30_000,
	private val clockMillis: () -> Long = System::currentTimeMillis
) : InstalledApps {
	private val mutex = Mutex()
	private var cached: List<AppInfo> = emptyList()
	private var cachedAt = Long.MIN_VALUE

	override suspend fun load(): List<AppInfo> = mutex.withLock {
		val now = clockMillis()
		if (cachedAt != Long.MIN_VALUE && now - cachedAt < ttlMillis) return cached
		cached = withContext(Dispatchers.IO) { collect() }
		cachedAt = clockMillis()
		cached
	}

	private suspend fun collect(): List<AppInfo> {
		val pm = context.packageManager
		val own = packages(pm)
		val limit = Semaphore(8)
		val mine = coroutineScope {
			own.map { pkg ->
				async { limit.withPermit { toAppInfo(pm, pkg) } }
			}.awaitAll()
		}
		return mine + otherUsers(mine)
	}

	private fun packages(pm: PackageManager): List<PackageInfo> =
		if (Build.VERSION.SDK_INT >= 33) {
			pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0))
		} else {
			@Suppress("DEPRECATION")
			pm.getInstalledPackages(0)
		}

	private fun toAppInfo(pm: PackageManager, pkg: PackageInfo): AppInfo {
		val app = pkg.applicationInfo ?: return AppInfo(pkg.packageName, pkg.packageName, -1)
		val processes = processesOf(pm, pkg.packageName, app)
		return AppInfo(
			packageName = pkg.packageName,
			label = runCatching { app.loadLabel(pm).toString() }.getOrDefault(pkg.packageName),
			uid = app.uid,
			isSystem = app.flags and ApplicationInfo.FLAG_SYSTEM != 0,
			isCore = app.uid % USER_RANGE < FIRST_APP_ID,
			installTime = pkg.firstInstallTime,
			updateTime = pkg.lastUpdateTime,
			processes = processes
		)
	}

	/** The main process first, then every other process named by a component. */
	private fun processesOf(pm: PackageManager, name: String, app: ApplicationInfo): List<String> {
		val main = app.processName ?: name
		val found = linkedSetOf(main)
		val flags = PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES or
			PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS
		val detailed = runCatching {
			if (Build.VERSION.SDK_INT >= 33) pm.getPackageInfo(name, PackageManager.PackageInfoFlags.of(flags.toLong()))
			else @Suppress("DEPRECATION") pm.getPackageInfo(name, flags)
		}.getOrNull() ?: return found.toList()
		detailed.activities?.forEach { it.processName?.let(found::add) }
		detailed.services?.forEach { it.processName?.let(found::add) }
		detailed.receivers?.forEach { it.processName?.let(found::add) }
		detailed.providers?.forEach { it.processName?.let(found::add) }
		return found.toList()
	}

	private suspend fun otherUsers(mine: List<AppInfo>): List<AppInfo> {
		if (!shell.isRootAvailable()) return emptyList()
		val currentUser = context.applicationInfo.uid / USER_RANGE
		val users = parseUsers(shell.run("pm list users").stdout).filter { it != currentUser }
		if (users.isEmpty()) return emptyList()
		val known = mine.associateBy { it.packageName }
		return users.flatMap { user ->
			val result = shell.run("pm list packages -U --user $user")
			if (!result.isSuccess) return@flatMap emptyList()
			parseUserPackages(result.stdout).map { (pkg, uid) ->
				val base = known[pkg]
				AppInfo(
					packageName = pkg,
					label = base?.label ?: pkg,
					uid = uid,
					isSystem = base?.isSystem ?: false,
					isCore = uid % USER_RANGE < FIRST_APP_ID,
					installTime = base?.installTime ?: 0,
					updateTime = base?.updateTime ?: 0,
					processes = base?.processes ?: listOf(pkg)
				)
			}
		}
	}

	companion object {
		private const val USER_RANGE = 100_000
		private const val FIRST_APP_ID = 10_000
		private val USER_LINE = Regex("UserInfo\\{(\\d+):")
		private val PACKAGE_LINE = Regex("^package:(\\S+)\\s+uid:(\\d+)")

		/** User ids in the output of `pm list users`. */
		fun parseUsers(lines: List<String>): List<Int> = lines.mapNotNull { USER_LINE.find(it)?.groupValues?.get(1)?.toIntOrNull() }

		/** Package name and uid pairs in the output of `pm list packages -U`. */
		fun parseUserPackages(lines: List<String>): List<Pair<String, Int>> = lines.mapNotNull { line ->
			PACKAGE_LINE.find(line.trim())?.let { it.groupValues[1] to (it.groupValues[2].toIntOrNull() ?: return@let null) }
		}
	}
}
