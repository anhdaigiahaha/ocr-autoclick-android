package com.ocrautoclick.ocr

import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.RotatedRect
import org.opencv.imgproc.Imgproc
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

data class TextQuad(
    val points: Array<Point>, // ordered: top-left, top-right, bottom-right, bottom-left in original image coords
    val score: Float
)

/**
 * DBNet post-processor converting a [detH x detW] probability map into ordered quadrilaterals
 * in original image coordinates using OpenCV contours, box score filtering, and unclip expansion.
 */
object DbPostProcessor {

    fun extractBoxes(
        probMap: FloatArray,
        detW: Int,
        detH: Int,
        origW: Int,
        origH: Int,
        scaleX: Float,
        scaleY: Float,
        pixelThresh: Float = 0.30f,
        boxThresh: Float = 0.50f,
        unclipRatio: Double = 1.6,
        minSide: Double = 4.0,
        maxCandidates: Int = 500
    ): List<TextQuad> {
        val probMat = Mat(detH, detW, CvType.CV_32FC1)
        val binaryMat = Mat()
        val hierarchy = Mat()
        val contours = ArrayList<MatOfPoint>()

        try {
            probMat.put(0, 0, probMap)
            Imgproc.threshold(probMat, binaryMat, pixelThresh.toDouble(), 255.0, Imgproc.THRESH_BINARY)
            binaryMat.convertTo(binaryMat, CvType.CV_8UC1)

            // Small dilation helps connect tightly spaced Vietnamese diacritics with base letters
            val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, org.opencv.core.Size(3.0, 3.0))
            Imgproc.dilate(binaryMat, binaryMat, kernel)
            kernel.release()

            Imgproc.findContours(
                binaryMat,
                contours,
                hierarchy,
                Imgproc.RETR_LIST,
                Imgproc.CHAIN_APPROX_SIMPLE
            )

            val results = ArrayList<TextQuad>()
            val limit = min(contours.size, maxCandidates)

            for (i in 0 until limit) {
                val contour = contours[i]
                if (contour.rows() < 3) continue
                val contour2f = MatOfPoint2f(*contour.toArray())
                try {
                    val rotRect = Imgproc.minAreaRect(contour2f)
                    val sside = min(rotRect.size.width, rotRect.size.height)
                    if (sside < minSide) continue

                    val rawBox = orderBoxPoints(rotRect)
                    val score = boxScoreFast(probMap, detW, detH, rawBox)
                    if (score < boxThresh) continue

                    val unclipped = unclipRotatedRect(rotRect, unclipRatio)
                    val expandedPts = orderBoxPoints(unclipped)
                    val expandedMinSide = min(unclipped.size.width, unclipped.size.height)
                    if (expandedMinSide < minSide + 2.0) continue

                    val mapped = Array(4) { idx ->
                        Point(
                            (expandedPts[idx].x / scaleX).coerceIn(0.0, origW.toDouble()),
                            (expandedPts[idx].y / scaleY).coerceIn(0.0, origH.toDouble())
                        )
                    }
                    results.add(TextQuad(mapped, score))
                } finally {
                    contour2f.release()
                }
            }

            // Sort top-to-bottom, then left-to-right (reading order)
            results.sortWith { a, b ->
                val ay = a.points[0].y
                val by = b.points[0].y
                val rowThreshold = 12.0
                if (kotlin.math.abs(ay - by) < rowThreshold) {
                    a.points[0].x.compareTo(b.points[0].x)
                } else {
                    ay.compareTo(by)
                }
            }
            return results
        } finally {
            contours.forEach { it.release() }
            probMat.release()
            binaryMat.release()
            hierarchy.release()
        }
    }

    private fun orderBoxPoints(rect: RotatedRect): Array<Point> {
        val pts = Array(4) { Point() }
        rect.points(pts)
        val sortedByX = pts.sortedBy { it.x }
        val left = sortedByX.take(2).sortedBy { it.y }
        val right = sortedByX.drop(2).sortedBy { it.y }
        // top-left, top-right, bottom-right, bottom-left
        return arrayOf(left[0], right[0], right[1], left[1])
    }

    private fun unclipRotatedRect(rect: RotatedRect, unclipRatio: Double): RotatedRect {
        val w = rect.size.width
        val h = rect.size.height
        val area = w * h
        val perimeter = 2.0 * (w + h)
        val distance = if (perimeter > 0.0) (area * unclipRatio / perimeter) else 0.0
        // Slightly more horizontal margin keeps Vietnamese accents & trailing letters intact
        return RotatedRect(
            rect.center,
            org.opencv.core.Size(w + distance * 2.1, h + distance * 1.9),
            rect.angle
        )
    }

    private fun boxScoreFast(probMap: FloatArray, detW: Int, detH: Int, box: Array<Point>): Float {
        var minX = detW - 1
        var maxX = 0
        var minY = detH - 1
        var maxY = 0
        for (p in box) {
            minX = min(minX, p.x.toInt())
            maxX = max(maxX, p.x.toInt())
            minY = min(minY, p.y.toInt())
            maxY = max(maxY, p.y.toInt())
        }
        minX = minX.coerceIn(0, detW - 1)
        maxX = maxX.coerceIn(0, detW - 1)
        minY = minY.coerceIn(0, detH - 1)
        maxY = maxY.coerceIn(0, detH - 1)

        var sum = 0.0
        var count = 0
        for (y in minY..maxY) {
            val rowOffset = y * detW
            for (x in minX..maxX) {
                sum += probMap[rowOffset + x]
                count++
            }
        }
        return if (count > 0) (sum / count).toFloat() else 0f
    }

    fun edgeLength(a: Point, b: Point): Double = hypot(a.x - b.x, a.y - b.y)
}
