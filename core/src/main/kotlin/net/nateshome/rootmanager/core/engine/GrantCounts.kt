package net.nateshome.rootmanager.core.engine

import kotlinx.serialization.Serializable

/**
 * What a policy table grants at one moment. A row whose expiry has passed grants nothing, so it is
 * counted as [expired], never as allowed, restricted or denied.
 */
@Serializable
data class GrantCounts(val allowed: Int, val restricted: Int, val denied: Int, val expired: Int) {
    /** Apps that can use root right now (full or restricted). */
    val active: Int get() = allowed + restricted
}

/** Counts the rows at [nowEpochSeconds]; rows asking again ([Policy.QUERY]) are left out. */
fun List<Grant>.countAt(nowEpochSeconds: Long): GrantCounts {
    var allowed = 0
    var restricted = 0
    var denied = 0
    var expired = 0
    for (g in this) {
        when {
            g.policy == Policy.QUERY -> Unit
            g.isExpired(nowEpochSeconds) -> expired++
            g.policy == Policy.ALLOW -> allowed++
            g.policy == Policy.RESTRICT -> restricted++
            else -> denied++
        }
    }
    return GrantCounts(allowed, restricted, denied, expired)
}
