package net.nateshome.rootmanager.core.engine

import net.nateshome.rootmanager.core.fake.FakeEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class RefusedLogSpecTest {
    @Test fun uidIsTheFirstGroup() {
        val spec = RefusedLogSpec("/cache/x.log", """rejected \((\d+)\)""")
        assertEquals(10357, spec.uidOf("W : rejected (10357)"))
        assertNull(spec.uidOf("W : accepted (10357)"))
    }

    @Test fun aSpecNeedsAnAbsolutePathAndAUidGroup() {
        assertThrows(IllegalArgumentException::class.java) { RefusedLogSpec("cache/x.log", "(\\d+)") }
        assertThrows(IllegalArgumentException::class.java) { RefusedLogSpec("/cache/../x.log", "(\\d+)") }
        assertThrows(IllegalArgumentException::class.java) { RefusedLogSpec("/cache/x.log", "\\d+") }
    }

    @Test fun theFakeEngineOffersTheMagiskSpecOnlyWithTheCapability() {
        assertEquals("/cache/magisk.log", FakeEngine().refusedLogSpec?.path)
        assertNull(FakeEngine(capabilities = Capability.entries.toSet() - Capability.REFUSED_ATTEMPTS).refusedLogSpec)
    }
}
