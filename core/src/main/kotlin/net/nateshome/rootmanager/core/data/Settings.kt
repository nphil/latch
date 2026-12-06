package net.nateshome.rootmanager.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.File

enum class ThemeMode { SYSTEM, LIGHT, DARK }

enum class UpdateChannel { STABLE, BETA, DEBUG, CUSTOM }

/** All app settings in one value. Engine-side settings (Zygisk, multiuser...) live in the engine, not here. */
data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    /** Material You colours. On by default. */
    val dynamicColor: Boolean = true,
    /** Ask for device credentials before changing grants. */
    val requireAuthForGrants: Boolean = false,
    val updateChannel: UpdateChannel = UpdateChannel.STABLE,
    /** Release feed URL used when [updateChannel] is [UpdateChannel.CUSTOM]. */
    val customChannelUrl: String = "",
    val checkUpdatesInBackground: Boolean = true,
    val dnsOverHttps: Boolean = false,
    /** Absolute folder for saved files; empty means the app's default. */
    val downloadDir: String = "",
    /** Random names for patched images and archives. */
    val randomizeOutputNames: Boolean = false,
    val safetyNoticeDismissed: Boolean = false,
    /** Module ids whose update checks are muted. */
    val ignoredModuleUpdates: Set<String> = emptySet(),
    /** Id of the engine the app uses when more than one is registered; empty means the first. */
    val activeEngineId: String = "",
) {
    /** The Ask window waits this long, then counts as deny. Fixed by design, not a setting. */
    val askTimeoutSeconds: Int get() = ASK_TIMEOUT_SECONDS

    companion object {
        const val ASK_TIMEOUT_SECONDS = 30
    }
}

/** [AppSettings] on a Preferences DataStore. */
class Settings(private val store: DataStore<Preferences>) {
    /** Emits the current settings and every change. */
    val flow: Flow<AppSettings> = store.data.map { read(it) }

    /** Applies [change] to the current settings atomically. */
    suspend fun update(change: (AppSettings) -> AppSettings) {
        store.edit { p ->
            val next = change(read(p))
            p[THEME_MODE] = next.themeMode.name
            p[DYNAMIC_COLOR] = next.dynamicColor
            p[REQUIRE_AUTH] = next.requireAuthForGrants
            p[UPDATE_CHANNEL] = next.updateChannel.name
            p[CUSTOM_CHANNEL_URL] = next.customChannelUrl
            p[BACKGROUND_CHECKS] = next.checkUpdatesInBackground
            p[DOH] = next.dnsOverHttps
            p[DOWNLOAD_DIR] = next.downloadDir
            p[RANDOM_NAMES] = next.randomizeOutputNames
            p[SAFETY_NOTICE] = next.safetyNoticeDismissed
            p[IGNORED_MODULES] = next.ignoredModuleUpdates
            p[ACTIVE_ENGINE] = next.activeEngineId
        }
    }

    private fun read(p: Preferences): AppSettings {
        val d = AppSettings()
        return AppSettings(
            themeMode = p[THEME_MODE].toEnum(d.themeMode),
            dynamicColor = p[DYNAMIC_COLOR] ?: d.dynamicColor,
            requireAuthForGrants = p[REQUIRE_AUTH] ?: d.requireAuthForGrants,
            updateChannel = p[UPDATE_CHANNEL].toEnum(d.updateChannel),
            customChannelUrl = p[CUSTOM_CHANNEL_URL] ?: d.customChannelUrl,
            checkUpdatesInBackground = p[BACKGROUND_CHECKS] ?: d.checkUpdatesInBackground,
            dnsOverHttps = p[DOH] ?: d.dnsOverHttps,
            downloadDir = p[DOWNLOAD_DIR] ?: d.downloadDir,
            randomizeOutputNames = p[RANDOM_NAMES] ?: d.randomizeOutputNames,
            safetyNoticeDismissed = p[SAFETY_NOTICE] ?: d.safetyNoticeDismissed,
            ignoredModuleUpdates = p[IGNORED_MODULES] ?: d.ignoredModuleUpdates,
            activeEngineId = p[ACTIVE_ENGINE] ?: d.activeEngineId,
        )
    }

    companion object {
        /** DataStore in [file]; the app passes a file under its files dir. Keep one instance per file. */
        fun create(file: File, scope: CoroutineScope): Settings =
            Settings(PreferenceDataStoreFactory.create(scope = scope) { file })

        private val THEME_MODE = stringPreferencesKey("theme_mode")
        private val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        private val REQUIRE_AUTH = booleanPreferencesKey("require_auth_for_grants")
        private val UPDATE_CHANNEL = stringPreferencesKey("update_channel")
        private val CUSTOM_CHANNEL_URL = stringPreferencesKey("custom_channel_url")
        private val BACKGROUND_CHECKS = booleanPreferencesKey("background_update_checks")
        private val DOH = booleanPreferencesKey("dns_over_https")
        private val DOWNLOAD_DIR = stringPreferencesKey("download_dir")
        private val RANDOM_NAMES = booleanPreferencesKey("randomize_output_names")
        private val SAFETY_NOTICE = booleanPreferencesKey("safety_notice_dismissed")
        private val IGNORED_MODULES = stringSetPreferencesKey("ignored_module_updates")
        private val ACTIVE_ENGINE = stringPreferencesKey("active_engine_id")

        private inline fun <reified E : Enum<E>> String?.toEnum(default: E): E =
            enumValues<E>().firstOrNull { it.name == this } ?: default
    }
}
