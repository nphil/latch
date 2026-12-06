package net.nateshome.rootmanager.core.xposed

import kotlinx.serialization.Serializable

/** What an [XposedFramework] can do. */
enum class FrameworkCapability {
    MODULES,
    SCOPE,

    /** The framework itself can be a scope target (`system`). */
    SCOPE_SYSTEM_TARGET,
    LOG_READ,
    LOG_FOLLOW,
    LOG_ROTATE,
    VERBOSE_LOG,
    STATUS_NOTIFICATION,
    DB_BACKUP,
    DB_RESET,
}

/** `vector status`. Not installed or not running is `OpError.NotInstalled`, not a status. */
@Serializable
data class FrameworkStatus(
    val version: String,
    val versionCode: Int,
    val apiVersion: Int,
    val enabledModules: Int,
    val statusNotification: Boolean,
)

/** An Xposed module app. [uid] is the module app's uid. */
@Serializable
data class XModule(
    val packageName: String,
    val uid: Int,
    val enabled: Boolean,
)

/** One app a module hooks. The framework itself is [FRAMEWORK]. */
@Serializable
data class ScopeEntry(
    val packageName: String,
    val userId: Int = 0,
) {
    val isFramework: Boolean get() = packageName == FRAMEWORK_PACKAGE

    /** The `pkg/user` form the CLI takes as a target. */
    val target: String get() = "$packageName/$userId"

    companion object {
        const val FRAMEWORK_PACKAGE = "system"
        val FRAMEWORK = ScopeEntry(FRAMEWORK_PACKAGE, 0)
    }
}

/** Framework config keys, as the CLI spells them. */
enum class ConfigKey(val key: String) {
    STATUS_NOTIFICATION("status-notification"),
    VERBOSE_LOG("verbose-log");

    companion object {
        fun fromKey(key: String): ConfigKey? = entries.firstOrNull { it.key == key }
    }
}

/** Which of the two log files. */
enum class LogKind { MODULES, VERBOSE }
