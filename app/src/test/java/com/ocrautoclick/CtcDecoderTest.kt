package com.ocrautoclick

import com.ocrautoclick.ocr.CtcDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CtcDecoderTest {

    @Test
    fun decodesVietnameseWithBlankAndSpaceToken() {
        // dict has 5 chars -> numClasses = 7 (0=blank, 1..5=dict, 6=' ')
        val dict = listOf("X", "i", "n", "c", "h")
        val decoder = CtcDecoder(dict)
        val charset = decoder.buildCharset(7)
        assertEquals("", charset[0])
        assertEquals("X", charset[1])
        assertEquals(" ", charset[6])

        // Sequence: X, X, blank, i, n, space, c, h, blank
        fun oneHot(idx: Int, p: Float = 0.9f): FloatArray {
            val arr = FloatArray(7) { (1f - p) / 6f }
            arr[idx] = p
            return arr
        }

        val seq = arrayOf(
            oneHot(1), oneHot(1), oneHot(0), oneHot(2),
            oneHot(3), oneHot(6), oneHot(4), oneHot(5), oneHot(0)
        )
        val result = decoder.decode(seq)
        assertEquals("Xin ch", result.text)
        assertTrue(result.confidence in 0.8f..1.0f)
    }

    @Test
    fun decodesLogitsViaSoftmax() {
        val decoder = CtcDecoder(listOf("O", "K"))
        // numClasses = 3 (0=blank, 1=O, 2=K)
        val seq = arrayOf(
            floatArrayOf(-2f, 5f, -1f),
            floatArrayOf(-3f, -2f, 6f)
        )
        val result = decoder.decode(seq)
        assertEquals("OK", result.text)
        assertTrue(result.confidence > 0.95f)
    }
}
