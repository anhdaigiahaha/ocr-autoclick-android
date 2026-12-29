package com.ocrautoclick.ocr

import kotlin.math.exp

data class DecodedText(val text: String, val confidence: Float)

/**
 * Pure Kotlin CTC greedy decoder for PaddleOCR recognition outputs.
 * Output tensor layout is [timeSteps, numClasses].
 * Index 0 is always the CTC blank token.
 * When numClasses == dictLines.size + 2, PaddleOCR appends a trailing space token (' ').
 */
class CtcDecoder(private val rawDictionary: List<String>) {

    private var cachedNumClasses: Int = -1
    private var cachedCharset: Array<String> = emptyArray()

    fun buildCharset(numClasses: Int): Array<String> {
        if (numClasses == cachedNumClasses && cachedCharset.isNotEmpty()) {
            return cachedCharset
        }
        val list = ArrayList<String>(numClasses)
        list.add("") // index 0: CTC blank
        for (line in rawDictionary) {
            if (list.size >= numClasses) break
            list.add(line)
        }
        if (list.size == numClasses - 1) {
            list.add(" ") // trailing space token used by PaddleOCR use_space_char=true
        }
        while (list.size < numClasses) {
            list.add("")
        }
        cachedNumClasses = numClasses
        cachedCharset = list.toTypedArray()
        return cachedCharset
    }

    /**
     * Decodes a [timeSteps x numClasses] probability or logit matrix.
     */
    fun decode(logitsOrProbs: Array<FloatArray>): DecodedText {
        if (logitsOrProbs.isEmpty()) return DecodedText("", 0f)
        val numClasses = logitsOrProbs[0].size
        if (numClasses == 0) return DecodedText("", 0f)
        val charset = buildCharset(numClasses)

        val sb = StringBuilder()
        var lastIdx = -1
        var confSum = 0.0
        var charCount = 0

        for (step in logitsOrProbs) {
            var bestIdx = 0
            var bestVal = step[0]
            var rowSum = 0.0
            var looksLikeProb = bestVal in 0f..1.001f

            for (c in 1 until step.size) {
                val v = step[c]
                if (v > bestVal) {
                    bestVal = v
                    bestIdx = c
                }
                if (looksLikeProb && (v < -0.001f || v > 1.001f)) {
                    looksLikeProb = false
                }
            }

            if (bestIdx != 0 && bestIdx != lastIdx) {
                val token = charset[bestIdx]
                if (token.isNotEmpty()) {
                    val prob = if (looksLikeProb) {
                        for (v in step) rowSum += v
                        if (rowSum in 0.85..1.15) bestVal.toDouble() else softmaxMaxProb(step, bestVal)
                    } else {
                        softmaxMaxProb(step, bestVal)
                    }
                    sb.append(token)
                    confSum += prob.coerceIn(0.0, 1.0)
                    charCount++
                }
            }
            lastIdx = bestIdx
        }

        val avgConf = if (charCount > 0) (confSum / charCount).toFloat() else 0f
        return DecodedText(sb.toString().trim(), avgConf)
    }

    private fun softmaxMaxProb(values: FloatArray, maxVal: Float): Double {
        var sumExp = 0.0
        for (v in values) {
            sumExp += exp((v - maxVal).toDouble())
        }
        return if (sumExp > 0.0) 1.0 / sumExp else 0.0
    }

    companion object {
        fun loadDictionary(text: String): List<String> =
            text.split('\n')
                .map { it.trimEnd('\r') }
                .dropLastWhile { it.isEmpty() }
    }
}
