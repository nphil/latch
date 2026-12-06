package net.nateshome.rootmanager.feature.webui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HtmlInjectTest {
    @Test fun headSnippetGoesRightAfterTheOpeningTag() {
        assertEquals("<html><head>\nX<title>t</title></head></html>", HtmlInject.intoHead("<html><head><title>t</title></head></html>", "X"))
        assertTrue(HtmlInject.intoHead("<HEAD lang=en><b></b>", "X").startsWith("<HEAD lang=en>\nX"))
    }

    @Test fun headerIsNotConfusedWithHeaderTag() {
        val out = HtmlInject.intoHead("<header>x</header><head></head>", "X")
        assertTrue(out.startsWith("<header>x</header><head>\nX"))
    }

    @Test fun pagesWithoutHeadGetTheSnippetFirst() {
        assertEquals("X\n<p>hi</p>", HtmlInject.intoHead("<p>hi</p>", "X"))
    }

    @Test fun bodySnippetGoesBeforeTheLastClosingTag() {
        val out = HtmlInject.intoBodyEnd("<body><script>var s='</body>';</script></body></html>", "S")
        assertEquals("<body><script>var s='</body>';</script>S\n</body></html>", out)
        assertEquals("<p>x</p>\nS", HtmlInject.intoBodyEnd("<p>x</p>", "S"))
    }

    @Test fun emptySnippetChangesNothing() {
        assertEquals("<p></p>", HtmlInject.intoHead("<p></p>", ""))
        assertEquals("<p></p>", HtmlInject.intoBodyEnd("<p></p>", ""))
    }

    @Test fun insetsStylesheetAndScriptUseGivenSizes() {
        val insets = Insets(top = 1, bottom = 2, left = 3, right = 4)
        assertTrue(insets.css.contains("--safe-area-inset-top: 1px;"))
        assertTrue(insets.css.contains("--safe-area-inset-bottom: 2px;"))
        assertTrue(insets.css.contains("--safe-area-inset-left: 3px;"))
        assertTrue(insets.css.contains("--safe-area-inset-right: 4px;"))
        assertTrue(insets.js.contains("setProperty('--safe-area-inset-right', '4px')"))
    }

    @Test fun mimeTypes() {
        assertEquals("text/html", MimeTypes.guess("index.html"))
        assertEquals("text/css", MimeTypes.guess("a.css"))
        assertEquals("image/png", MimeTypes.guess("a.PNG"))
        assertEquals("font/woff2", MimeTypes.guess("a.woff2"))
        assertEquals("text/plain", MimeTypes.guess("noextension"))
        assertEquals("text/plain", MimeTypes.guess("a.unknownext"))
        assertEquals("utf-8", MimeTypes.encodingFor("text/css"))
        assertEquals("utf-8", MimeTypes.encodingFor("application/json"))
        assertEquals(null, MimeTypes.encodingFor("image/png"))
    }
}
