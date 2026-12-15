package net.nateshome.rootmanager.core.engine

import kotlinx.serialization.Serializable

/** What the engine does when an app asks for root. Raw values are the stored database values. */
enum class Policy(val raw: Int) {
    /** Ask each time. */
    QUERY(0),
    DENY(1),
    ALLOW(2),

    /** Allowed, with the engine's restricted profile. */
    RESTRICT(3);

    companion object {
        fun fromRaw(raw: Int): Policy = entries.firstOrNull { it.raw == raw } ?: QUERY
    }
}

/**
 * One row of the root policy table.
 * [until] is epoch seconds; 0 means no expiry. [packages] are the packages sharing [uid].
 */
@Serializable
data class Grant(
    val uid: Int,
    val packages: List<String> = emptyList(),
    val policy: Policy = Policy.DENY,
    val until: Long = 0,
    val logging: Boolean = true,
    /** The engine's own per-app alert. New grants leave it off: the app shows its own use notices. */
    val notify: Boolean = false,
) {
    val isAllowed: Boolean get() = policy == Policy.ALLOW || policy == Policy.RESTRICT
    val isRestricted: Boolean get() = policy == Policy.RESTRICT
    val isShared: Boolean get() = packages.size > 1

    /** True once [until] has passed ([nowEpochSeconds] injected for tests). */
    fun isExpired(nowEpochSeconds: Long): Boolean = until > 0 && until <= nowEpochSeconds
}

/** Installed module. Fields mirror `module.prop` plus the state flag files. */
@Serializable
data class Module(
    val id: String,
    val name: String,
    val version: String = "",
    val versionCode: Int = -1,
    val author: String = "",
    val description: String = "",
    val enabled: Boolean = true,
    /** Marked for removal at next boot (`remove` flag). */
    val pendingRemove: Boolean = false,
    /** Updated, takes effect at next boot (`update` flag). */
    val pendingUpdate: Boolean = false,
    val hasAction: Boolean = false,
    val hasWebUi: Boolean = false,
    val updateJson: String? = null,
)

/** Engine state for Home and Engines screens. */
@Serializable
data class EngineStatus(
    val installed: Boolean,
    val version: String = "",
    val versionCode: Int = -1,
    /** Zygisk is switched on. */
    val zygisk: Boolean = false,
    val denylistEnforced: Boolean = false,
    val ramdisk: Boolean = false,
    /** Engine's working directory (for example `/debug_ramdisk`). */
    val path: String = "",
) {
    companion object {
        val NotInstalled = EngineStatus(installed = false)
    }
}

/** A newer engine, module or app version found in a release feed. */
@Serializable
data class Update(
    val current: String,
    val latest: String,
    val url: String,
) {
    val isNewer: Boolean get() = current != latest
}

/** One hidden process. [process] equals [packageName] for the main process. */
@Serializable
data class DenyEntry(val packageName: String, val process: String)

/** Level letter of a log line. */
enum class LogLevel(val letter: Char) {
    VERBOSE('V'), DEBUG('D'), INFO('I'), WARN('W'), ERROR('E'), FATAL('F');

    companion object {
        fun fromLetter(c: Char): LogLevel = entries.firstOrNull { it.letter == c } ?: INFO
    }
}

/**
 * One engine log line. [timestamp] is the engine's own `MM-DD HH:MM:SS.mmm`.
 * Continuation lines are folded into [message] with `\n`.
 */
@Serializable
data class LogLine(
    val timestamp: String,
    val pid: Int,
    val tid: Int,
    val level: LogLevel,
    val message: String,
)

enum class SuAction { ALLOW, DENY, RESTRICT, ASK }

/** One superuser request log row. */
@Serializable
data class SuLogEntry(
    val timeMillis: Long,
    val fromUid: Int,
    val fromPid: Int,
    val toUid: Int,
    val packageName: String,
    val appName: String,
    val command: String,
    val action: SuAction,
    val seContext: String = "",
    val gids: String = "",
    /** The recorder's row id; rises with every row. 0 when unknown. */
    val id: Long = 0,
)

/** An app asked for root and was refused. [timeMillis] is when it was seen. */
@Serializable
data class RefusedAttempt(val uid: Int, val timeMillis: Long)

/**
 * Where the engine logs a refused root request and how to read the app's uid out of a line:
 * [uidRegex] must have the uid as its first group. The app writes it into the Ask helper's config.
 */
data class RefusedLogSpec(val path: String, val uidRegex: String) {
    init {
        require(path.startsWith("/") && ".." !in path) { "path must be absolute" }
        require(Regex(uidRegex).toPattern().matcher("").groupCount() >= 1) { "uidRegex needs a uid group" }
    }

    /** The uid in [line], or null when it is not a refusal. */
    fun uidOf(line: String): Int? = Regex(uidRegex).find(line)?.groupValues?.get(1)?.toIntOrNull()
}

enum class RebootTarget { SYSTEM, SOFT, RECOVERY, BOOTLOADER, DOWNLOAD, SAFE_MODE }

/** How to install the engine. Direct and inactive-slot write a partition (needs hold-to-confirm). */
enum class InstallMethod(val writesBootImage: Boolean) {
    PATCH_FILE(false),
    DIRECT(true),
    INACTIVE_SLOT(true),
}

/**
 * [sourceImage] is the boot image to patch (PATCH_FILE) or null to use the running slot's.
 * [engineZip] is the official engine package the script runs from.
 */
data class InstallOptions(
    val method: InstallMethod,
    val engineZip: String,
    val sourceImage: String? = null,
    val keepVerity: Boolean = false,
    val keepForceEncrypt: Boolean = false,
    val recoveryMode: Boolean = false,
    /**
     * DIRECT and INACTIVE_SLOT: what the user confirmed, from [RootEngine.planWrite] with the same package and flags.
     * The engine plans again before it writes and refuses (writing nothing) when the result differs.
     */
    val expected: WritePlan? = null,
    /**
     * PATCH_FILE: an absolute path in a folder private to the app that does not exist yet. The engine writes the
     * patched image there and nowhere else; the app then hands it to the user through the system's own file access.
     */
    val outputPath: String? = null,
)

/** One boot partition: [partition] is its name (`init_boot_b`), [device] the block device path, [slot] `_a`, `_b` or empty. */
data class BootImage(val partition: String, val device: String, val slot: String)

/** Whether the engine's stock backup of the boot image exists. [location] is its folder; [others] are other backup folders found. */
data class BackupState(val present: Boolean, val location: String = "", val others: List<String> = emptyList())

/** The operations that write a partition, as far as the plan is concerned. */
enum class WriteKind { DIRECT, INACTIVE_SLOT, RESTORE, UNINSTALL }

/**
 * Everything one confirmed operation will write, read from the device with the verified package and the
 * flags the user chose. [images] is every partition that may be written, the boot image first; it is the
 * whole set, so a partition that is not listed is not touched. [backup] is the stock backup state.
 */
data class WritePlan(val kind: WriteKind, val images: List<BootImage>, val backup: BackupState) {
    init { require(images.isNotEmpty()) { "A write plan names at least one partition" } }

    /** The boot image proper. */
    val boot: BootImage get() = images.first()

    /** Partitions written alongside the boot image. */
    val others: List<BootImage> get() = images.drop(1)

    companion object {
        /** Exit code of an install to the other slot whose image is written but whose slot was not made the next boot slot. */
        const val EXIT_SLOT_NOT_ACTIVATED = 4
    }

    /** Same partitions, in the same order, for the same operation. The backup state is not part of the match. */
    fun sameWrites(other: WritePlan): Boolean = kind == other.kind && images == other.images
}

/** Install options the device itself suggests. */
data class InstallDefaults(
    val keepVerity: Boolean = false,
    val keepForceEncrypt: Boolean = false,
    val recoveryMode: Boolean = false,
)

/**
 * What a boot image write would touch. [active] is the running slot's image; [inactive] is the other
 * slot's (null when the device is not A/B).
 */
data class BootTarget(
    val active: BootImage,
    val inactive: BootImage?,
    val backup: BackupState,
    val defaults: InstallDefaults = InstallDefaults(),
)

/** Setting keys and value meanings used by [RootEngine.settings]. Values are the engine's own ints. */
object SettingKey {
    const val ZYGISK = "zygisk"
    const val ROOT_ACCESS = "root_access"
    const val MULTIUSER_MODE = "multiuser_mode"
    const val MOUNT_NAMESPACE = "mnt_ns"
    const val SU_RESTRICT = "su_restrict"
    const val SU_NOTIFICATION = "su_notification"
    const val BOOTLOOP = "bootloop"
}

enum class MultiuserMode(val raw: Int) { OWNER_ONLY(0), OWNER_MANAGED(1), USER(2) }
enum class MountNamespace(val raw: Int) { GLOBAL(0), REQUESTER(1), ISOLATE(2) }
enum class SuNotification(val raw: Int) { NONE(0), TOAST(1), STATUS_BAR(2) }
