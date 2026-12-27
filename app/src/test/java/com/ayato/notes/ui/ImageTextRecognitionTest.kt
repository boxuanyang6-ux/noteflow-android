package com.ayato.notes.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImageTextRecognitionTest {
    @Test
    fun inserts_confirmed_ocr_at_selection_and_returns_caret_position() {
        val insertion = insertRecognizedText(
            body = "开头结尾",
            selectionStart = 2,
            selectionEnd = 2,
            recognizedText = "  识别的中文\n第二行  "
        )

        assertEquals("开头\n\n识别的中文\n第二行\n\n结尾", insertion?.text)
        assertEquals("开头\n\n识别的中文\n第二行".length, insertion?.selectionStart)
        assertEquals(insertion?.selectionStart, insertion?.selectionEnd)
    }

    @Test
    fun empty_body_receives_text_and_empty_recognition_does_not_insert() {
        val insertion = insertRecognizedText("", 0, 0, "中文")

        assertEquals("中文", insertion?.text)
        assertEquals(2, insertion?.selectionStart)
        assertNull(insertRecognizedText("已有正文", 2, 4, "  \n  "))
    }
}
