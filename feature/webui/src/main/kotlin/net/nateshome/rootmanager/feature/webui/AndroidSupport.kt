/*
 * Package, icon, colour and shortcut helpers that need an Android context.
 *
 * Derived from the KernelSU manager's WebViewHelper.kt, MonetColorsProvider.kt and
 * Shortcut.kt (https://github.com/tiann/KernelSU), Copyright (C) KernelSU contributors,
 * licensed GPL-3.0. Adapted for this app.
 */
package net.nateshome.rootmanager.feature.webui

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ShortcutManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.graphics.drawable.toBitmap
import net.nateshome.rootmanager.core.shell.Quote
import java.io.ByteArrayOutputStream

object PackageLoader {
    @Suppress("DEPRECATION")
    fun load(context: Context): List<PackageEntry> {
        val pm = context.packageManager
        val packages = try {
            if (Build.VERSION.SDK_INT >= 33) pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0))
            else pm.getInstalledPackages(0)
        } catch (_: Exception) {
            return emptyList()
        }
        return packages.map { info ->
            val app = info.applicationInfo
            PackageEntry(
                packageName = info.packageName,
                versionName = info.versionName.orEmpty(),
                versionCode = PackageInfoCompat.getLongVersionCode(info),
                label = app?.let { runCatching { it.loadLabel(pm).toString() }.getOrNull() } ?: info.packageName,
                isSystem = app?.let { (it.flags and ApplicationInfo.FLAG_SYSTEM) != 0 },
                uid = app?.uid,
            )
        }
    }
}

object AppIcons {
    /** PNG of the launcher icon of [packageName], or null when it is not installed or is not a valid name. */
    fun png(context: Context, packageName: String, size: Int = 512): ByteArray? {
        if (!Quote.isValidPackageName(packageName)) return null
        return try {
            val drawable = context.packageManager.getApplicationIcon(packageName)
            val out = ByteArrayOutputStream()
            drawable.toBitmap(size, size).compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        } catch (_: Exception) {
            null
        }
    }
}

/** Material You colours of the device as CSS variables (`/internal/colors.css`); empty before Android 12. */
object MonetCss {
    fun build(colors: Map<String, String>): String = buildString {
        append(":root {\n")
        for ((name, value) in colors) append("  --").append(name).append(": ").append(value).append(";\n")
        append("}")
    }

    fun forContext(context: Context): String {
        if (Build.VERSION.SDK_INT < 31) return ""
        val dark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        fun c(id: Int): String = "#%06x".format(context.getColor(id) and 0xffffff)
        val primary = if (dark) android.R.color.system_accent1_200 else android.R.color.system_accent1_600
        val onPrimary = if (dark) android.R.color.system_accent1_800 else android.R.color.system_accent1_0
        val primaryContainer = if (dark) android.R.color.system_accent1_700 else android.R.color.system_accent1_100
        val onPrimaryContainer = if (dark) android.R.color.system_accent1_100 else android.R.color.system_accent1_900
        val secondary = if (dark) android.R.color.system_accent2_200 else android.R.color.system_accent2_600
        val secondaryContainer = if (dark) android.R.color.system_accent2_700 else android.R.color.system_accent2_100
        val onSecondaryContainer = if (dark) android.R.color.system_accent2_100 else android.R.color.system_accent2_900
        val tertiary = if (dark) android.R.color.system_accent3_200 else android.R.color.system_accent3_600
        val background = if (dark) android.R.color.system_neutral1_900 else android.R.color.system_neutral1_10
        val onBackground = if (dark) android.R.color.system_neutral1_100 else android.R.color.system_neutral1_900
        val surfaceVariant = if (dark) android.R.color.system_neutral2_700 else android.R.color.system_neutral2_100
        val onSurfaceVariant = if (dark) android.R.color.system_neutral2_200 else android.R.color.system_neutral2_700
        val outline = if (dark) android.R.color.system_neutral2_400 else android.R.color.system_neutral2_500
        return build(
            linkedMapOf(
                "primary" to c(primary),
                "onPrimary" to c(onPrimary),
                "primaryContainer" to c(primaryContainer),
                "onPrimaryContainer" to c(onPrimaryContainer),
                "secondary" to c(secondary),
                "secondaryContainer" to c(secondaryContainer),
                "onSecondaryContainer" to c(onSecondaryContainer),
                "tertiary" to c(tertiary),
                "background" to c(background),
                "onBackground" to c(onBackground),
                "surface" to c(background),
                "onSurface" to c(onBackground),
                "surfaceVariant" to c(surfaceVariant),
                "onSurfaceVariant" to c(onSurfaceVariant),
                "outline" to c(outline),
            ),
        )
    }
}

/** Home-screen shortcut that opens one module's page. */
object WebUiShortcuts {
    private fun idFor(moduleId: String) = "webui-${Quote.moduleId(moduleId)}"

    fun hasShortcut(context: Context, moduleId: String): Boolean {
        val manager = context.getSystemService(ShortcutManager::class.java) ?: return false
        return manager.pinnedShortcuts.any { it.id == idFor(moduleId) }
    }

    /** True when the launcher accepted the request (it may still ask the user to confirm). */
    fun create(context: Context, moduleId: String, label: String): Boolean {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) return false
        val info = ShortcutInfoCompat.Builder(context, idFor(moduleId))
            .setShortLabel(label.ifBlank { moduleId }.take(30))
            .setLongLabel(label.ifBlank { moduleId })
            .setIcon(IconCompat.createWithResource(context, context.applicationInfo.icon))
            .setIntent(WebUi.intent(context, moduleId))
            .build()
        return ShortcutManagerCompat.requestPinShortcut(context, info, null)
    }
}
