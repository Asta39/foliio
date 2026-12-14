package app.folio.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UtteranceContextTest {
    @Test fun repeatedLastCharacterIsDropped() {
        assertEquals(" We, however, lay to", fixedAfterText("freed our ship.", ". We, however, lay to"))
    }

    @Test fun correctContextIsLeftAlone() {
        assertEquals(" We, however", fixedAfterText("freed our ship.", " We, however"))
    }

    @Test fun missingTextIsLeftAlone() {
        assertNull(fixedAfterText("ship.", null))
        assertEquals(". We", fixedAfterText(null, ". We"))
    }
}
