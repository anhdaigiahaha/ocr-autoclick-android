package com.ocrautoclick.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import com.ocrautoclick.data.AppSettings
import com.ocrautoclick.model.OcrBox
import com.ocrautoclick.model.OcrScanResult
import com.ocrautoclick.model.PointNorm
import com.ocrautoclick.model.RegionF
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.io.File
import java.io.FileOutputStream
import java.nio.FloatBuffer
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * On-device PaddleOCR engine powered by ONNX Runtime Android.
 * Bundled default models:
 *   - det.onnx    : PP-OCRv5_mobile_det_infer (text detection, input [1,3,H,W])
 *   - rec_vi.onnx : PP-OCRv6-small-rec-vi (Vietnamese + EN/ZH/JA, input [1,3,48,W])
 *   - dict_vi.txt : 18,796-char dictionary covering full Vietnamese diacritics
 *
 * Also supports user-imported custom ONNX model triples (det.onnx, rec.onnx, dict.txt).
 */
class PaddleOcrEngine(
    private val context: Context,
    private val settings: AppSettings
) {
    private val lock = Any()
    private var ortEnv: OrtEnvironment? = null
    private var detSession: OrtSession? = null
    private var recSession: OrtSession? = null
    private var detInputName: String = "x"
    private var recInputName: String = "x"
    private var decoder: CtcDecoder? = null
    private var loadedSignature: String = ""

    val modelDir: File
        get() = File(context.filesDir, "models").also { it.mkdirs() }

    val customModelDir: File
        get() = File(context.filesDir, "models_custom").also { it.mkdirs() }

    fun activeModelLabel(): String {
        return if (settings.useCustomModel && hasCustomModelFiles()) {
            "Model tùy chỉnh (models_custom)"
        } else {
            "PP-OCRv5 Det + PP-OCRv6 VI Rec (tích hợp sẵn)"
        }
    }

    fun hasCustomModelFiles(): Boolean =
        File(customModelDir, "det.onnx").exists() &&
            File(customModelDir, "rec.onnx").exists() &&
            File(customModelDir, "dict.txt").exists()

    fun release() {
        synchronized(lock) {
            try { detSession?.close() } catch (_: Exception) {}
            try { recSession?.close() } catch (_: Exception) {}
            detSession = null
            recSession = null
            decoder = null
            loadedSignature = ""
        }
    }

    private fun ensureInitializedLocked() {
        val useCustom = settings.useCustomModel && hasCustomModelFiles()
        val threads = settings.ocrThreads.coerceIn(1, 8)
        val sig = "$useCustom|$threads"
        if (detSession != null && recSession != null && decoder != null && sig == loadedSignature) {
            return
        }

        release()

        val detFile: File
        val recFile: File
        val dictFile: File

        if (useCustom) {
            detFile = File(customModelDir, "det.onnx")
            recFile = File(customModelDir, "rec.onnx")
            dictFile = File(customModelDir, "dict.txt")
        } else {
            detFile = ensureAssetCopied("models/det.onnx", File(modelDir, "det.onnx"))
            recFile = ensureAssetCopied("models/rec_vi.onnx", File(modelDir, "rec_vi.onnx"))
            dictFile = ensureAssetCopied("models/dict_vi.txt", File(modelDir, "dict_vi.txt"))
        }

        val env = ortEnv ?: OrtEnvironment.getEnvironment().also { ortEnv = it }
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(threads)
            setInterOpNumThreads(1)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
        }

        Log.i(TAG, "Loading OCR models (custom=$useCustom, threads=$threads)")
        val det = env.createSession(detFile.absolutePath, opts)
        val rec = env.createSession(recFile.absolutePath, opts)
        opts.close()

        val dictLines = CtcDecoder.loadDictionary(dictFile.readText(Charsets.UTF_8))

        detSession = det
        recSession = rec
        detInputName = det.inputNames.firstOrNull() ?: "x"
        recInputName = rec.inputNames.firstOrNull() ?: "x"
        decoder = CtcDecoder(dictLines)
        loadedSignature = sig
        Log.i(TAG, "OCR ready: dict=${dictLines.size} chars, detIn=$detInputName, recIn=$recInputName")
    }

    private fun ensureAssetCopied(assetPath: String, target: File): File {
        if (target.exists() && target.length() > 1024) {
            return target
        }
        target.parentFile?.mkdirs()
        context.assets.open(assetPath).use { input ->
            FileOutputStream(target).use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
            }
        }
        return target
    }

    /**
     * Runs full detection + recognition on [bitmap], optionally restricted to [region].
     * Returned [OcrBox] coordinates are in the full [bitmap] coordinate space.
     */
    fun recognize(
        bitmap: Bitmap,
        region: RegionF? = null,
        maxDetSide: Int = settings.detMaxSide
    ): OcrScanResult {
        val startMs = SystemClock.elapsedRealtime()
        val roi = region?.toPixelBounds(bitmap.width, bitmap.height)
            ?: intArrayOf(0, 0, bitmap.width, bitmap.height)
        val roiX = roi[0]
        val roiY = roi[1]
        val roiW = roi[2]
        val roiH = roi[3]

        val cropped = if (roiX == 0 && roiY == 0 && roiW == bitmap.width && roiH == bitmap.height) {
            bitmap
        } else {
            Bitmap.createBitmap(bitmap, roiX, roiY, roiW, roiH)
        }

        val srcRgba = Mat()
        val srcBgr = Mat()
        try {
            synchronized(lock) {
                ensureInitializedLocked()
                val env = ortEnv!!
                val det = detSession!!
                val rec = recSession!!
                val dec = decoder!!

                Utils.bitmapToMat(cropped, srcRgba)
                Imgproc.cvtColor(srcRgba, srcBgr, Imgproc.COLOR_RGBA2BGR)

                val quads = runDetection(env, det, srcBgr, maxDetSide.coerceIn(320, 1600))
                val boxes = ArrayList<OcrBox>(quads.size)

                for (quad in quads) {
                    val cropMat = warpQuadCrop(srcBgr, quad.points) ?: continue
                    try {
                        val decoded = runRecognition(env, rec, dec, cropMat)
                        if (decoded.text.isNotBlank()) {
                            var minX = Float.MAX_VALUE
                            var minY = Float.MAX_VALUE
                            var maxX = 0f
                            var maxY = 0f
                            val poly = ArrayList<PointNorm>(4)
                            for (p in quad.points) {
                                val gx = (roiX + p.x.toFloat()).coerceIn(0f, bitmap.width.toFloat())
                                val gy = (roiY + p.y.toFloat()).coerceIn(0f, bitmap.height.toFloat())
                                minX = min(minX, gx)
                                minY = min(minY, gy)
                                maxX = max(maxX, gx)
                                maxY = max(maxY, gy)
                                poly.add(PointNorm(gx, gy))
                            }
                            boxes.add(
                                OcrBox(
                                    text = decoded.text,
                                    confidence = decoded.confidence,
                                    left = minX,
                                    top = minY,
                                    right = maxX,
                                    bottom = maxY,
                                    polygon = poly
                                )
                            )
                        }
                    } finally {
                        cropMat.release()
                    }
                }

                val elapsed = SystemClock.elapsedRealtime() - startMs
                return OcrScanResult(
                    boxes = boxes,
                    inferenceMs = elapsed,
                    imageWidth = bitmap.width,
                    imageHeight = bitmap.height
                )
            }
        } finally {
            srcRgba.release()
            srcBgr.release()
            if (cropped !== bitmap) cropped.recycle()
        }
    }

    private fun runDetection(
        env: OrtEnvironment,
        session: OrtSession,
        bgr: Mat,
        maxSide: Int
    ): List<TextQuad> {
        val origW = bgr.cols()
        val origH = bgr.rows()
        if (origW < 4 || origH < 4) return emptyList()

        val longSide = max(origW, origH).toFloat()
        val ratio = if (longSide > maxSide) maxSide / longSide else 1.0f

        var resizeW = ((origW * ratio).roundToInt() / 32) * 32
        var resizeH = ((origH * ratio).roundToInt() / 32) * 32
        if (resizeW < 32) resizeW = 32
        if (resizeH < 32) resizeH = 32

        val scaleX = resizeW.toFloat() / origW.toFloat()
        val scaleY = resizeH.toFloat() / origH.toFloat()

        val resized = Mat()
        try {
            Imgproc.resize(bgr, resized, Size(resizeW.toDouble(), resizeH.toDouble()))
            val hw = resizeW * resizeH
            val bytes = ByteArray(hw * 3)
            resized.get(0, 0, bytes)

            // PaddleOCR det normalization (BGR channel order after cv2.imread)
            val inputData = FloatArray(3 * hw)
            val mean0 = 0.485f; val mean1 = 0.456f; val mean2 = 0.406f
            val std0 = 0.229f; val std1 = 0.224f; val std2 = 0.225f
            val inv255 = 1f / 255f

            var p = 0
            for (i in 0 until hw) {
                val b = (bytes[p].toInt() and 0xFF) * inv255
                val g = (bytes[p + 1].toInt() and 0xFF) * inv255
                val r = (bytes[p + 2].toInt() and 0xFF) * inv255
                inputData[i] = (b - mean0) / std0
                inputData[hw + i] = (g - mean1) / std1
                inputData[2 * hw + i] = (r - mean2) / std2
                p += 3
            }

            val shape = longArrayOf(1, 3, resizeH.toLong(), resizeW.toLong())
            OnnxTensor.createTensor(env, FloatBuffer.wrap(inputData), shape).use { tensor ->
                session.run(mapOf(detInputName to tensor)).use { results ->
                    val outTensor = results[0] as OnnxTensor
                    val buf = outTensor.floatBuffer
                    val probMap = FloatArray(hw)
                    buf.rewind()
                    val toRead = min(probMap.size, buf.remaining())
                    buf.get(probMap, 0, toRead)

                    return DbPostProcessor.extractBoxes(
                        probMap = probMap,
                        detW = resizeW,
                        detH = resizeH,
                        origW = origW,
                        origH = origH,
                        scaleX = scaleX,
                        scaleY = scaleY,
                        pixelThresh = 0.30f,
                        boxThresh = 0.45f,
                        unclipRatio = 1.6
                    )
                }
            }
        } finally {
            resized.release()
        }
    }

    private fun warpQuadCrop(bgr: Mat, pts: Array<Point>): Mat? {
        val wTop = DbPostProcessor.edgeLength(pts[0], pts[1])
        val wBot = DbPostProcessor.edgeLength(pts[3], pts[2])
        val hLeft = DbPostProcessor.edgeLength(pts[0], pts[3])
        val hRight = DbPostProcessor.edgeLength(pts[1], pts[2])

        val cropW = max(wTop, wBot).roundToInt().coerceAtLeast(1)
        val cropH = max(hLeft, hRight).roundToInt().coerceAtLeast(1)
        if (cropW < 3 || cropH < 3) return null

        val src = MatOfPoint2f(*pts)
        val dst = MatOfPoint2f(
            Point(0.0, 0.0),
            Point(cropW.toDouble(), 0.0),
            Point(cropW.toDouble(), cropH.toDouble()),
            Point(0.0, cropH.toDouble())
        )
        val transform = Imgproc.getPerspectiveTransform(src, dst)
        val warped = Mat()
        try {
            Imgproc.warpPerspective(
                bgr,
                warped,
                transform,
                Size(cropW.toDouble(), cropH.toDouble()),
                Imgproc.INTER_CUBIC,
                org.opencv.core.Core.BORDER_REPLICATE
            )
            // Rotate vertical text crops 90 degrees counter-clockwise
            return if (warped.rows() >= warped.cols() * 1.5) {
                val rotated = Mat()
                org.opencv.core.Core.rotate(warped, rotated, org.opencv.core.Core.ROTATE_90_COUNTERCLOCKWISE)
                warped.release()
                rotated
            } else {
                warped
            }
        } finally {
            src.release()
            dst.release()
            transform.release()
        }
    }

    private fun runRecognition(
        env: OrtEnvironment,
        session: OrtSession,
        dec: CtcDecoder,
        cropBgr: Mat
    ): DecodedText {
        val targetH = REC_IMG_HEIGHT
        val ratio = cropBgr.cols().toFloat() / cropBgr.rows().toFloat().coerceAtLeast(1f)
        val targetW = ceil(targetH * ratio).toInt().coerceIn(8, REC_MAX_WIDTH)

        val resized = Mat()
        try {
            Imgproc.resize(cropBgr, resized, Size(targetW.toDouble(), targetH.toDouble()))
            val hw = targetW * targetH
            val bytes = ByteArray(hw * 3)
            resized.get(0, 0, bytes)

            // PaddleOCR rec normalization: (x / 255.0 - 0.5) / 0.5 = x / 127.5 - 1.0
            val inputData = FloatArray(3 * hw)
            val inv1275 = 1f / 127.5f
            var p = 0
            for (i in 0 until hw) {
                inputData[i] = (bytes[p].toInt() and 0xFF) * inv1275 - 1f
                inputData[hw + i] = (bytes[p + 1].toInt() and 0xFF) * inv1275 - 1f
                inputData[2 * hw + i] = (bytes[p + 2].toInt() and 0xFF) * inv1275 - 1f
                p += 3
            }

            val shape = longArrayOf(1, 3, targetH.toLong(), targetW.toLong())
            OnnxTensor.createTensor(env, FloatBuffer.wrap(inputData), shape).use { tensor ->
                session.run(mapOf(recInputName to tensor)).use { results ->
                    val outTensor = results[0] as OnnxTensor
                    val outShape = outTensor.info.shape
                    if (outShape.size != 3) return DecodedText("", 0f)
                    val timeSteps = outShape[1].toInt()
                    val numClasses = outShape[2].toInt()
                    val buf = outTensor.floatBuffer
                    buf.rewind()
                    val matrix = Array(timeSteps) {
                        FloatArray(numClasses).also { row -> buf.get(row) }
                    }
                    return dec.decode(matrix)
                }
            }
        } finally {
            resized.release()
        }
    }

    companion object {
        private const val TAG = "PaddleOcrEngine"
        const val REC_IMG_HEIGHT = 48
        const val REC_MAX_WIDTH = 1280
    }
}
