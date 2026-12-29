package com.ocrautoclick.ocr

import android.graphics.Bitmap
import android.os.SystemClock
import com.ocrautoclick.model.ImageMatchResult
import com.ocrautoclick.model.RegionF
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc

/**
 * Finds a template image inside a screenshot bitmap using OpenCV TM_CCOEFF_NORMED.
 * Supports optional ROI cropping and multi-scale search (useful for games/different DPIs).
 */
object ImageTemplateMatcher {

    private val MULTI_SCALES = floatArrayOf(0.80f, 0.90f, 1.0f, 1.10f, 1.20f)

    fun findTemplate(
        screen: Bitmap,
        template: Bitmap,
        region: RegionF? = null,
        threshold: Float = 0.80f,
        multiScale: Boolean = false
    ): ImageMatchResult? {
        val start = SystemClock.elapsedRealtime()
        if (screen.width < 4 || screen.height < 4 || template.width < 4 || template.height < 4) {
            return null
        }

        val roi = region?.toPixelBounds(screen.width, screen.height)
            ?: intArrayOf(0, 0, screen.width, screen.height)
        val roiX = roi[0]
        val roiY = roi[1]
        val roiW = roi[2]
        val roiH = roi[3]

        val cropped = if (roiX == 0 && roiY == 0 && roiW == screen.width && roiH == screen.height) {
            screen
        } else {
            Bitmap.createBitmap(screen, roiX, roiY, roiW, roiH)
        }

        val srcRgba = Mat()
        val srcGray = Mat()
        val tplRgba = Mat()
        val tplGray = Mat()

        try {
            Utils.bitmapToMat(cropped, srcRgba)
            Utils.bitmapToMat(template, tplRgba)
            Imgproc.cvtColor(srcRgba, srcGray, Imgproc.COLOR_RGBA2GRAY)
            Imgproc.cvtColor(tplRgba, tplGray, Imgproc.COLOR_RGBA2GRAY)

            val scales = if (multiScale) MULTI_SCALES else floatArrayOf(1.0f)
            var bestScore = -1.0
            var bestLeft = 0f
            var bestTop = 0f
            var bestRight = 0f
            var bestBottom = 0f
            var bestScale = 1.0f

            for (scale in scales) {
                val scaledW = (tplGray.cols() * scale).toInt()
                val scaledH = (tplGray.rows() * scale).toInt()
                if (scaledW < 4 || scaledH < 4 || scaledW > srcGray.cols() || scaledH > srcGray.rows()) {
                    continue
                }
                val scaledTpl = if (scale == 1.0f) {
                    tplGray
                } else {
                    Mat().also { Imgproc.resize(tplGray, it, Size(scaledW.toDouble(), scaledH.toDouble())) }
                }
                val resultMat = Mat()
                try {
                    Imgproc.matchTemplate(srcGray, scaledTpl, resultMat, Imgproc.TM_CCOEFF_NORMED)
                    val mmr = Core.minMaxLoc(resultMat)
                    if (mmr.maxVal > bestScore) {
                        bestScore = mmr.maxVal
                        bestLeft = (roiX + mmr.maxLoc.x).toFloat()
                        bestTop = (roiY + mmr.maxLoc.y).toFloat()
                        bestRight = bestLeft + scaledW
                        bestBottom = bestTop + scaledH
                        bestScale = scale
                    }
                } finally {
                    resultMat.release()
                    if (scaledTpl !== tplGray) scaledTpl.release()
                }
            }

            val elapsed = SystemClock.elapsedRealtime() - start
            return if (bestScore >= threshold) {
                ImageMatchResult(
                    score = bestScore.toFloat(),
                    left = bestLeft,
                    top = bestTop,
                    right = bestRight,
                    bottom = bestBottom,
                    scale = bestScale,
                    elapsedMs = elapsed
                )
            } else {
                null
            }
        } finally {
            srcRgba.release()
            srcGray.release()
            tplRgba.release()
            tplGray.release()
            if (cropped !== screen) cropped.recycle()
        }
    }

    /**
     * Same as [findTemplate] but always returns the best match candidate even if below threshold
     * (useful in the in-app tester UI so users can tune thresholds).
     */
    fun findBestCandidate(
        screen: Bitmap,
        template: Bitmap,
        region: RegionF? = null,
        multiScale: Boolean = false
    ): ImageMatchResult? = findTemplate(screen, template, region, threshold = -1f, multiScale = multiScale)
}
