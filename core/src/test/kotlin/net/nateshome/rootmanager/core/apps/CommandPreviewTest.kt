package net.nateshome.rootmanager.core.apps

import org.junit.Assert.assertEquals
import org.junit.Test

class CommandPreviewTest {
    @Test fun secretValuesAreHidden() {
        assertEquals("curl -H Authorization: Bearer ***", CommandPreview.redact("curl -H Authorization: Bearer abc123"))
        assertEquals("run API_TOKEN=*** x=1", CommandPreview.redact("run API_TOKEN=hunter2 x=1"))
        assertEquals("login --password ***", CommandPreview.redact("login --password hunter2"))
        assertEquals("mysql -p *** db", CommandPreview.redact("mysql -p hunter2 db"))
    }

    @Test fun controlAndInvisibleCharactersBecomeSpaces() {
        assertEquals("sh -c su", CommandPreview.redact("sh\u0000-c\n\tsu"))
        assertEquals("a b", CommandPreview.redact("a\u202Eb"))
    }
}
