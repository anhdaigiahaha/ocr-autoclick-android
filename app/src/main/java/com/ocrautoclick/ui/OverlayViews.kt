package com.ocrautoclick.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import com.ocrautoclick.model.OcrBox
import com.ocrautoclick.model.RegionF
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Interactive full-screen crosshair picker for adding CLICK_POINT / LONG_PRESS steps. */
@SuppressLint("ViewConstructor")
class CrosshairPickerView(
    context: Context,
    private val onConfirm: (normX: Float, normY: Float) -> Unit,
    private val onCancel: () -> Unit
) : View(context) {

    private var px = -1f
    private var py = -1f

    private val dimPaint = Paint().apply { color = Color.argb(95, 0, 0, 0) }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        strokeWidth = 3f
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        color = Color.parseColor("#10B981")
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F59E0B")
    }
    private val btnOkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#059669")
    }
    private val btnCancelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#DC2626")
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 38f
        textAlign = Paint.Align.CENTER
    }
    private val okRect = RectF()
    private val cancelRect = RectF()

    override fun onDraw(canvas: Canvas) {
        if (px < 0f || py < 0f) {
            px = width / 2f
            py = height / 2f
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dimPaint)
        canvas.drawLine(0f, py, width.toFloat(), py, linePaint)
        canvas.drawLine(px, 0f, px, height.toFloat(), linePaint)
        canvas.drawCircle(px, py, 44f, ringPaint)
        canvas.drawCircle(px, py, 10f, dotPaint)

        val coord = "Chạm để đặt điểm • (${(px / width * 100).toInt()}%, ${(py / height * 100).toInt()}%)"
        canvas.drawText(coord, width / 2f, 110f, textPaint)

        val btnW = width * 0.36f
        val btnH = 112f
        val bottomY = height - 150f
        cancelRect.set(width * 0.08f, bottomY, width * 0.08f + btnW, bottomY + btnH)
        okRect.set(width * 0.56f, bottomY, width * 0.56f + btnW, bottomY + btnH)

        canvas.drawRoundRect(cancelRect, 24f, 24f, btnCancelPaint)
        canvas.drawRoundRect(okRect, 24f, 24f, btnOkPaint)
        canvas.drawText("Hủy", cancelRect.centerX(), cancelRect.centerY() + 14f, textPaint)
        canvas.drawText("Thêm Click", okRect.centerX(), okRect.centerY() + 14f, textPaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                if (cancelRect.contains(event.x, event.y)) {
                    onCancel()
                    return true
                }
                if (okRect.contains(event.x, event.y)) {
                    val nx = (px / width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    val ny = (py / height.coerceAtLeast(1)).coerceIn(0f, 1f)
                    onConfirm(nx, ny)
                    return true
                }
                px = event.x
                py = event.y
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (!cancelRect.contains(event.x, event.y) && !okRect.contains(event.x, event.y)) {
                    px = event.x
                    py = event.y
                    invalidate()
                }
            }
        }
        return true
    }
}

/** Interactive drag-to-select rectangle overlay used to crop image templates or define ROI regions. */
@SuppressLint("ViewConstructor")
class RegionCropOverlayView(
    context: Context,
    private val title: String = "Kéo để chọn vùng cắt ảnh mẫu",
    private val onRegionSelected: (RegionF) -> Unit,
    private val onCancel: () -> Unit
) : View(context) {

    private var startX = 0f
    private var startY = 0f
    private var endX = 0f
    private var endY = 0f
    private var hasSelection = false

    private val dimPaint = Paint().apply { color = Color.argb(115, 0, 0, 0) }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f
        color = Color.parseColor("#38BDF8")
    }
    private val clearFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(40, 56, 189, 248)
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 36f
        textAlign = Paint.Align.CENTER
    }
    private val btnCancelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#DC2626")
    }
    private val btnOkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#059669")
    }
    private val cancelRect = RectF()
    private val okRect = RectF()

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dimPaint)
        canvas.drawText(title, width / 2f, 108f, textPaint)

        if (hasSelection) {
            val r = RectF(min(startX, endX), min(startY, endY), max(startX, endX), max(startY, endY))
            canvas.drawRect(r, clearFill)
            canvas.drawRect(r, borderPaint)
        }

        val btnW = width * 0.36f
        val btnH = 112f
        val bottomY = height - 150f
        cancelRect.set(width * 0.08f, bottomY, width * 0.08f + btnW, bottomY + btnH)
        okRect.set(width * 0.56f, bottomY, width * 0.56f + btnW, bottomY + btnH)

        canvas.drawRoundRect(cancelRect, 24f, 24f, btnCancelPaint)
        canvas.drawText("Hủy", cancelRect.centerX(), cancelRect.centerY() + 14f, textPaint)
        if (hasSelection) {
            canvas.drawRoundRect(okRect, 24f, 24f, btnOkPaint)
            canvas.drawText("Lưu vùng", okRect.centerX(), okRect.centerY() + 14f, textPaint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                if (cancelRect.contains(event.x, event.y)) {
                    onCancel()
                    return true
                }
                if (hasSelection && okRect.contains(event.x, event.y)) {
                    val l = min(startX, endX) / width.coerceAtLeast(1)
                    val t = min(startY, endY) / height.coerceAtLeast(1)
                    val r = max(startX, endX) / width.coerceAtLeast(1)
                    val b = max(startY, endY) / height.coerceAtLeast(1)
                    val region = RegionF(l, t, r, b).normalized()
                    if (region.isValid()) onRegionSelected(region) else onCancel()
                    return true
                }
                startX = event.x
                startY = event.y
                endX = event.x
                endY = event.y
                hasSelection = false
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                endX = event.x
                endY = event.y
                hasSelection = abs(endX - startX) > 20f && abs(endY - startY) > 20f
                invalidate()
            }
        }
        return true
    }
}

/** Shows recognized OCR boxes directly over the live screen; tapping any box creates an OCR_CLICK step. */
@SuppressLint("ViewConstructor")
class OcrResultsOverlayView(
    context: Context,
    private val boxes: List<OcrBox>,
    private val inferenceMs: Long,
    private val onBoxPicked: (OcrBox) -> Unit,
    private val onDismiss: () -> Unit
) : View(context) {

    private val dimPaint = Paint().apply { color = Color.argb(65, 0, 0, 0) }
    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
        color = Color.parseColor("#10B981")
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(45, 16, 185, 129)
    }
    private val labelBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(220, 15, 23, 42)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 28f
    }
    private val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 34f
        textAlign = Paint.Align.CENTER
    }
    private val closeRect = RectF()
    private val closePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#DC2626")
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dimPaint)
        canvas.drawRoundRect(RectF(40f, 56f, width - 40f, 134f), 22f, 22f, labelBgPaint)
        canvas.drawText(
            "Tìm thấy ${boxes.size} vùng chữ (${inferenceMs}ms) • Chạm chữ để thêm OCR Click",
            width / 2f,
            106f,
            headerPaint
        )

        for (box in boxes) {
            val r = RectF(box.left, box.top, box.right, box.bottom)
            canvas.drawRect(r, fillPaint)
            canvas.drawRect(r, boxPaint)
            val txt = "${box.text} ${(box.confidence * 100).toInt()}%"
            val tw = labelPaint.measureText(txt)
            val topY = (r.top - 36f).coerceAtLeast(145f)
            canvas.drawRoundRect(
                RectF(r.left, topY, (r.left + tw + 12f).coerceAtMost(width.toFloat()), topY + 34f),
                6f, 6f, labelBgPaint
            )
            canvas.drawText(txt, r.left + 6f, topY + 26f, labelPaint)
        }

        closeRect.set(width / 2f - 180f, height - 150f, width / 2f + 180f, height - 52f)
        canvas.drawRoundRect(closeRect, 24f, 24f, closePaint)
        canvas.drawText("Đóng lớp phủ", closeRect.centerX(), closeRect.centerY() + 12f, headerPaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP) {
            if (closeRect.contains(event.x, event.y)) {
                onDismiss()
                return true
            }
            val hit = boxes.firstOrNull {
                event.x in it.left..it.right && event.y in it.top..it.bottom
            }
            if (hit != null) {
                onBoxPicked(hit)
            } else {
                onDismiss()
            }
        }
        return true
    }
}

/** Non-touchable transient ripple shown at the point of an automated tap. */
class TapRippleView(context: Context, private val tapX: Float, private val tapY: Float) : View(context) {
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        color = Color.parseColor("#38BDF8")
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(90, 56, 189, 248)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawCircle(tapX, tapY, 34f, fill)
        canvas.drawCircle(tapX, tapY, 44f, ring)
    }
}
