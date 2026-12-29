package com.ocrautoclick.ocr

import com.ocrautoclick.model.OcrBox
import com.ocrautoclick.model.TextMatchMode
import java.text.Normalizer
import java.util.Locale

/**
 * Matches OCR-recognized text against user queries, including Vietnamese diacritic-insensitive
 * and whitespace-stripped fuzzy matching (handles compact lines from word-trained OCR models).
 */
object TextMatcher {

    private val DIACRITICS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val WHITESPACE_REGEX = Regex("\\s+")

    fun stripVietnameseDiacritics(input: String): String {
        val replacedD = input.replace('đ', 'd').replace('Đ', 'D')
        val normalized = Normalizer.normalize(replacedD, Normalizer.Form.NFD)
        return DIACRITICS_REGEX.replace(normalized, "")
    }

    fun normalizeFuzzy(input: String, caseSensitive: Boolean): String {
        val noDiacritics = stripVietnameseDiacritics(input)
        val cased = if (caseSensitive) noDiacritics else noDiacritics.lowercase(Locale.ROOT)
        return WHITESPACE_REGEX.replace(cased, "")
    }

    fun matches(
        candidate: String,
        query: String,
        mode: TextMatchMode,
        caseSensitive: Boolean = false
    ): Boolean {
        if (query.isBlank() || candidate.isBlank()) return false
        return when (mode) {
            TextMatchMode.EXACT -> {
                candidate.trim().equals(query.trim(), ignoreCase = !caseSensitive)
            }

            TextMatchMode.CONTAINS -> {
                candidate.contains(query.trim(), ignoreCase = !caseSensitive)
            }

            TextMatchMode.REGEX -> {
                try {
                    val options = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
                    Regex(query, options).containsMatchIn(candidate)
                } catch (_: IllegalArgumentException) {
                    false
                }
            }

            TextMatchMode.FUZZY_NO_DIACRITICS -> {
                val qNorm = normalizeFuzzy(query, caseSensitive)
                val cNorm = normalizeFuzzy(candidate, caseSensitive)
                if (qNorm.isEmpty() || cNorm.isEmpty()) return false
                cNorm.contains(qNorm)
            }
        }
    }

    /**
     * Finds the best matching OCR box meeting confidence and query criteria.
     * Supports '|' as OR separator (e.g. "Bỏ qua|Đóng|Skip").
     */
    fun findBestMatch(
        boxes: List<OcrBox>,
        queryExpression: String,
        mode: TextMatchMode,
        caseSensitive: Boolean,
        minConfidence: Float
    ): OcrBox? {
        val alternatives = if (mode == TextMatchMode.REGEX) {
            listOf(queryExpression)
        } else {
            queryExpression.split('|').map { it.trim() }.filter { it.isNotEmpty() }
        }
        if (alternatives.isEmpty()) return null

        val matching = boxes.filter { box ->
            box.confidence >= minConfidence &&
                alternatives.any { alt -> matches(box.text, alt, mode, caseSensitive) }
        }
        if (matching.isEmpty()) return null

        // Prefer exact/shorter tighter matches when multiple boxes match, tie-break by confidence.
        return matching.maxWithOrNull(
            compareBy<OcrBox>(
                { box ->
                    val qLen = alternatives.minOfOrNull { normalizeFuzzy(it, false).length } ?: 1
                    val cLen = normalizeFuzzy(box.text, false).length.coerceAtLeast(1)
                    if (cLen == qLen) 2 else 1
                },
                { it.confidence }
            )
        )
    }
}
