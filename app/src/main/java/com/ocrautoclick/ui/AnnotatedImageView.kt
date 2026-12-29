package com.ocrautoclick.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.ocrautoclick.model.ImageMatchResult
import com.ocrautoclick.model.OcrBox
import kotlin.math.min

/**
 * Displays a bitmap with optional OCR bounding boxes and OpenCV template match rectangles.
 * Supports tapping on any OCR box to inspect or create a step.
 */
class AnnotatedImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var bitmap: Bitmap? = null
    private var ocrBoxes: List<OcrBox> = emptyList()
    private var matchResult: ImageMatchResult? = null
    private var selectedIndex: Int = -1

    private val drawMatrix = Matrix()
    private val imageRect = RectF()

    var onBoxTapped: ((OcrBox, Int) -> Unit)? = null

    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = Color.parseColor("#10B981")
    }
    private val selectedBoxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f
        color = Color.parseColor("#F59E0B")
    }
    private val matchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        color = Color.parseColor("#EF4444")
    }
    private val labelBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(205, 15, 23, 42)
    }
    private val labelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 26f
    }

    fun setImageAndResults(
        bmp: Bitmap?,
        boxes: List<OcrBox> = emptyList(),
        match: ImageMatchResult? = null
    ) {
        bitmap = bmp
        ocrBoxes = boxes
        matchResult = match
        selectedIndex = -1
        invalidate()
    }

    fun highlightBox(index: Int) {
        selectedIndex = index
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bmp = bitmap ?: return
        if (width == 0 || height == 0 || bmp.isRecycled) return

        val scale = min(width.toFloat() / bmp.width, height.toFloat() / bmp.height)
        val drawW = bmp.width * scale
        val drawH = bmp.height * scale
        val offsetX = (width - drawW) / 2f
        val offsetY = (height - drawH) / 2f

        drawMatrix.reset()
        drawMatrix.postScale(scale, scale)
        drawMatrix.postTranslate(offsetX, offsetY)
        imageRect.set(offsetX, offsetY, offsetX + drawW, offsetY + drawH)

        canvas.drawBitmap(bmp, drawMatrix, null)

        ocrBoxes.forEachIndexed { idx, box ->
            val r = RectF(
                offsetX + box.left * scale,
                offsetY + box.top * scale,
                offsetX + box.right * scale,
                offsetY + box.bottom * scale
            )
            canvas.drawRect(r, if (idx == selectedIndex) selectedBoxPaint else boxPaint)
            val label = "${box.text} (${(box.confidence * 100).toInt()}%)"
            val textW = labelTextPaint.measureText(label)
            val bgTop = (r.top - 32f).coerceAtLeast(offsetY)
            canvas.drawRoundRect(
                RectF(r.left, bgTop, (r.left + textW + 12f).coerceAtMost(width.toFloat()), bgTop + 30f),
                6f, 6f, labelBgPaint
            )
            canvas.drawText(label, r.left + 6f, bgTop + 23f, labelTextPaint)
        }

        matchResult?.let { m ->
            val r = RectF(
                offsetX + m.left * scale,
                offsetY + m.top * scale,
                offsetX + m.right * scale,
                offsetY + m.bottom * scale
            )
            canvas.drawRect(r, matchPaint)
            val label = "Khớp ${(m.score * 100).toInt()}% (x${"%.2f".format(m.scale)})"
            val textW = labelTextPaint.measureText(label)
            val bgTop = (r.top - 36f).coerceAtLeast(offsetY)
            canvas.drawRoundRect(
                RectF(r.left, bgTop, (r.left + textW + 14f).coerceAtMost(width.toFloat()), bgTop + 32f),
                6f, 6f, matchPaint
            )
            canvas.drawText(label, r.left + 7f, bgTop + 24f, labelTextPaint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP && ocrBoxes.isNotEmpty() && bitmap != null) {
            val bmp = bitmap!!
            val scale = min(width.toFloat() / bmp.width, height.toFloat() / bmp.height)
            val offsetX = (width - bmp.width * scale) / 2f
            val offsetY = (height - bmp.height * scale) / 2f
            val imgX = (event.x - offsetX) / scale
            val imgY = (event.y - offsetY) / scale

            val hitIdx = ocrBoxes.indexOfFirst {
                imgX in it.left..it.right && imgY in it.top..it.bottom
            }
            if (hitIdx >= 0) {
                selectedIndex = hitIdx
                invalidate()
                onBoxTapped?.invoke(ocrBoxes[hitIdx], hitIdx)
                return true
            }
        }
        return true
    }
}
