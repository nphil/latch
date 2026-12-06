package net.nateshome.rootmanager.core.apps

import net.nateshome.rootmanager.core.engine.Grant
import net.nateshome.rootmanager.core.engine.Policy
import net.nateshome.rootmanager.core.engine.countAt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UidOwnerTest {
    private val signers = AppSigners { pkgs -> pkgs.map { "$it:k" } }
    private val apps = listOf(
        AppInfo("a.one", "One", 10100),
        AppInfo("a.two", "Two", 10100),
        AppInfo("a.one", "One", 1010100),
        AppInfo("android", "System", 1000, isCore = true),
    )

    @Test fun ownerNamesUserAndEverySharedPackage() {
        val shared = UidOwner.of(10100, apps, signers)!!
        assertEquals(listOf("a.one", "a.two"), shared.packages)
        assertTrue(shared.isShared)
        assertEquals(0, shared.userId)
        assertEquals(10, UidOwner.of(1010100, apps, signers)!!.userId)
        assertNull(UidOwner.of(1000, apps, signers))
        assertNull(UidOwner.of(10999, apps, signers))
    }

    @Test fun anotherPackageOrSignerIsADifferentOwner() {
        val before = UidOwner.of(10100, apps, signers)!!
        assertTrue(before.sameAs(UidOwner.of(10100, apps, signers)))
        assertFalse(before.sameAs(UidOwner.of(10100, apps.dropLast(3) + AppInfo("a.evil", "One", 10100), signers)))
        assertFalse(before.sameAs(UidOwner.of(10100, apps, { pkgs -> pkgs.map { "$it:other" } })))
        assertFalse(before.sameAs(UidOwner.of(10100, apps.filter { it.packageName != "a.two" }, signers)))
        assertFalse(before.sameAs(null))
    }

    @Test fun expiredRowsAreNotCountedAsAllowed() {
        val rows = listOf(
            Grant(1, policy = Policy.ALLOW),
            Grant(2, policy = Policy.ALLOW, until = 50),
            Grant(3, policy = Policy.ALLOW, until = 500),
            Grant(4, policy = Policy.RESTRICT, until = 50),
            Grant(5, policy = Policy.RESTRICT),
            Grant(6, policy = Policy.DENY),
            Grant(7, policy = Policy.QUERY),
        )
        val c = rows.countAt(100)
        assertEquals(2, c.allowed)
        assertEquals(1, c.restricted)
        assertEquals(1, c.denied)
        assertEquals(2, c.expired)
        assertEquals(3, c.active)
    }
}
