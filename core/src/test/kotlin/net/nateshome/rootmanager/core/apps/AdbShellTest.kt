package net.nateshome.rootmanager.core.apps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdbShellTest {
    private val signers = AppSigners { pkgs -> pkgs.map { "$it:platform" } }
    private val shellApp = AppInfo("com.android.shell", "Shell", 2000, isSystem = true, isCore = true)

    @Test fun uid2000OfAnyUserIsTheShellAndNothingElseIs() {
        assertTrue(AdbShell.isShell(2000))
        assertTrue(AdbShell.isShell(1002000))
        for (uid in listOf(0, 1000, 1999, 2001, 12000, 10357, -2000)) assertFalse("$uid", AdbShell.isShell(uid))
        assertEquals("ADB shell (USB computer)", AdbShell.labelOf(2000))
        assertNull(AdbShell.labelOf(10357))
    }

    @Test fun ownerOfTheShellIsNamedByLabelAndChecksThePlatformSigner() {
        val owner = UidOwner.of(2000, listOf(shellApp, AppInfo("android", "System", 1000, isCore = true)), signers)!!
        assertEquals(listOf("com.android.shell"), owner.packages)
        assertEquals(listOf("ADB shell (USB computer)"), owner.labels)
        assertEquals(listOf("com.android.shell:platform"), owner.signers)
        assertEquals(0, owner.userId)
        assertTrue("an unchanged shell is the same owner", owner.sameAs(UidOwner.of(2000, listOf(shellApp), signers)))
    }

    @Test fun theShellHasAnOwnerEvenWhenThePackageListDoesNotShowIt() {
        val owner = UidOwner.of(2000, emptyList(), signers)!!
        assertEquals(listOf("com.android.shell"), owner.packages)
        assertTrue(owner.sameAs(UidOwner.of(2000, listOf(shellApp), signers)))
        assertEquals(10, UidOwner.of(1002000, emptyList(), signers)!!.userId)
    }

    @Test fun aDifferentSignerOnTheShellUidIsADifferentOwner() {
        val before = UidOwner.of(2000, listOf(shellApp), signers)!!
        assertFalse(before.sameAs(UidOwner.of(2000, listOf(shellApp), { pkgs -> pkgs.map { "$it:other" } })))
        assertFalse(before.sameAs(UidOwner.of(2000, listOf(shellApp, AppInfo("a.evil", "Evil", 2000)), signers)))
    }

    @Test fun otherSystemUidsStillHaveNoOwner() {
        assertNull(UidOwner.of(1000, listOf(AppInfo("android", "System", 1000, isCore = true)), signers))
    }
}
