package app.folio.data.books

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoomPolyfillTest {
    @Test fun scriptGoesRightAfterTheHeadTag() {
        val html = """<html xmlns="http://www.w3.org/1999/xhtml"><head lang="en"><title>T</title></head><body/></html>"""
        val out = injectZoomPolyfill(html)
        assertTrue(out.startsWith("""<html xmlns="http://www.w3.org/1999/xhtml"><head lang="en"><script"""))
        assertTrue(out.endsWith("""</script><title>T</title></head><body/></html>"""))
    }

    @Test fun headerElementIsNotMistakenForHead() {
        val html = "<html><header>x</header><HEAD><title>T</title></HEAD></html>"
        assertTrue(injectZoomPolyfill(html).contains("<HEAD><script"))
    }

    @Test fun documentsWithoutAHeadAreLeftAlone() {
        val html = "<svg xmlns='http://www.w3.org/2000/svg'/>"
        assertEquals(html, injectZoomPolyfill(html))
    }

    @Test fun scriptIsSafeInsideXhtml() {
        val out = injectZoomPolyfill("<html><head></head></html>")
        val script = out.substringAfter("<script type=\"text/javascript\">").substringBefore("</script>")
        assertTrue(script.isNotEmpty())
        assertTrue("no & in an XHTML script", '&' !in script)
        assertTrue("no < in an XHTML script", '<' !in script)
    }
}
