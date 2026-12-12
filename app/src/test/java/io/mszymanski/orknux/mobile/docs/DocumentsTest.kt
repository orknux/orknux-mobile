package io.mszymanski.orknux.mobile.docs

import org.junit.Assert.assertEquals
import org.junit.Test

class DocumentsTest {
    @Test
    fun aRowSaysWhatItCan() {
        assertEquals("1,204 words", Documents.words(1204))
        assertEquals(null, Documents.words(0))
        assertEquals("the refund window", Documents.plain("the <mark>refund</mark>\n window"))
    }

    @Test
    fun whoEditedItAndWhen() {
        val now = java.time.Instant.parse("2026-12-12T10:00:00Z")
        assertEquals("edited just now by Maya", Documents.edited("2026-12-12T09:59:40Z", "Maya", now))
        assertEquals("edited 2h ago by Maya", Documents.edited("2026-12-12T08:00:00Z", "Maya", now))
        assertEquals(null, Documents.edited("2026-12-12T08:00:00Z", "", now))
    }
}
