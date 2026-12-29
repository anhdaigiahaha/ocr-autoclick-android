package com.ocrautoclick

import com.ocrautoclick.model.OcrBox
import com.ocrautoclick.model.TextMatchMode
import com.ocrautoclick.ocr.TextMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextMatcherTest {

    @Test
    fun stripsVietnameseDiacriticsIncludingDStroke() {
        assertEquals("Dang nhap ngay", TextMatcher.stripVietnameseDiacritics("Đăng nhập ngay"))
        assertEquals("Xac nhan Bo qua", TextMatcher.stripVietnameseDiacritics("Xác nhận Bỏ qua"))
    }

    @Test
    fun fuzzyMatchesCompactWordsAndMissingAccents() {
        // Handles word-trained model omitting spaces ("Bỏquangay")
        assertTrue(
            TextMatcher.matches("Bỏquangay", "bỏ qua", TextMatchMode.FUZZY_NO_DIACRITICS)
        )
        assertTrue(
            TextMatcher.matches("Xac Nhan", "Xác nhận", TextMatchMode.FUZZY_NO_DIACRITICS)
        )
        assertFalse(
            TextMatcher.matches("Hủy bỏ", "Xác nhận", TextMatchMode.FUZZY_NO_DIACRITICS)
        )
    }

    @Test
    fun findBestMatchSupportsOrAndConfidenceFilter() {
        val boxes = listOf(
            OcrBox("Skip", 0.30f, 0f, 0f, 100f, 40f),
            OcrBox("Đóng quảng cáo", 0.85f, 10f, 10f, 200f, 60f),
            OcrBox("Đóng", 0.80f, 20f, 20f, 100f, 60f)
        )
        val found = TextMatcher.findBestMatch(
            boxes = boxes,
            queryExpression = "Bỏ qua|Đóng|Skip",
            mode = TextMatchMode.FUZZY_NO_DIACRITICS,
            caseSensitive = false,
            minConfidence = 0.50f
        )
        assertNotNull(found)
        // Prefers tighter exact match "Đóng" over longer "Đóng quảng cáo"
        assertEquals("Đóng", found!!.text)

        val none = TextMatcher.findBestMatch(
            boxes = boxes,
            queryExpression = "Skip",
            mode = TextMatchMode.EXACT,
            caseSensitive = false,
            minConfidence = 0.50f
        )
        assertNull(none)
    }

    @Test
    fun regexMatchesNumbers() {
        assertTrue(TextMatcher.matches("Còn 12 giây", "Còn\\s+\\d+\\s+giây", TextMatchMode.REGEX))
        assertFalse(TextMatcher.matches("Còn một giây", "[invalid(", TextMatchMode.REGEX))
    }
}
