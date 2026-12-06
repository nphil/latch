package net.nateshome.rootmanager.feature.ask

import net.nateshome.rootmanager.core.engine.Grant
import net.nateshome.rootmanager.core.engine.Policy
import org.junit.Assert.assertEquals
import org.junit.Test

class OrphanGrantsTest {
	private fun rows(vararg uids: Int) = uids.map { Grant(it, policy = Policy.ALLOW) }

	@Test fun uninstalledAppsRowsAreOrphans() {
		assertEquals(listOf(10400), OrphanGrants.orphans(rows(10357, 10400), setOf(10357, 1000)))
	}

	@Test fun anEmptyListDeletesNothing() {
		assertEquals(emptyList<Int>(), OrphanGrants.orphans(rows(10357), emptySet()))
		assertEquals(emptySet<Int>(), OrphanGrants.installedUids(""))
		assertEquals(emptySet<Int>(), OrphanGrants.installedUids("Error: pm died"))
	}

	@Test fun otherUsersAreCounted() {
		val pm = "package:a uid:10357\npackage:b uid:1010400\n"
		val installed = OrphanGrants.installedUids(pm)
		assertEquals(setOf(10357, 1010400), installed)
		assertEquals(listOf(1010357), OrphanGrants.orphans(rows(10357, 1010357, 1010400, 10400), installed))
	}

	@Test fun appIdKeyedRowsLiveWhileAnyUserHasTheApp() {
		assertEquals(emptyList<Int>(), OrphanGrants.orphans(rows(10400), setOf(1010400)))
	}

	@Test fun systemUidsAreNeverTouched() {
		assertEquals(emptyList<Int>(), OrphanGrants.orphans(rows(0, 1000, 2000, 90001), setOf(10357)))
	}

	@Test fun packageNamesComeFromTheListing() {
		assertEquals(mapOf(10357 to "x.y"), OrphanGrants.packagesByUid("package:x.y uid:10357"))
	}
}
