package net.nateshome.rootmanager.core.engine

import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome

/** What a [RootEngine] can do. The UI hides or explains anything an engine lacks. */
enum class Capability {
    /** List, set and revoke root grants. */
    GRANTS,

    /** Grants with an expiry ([Grant.until]). */
    GRANT_EXPIRY,

    /** Grants that are allowed but restricted ([Policy.RESTRICT]). */
    GRANT_RESTRICT,

    /** Engine settings: multiuser, mount namespace, default restrict, notification mode. */
    SU_SETTINGS,

    /** Superuser request log (granted or denied rows). */
    SU_LOG,

    /** The engine's own text log. */
    ENGINE_LOG,

    /** Emits an event when an app asks for root and is refused. */
    REFUSED_ATTEMPTS,

    /** Hide-from-app list. */
    DENYLIST,

    /** Zygisk on/off. */
    ZYGISK,

    /** Installed modules: list, enable, disable, remove, restore. */
    MODULES,

    /** Module action scripts. */
    MODULE_ACTION,

    /** Install a module from a zip. */
    MODULE_INSTALL,

    /** Create the systemless hosts module. */
    SYSTEMLESS_HOSTS,

    /** Patch a boot image to a file (writes nothing to a partition). */
    INSTALL_PATCH,

    /** Direct install into the active slot (writes a partition). */
    INSTALL_DIRECT,

    /** Install into the inactive slot (writes a partition, switches boot slot). */
    INSTALL_INACTIVE_SLOT,

    /** Restore stock boot images from the engine's backup. */
    RESTORE_STOCK,

    /** Uninstall the engine. */
    UNINSTALL,

    /** Repair the engine's environment. */
    FIX_ENVIRONMENT,

    /** Soft reboot (restart userspace). */
    REBOOT_SOFT,

    /** Reboot into safe mode. */
    REBOOT_SAFE_MODE,
}

/** Returns the standard "not supported" error for a missing capability. */
fun unsupported(capability: Capability): Outcome.Err =
    Outcome.Err(OpError.Unsupported(capability.name.lowercase().replace('_', ' ')))

/** True when the engine offers [capability]. */
fun RootEngine.supports(capability: Capability): Boolean = capability in capabilities

/** Runs [block] only when [capability] is offered; otherwise returns the unsupported error. */
inline fun <T> RootEngine.guarded(capability: Capability, block: () -> Outcome<T>): Outcome<T> =
    if (capability in capabilities) block() else unsupported(capability)
