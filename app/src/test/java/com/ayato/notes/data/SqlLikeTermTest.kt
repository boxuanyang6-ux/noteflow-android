package com.ayato.notes.data

import org.junit.Assert.assertEquals
import org.junit.Test

class SqlLikeTermTest {
    @Test
    fun ordinaryTextRemainsUnchanged() {
        assertEquals("NoteFlow", escapeSqlLikeTerm("NoteFlow"))
    }

    @Test
    fun wildcardAndEscapeCharactersAreEscapedAsLiterals() {
        assertEquals("100\\%\\_\\\\", escapeSqlLikeTerm("100%_\\"))
    }
}
