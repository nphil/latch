package net.nateshome.rootmanager.core.xposed

import net.nateshome.rootmanager.core.Fixtures
import net.nateshome.rootmanager.core.OpError
import net.nateshome.rootmanager.core.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VectorJsonTest {
    @Test fun statusFixture() {
        val s = VectorJson.status(Fixtures.text("vector_status.json")).getOrThrow()
        assertEquals(FrameworkStatus("2.2", 3080, 102, 6, true), s)
    }

    @Test fun modulesFixture() {
        val m = VectorJson.modules(Fixtures.text("vector_modules_ls.json")).getOrThrow()
        assertEquals(8, m.size)
        assertEquals(XModule("com.example.app1", 10291, false), m[0])
        assertEquals(XModule("com.example.app8", 10357, true), m[7])
        assertEquals(6, m.count { it.enabled })
    }

    @Test fun scopeFixtureIncludesFrameworkFreeList() {
        val s = VectorJson.scope(Fixtures.text("vector_scope_ls.json")).getOrThrow()
        assertEquals(12, s.size)
        assertEquals(ScopeEntry("com.android.camera", 0), s[0])
        assertEquals("com.android.camera/0", s[0].target)
        assertFalse(s.any { it.isFramework })
    }

    @Test fun frameworkTarget() {
        assertTrue(ScopeEntry.FRAMEWORK.isFramework)
        assertEquals("system/0", ScopeEntry.FRAMEWORK.target)
    }

    @Test fun configFixtures() {
        assertEquals(true, VectorJson.config(Fixtures.text("vector_config_get_verbose_log.json"), ConfigKey.VERBOSE_LOG).getOrThrow())
        assertEquals(true, VectorJson.config(Fixtures.text("vector_config_get_status_notification.json"), ConfigKey.STATUS_NOTIFICATION).getOrThrow())
        val wrong = VectorJson.config(Fixtures.text("vector_config_get_verbose_log.json"), ConfigKey.STATUS_NOTIFICATION)
        assertTrue((wrong as Outcome.Err).error is OpError.BadOutput)
    }

    @Test fun errorEnvelopeBecomesFailure() {
        val r = VectorJson.status("""{"success":false,"error":"Socket Failure: nope","isFdAttached":false}""")
        assertEquals(OpError.Failed("Socket Failure: nope"), (r as Outcome.Err).error)
    }

    @Test fun badInputIsBadOutputNotACrash() {
        for (text in listOf("", "not json", "[]", "{}", """{"success":true}""", """{"success":true,"data":[1,2]}""", """{"success":true,"data":{"Framework Version":"2.2"}}""")) {
            assertTrue(text, VectorJson.status(text) is Outcome.Err)
            assertTrue(text, VectorJson.modules(text) is Outcome.Err)
        }
        assertTrue(VectorJson.modules("""{"success":true,"data":{"a":1}}""") is Outcome.Err)
    }

    @Test fun configKeysRoundTrip() {
        for (k in ConfigKey.entries) assertEquals(k, ConfigKey.fromKey(k.key))
        assertEquals(null, ConfigKey.fromKey("other"))
    }
}
