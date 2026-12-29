package com.ocrautoclick.model

import java.util.UUID

enum class ActionType(val labelVi: String, val shortLabelVi: String) {
    CLICK_POINT("Click tọa độ", "Click"),
    LONG_PRESS("Nhấn giữ tọa độ", "Giữ"),
    SWIPE("Vuốt màn hình", "Vuốt"),
    OCR_CLICK("Tìm chữ (OCR) rồi Click", "OCR Click"),
    WAIT_TEXT("Chờ chữ (OCR) xuất hiện", "Chờ chữ"),
    OCR_COMPARE_PREV("So sánh chữ/giá với lần trước", "So sánh cũ"),
    IMAGE_CLICK("Tìm hình ảnh mẫu rồi Click", "Ảnh Click"),
    DELAY("Tạm nghỉ (Delay)", "Chờ"),
    PRESS_BACK("Nhấn nút Quay lại (Back)", "Back"),
    PRESS_HOME("Nhấn nút Trang chủ (Home)", "Home")
}

enum class TextMatchMode(val labelVi: String) {
    FUZZY_NO_DIACRITICS("Thông minh (bỏ dấu & khoảng trắng)"),
    CONTAINS("Chứa từ khóa"),
    EXACT("Khớp chính xác"),
    REGEX("Biểu thức chính quy (Regex)")
}

enum class OnFailAction(val labelVi: String) {
    CONTINUE("Bỏ qua & sang bước tiếp"),
    STOP("Dừng kịch bản"),
    SKIP_NEXT("Bỏ qua bước kế tiếp"),
    JUMP_TO("Nhảy tới bước chỉ định")
}

/** Normalized rectangle in [0f..1f] screen coordinates so scripts work across screen sizes. */
data class RegionF(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    fun normalized(): RegionF {
        val l = left.coerceIn(0f, 1f)
        val t = top.coerceIn(0f, 1f)
        val r = right.coerceIn(0f, 1f)
        val b = bottom.coerceIn(0f, 1f)
        return RegionF(
            minOf(l, r),
            minOf(t, b),
            maxOf(l, r),
            maxOf(t, b)
        )
    }

    fun isValid(): Boolean {
        val n = normalized()
        return (n.right - n.left) >= 0.01f && (n.bottom - n.top) >= 0.01f
    }

    fun toPixelBounds(width: Int, height: Int): IntArray {
        val n = normalized()
        val x = (n.left * width).toInt().coerceIn(0, (width - 1).coerceAtLeast(0))
        val y = (n.top * height).toInt().coerceIn(0, (height - 1).coerceAtLeast(0))
        val r = (n.right * width).toInt().coerceIn(x + 1, width.coerceAtLeast(x + 1))
        val b = (n.bottom * height).toInt().coerceIn(y + 1, height.coerceAtLeast(y + 1))
        return intArrayOf(x, y, (r - x).coerceAtLeast(1), (b - y).coerceAtLeast(1))
    }

    fun formatPercent(): String =
        "${(left * 100).toInt()}%, ${(top * 100).toInt()}% → ${(right * 100).toInt()}%, ${(bottom * 100).toInt()}%"
}

data class PointNorm(val x: Float, val y: Float)

data class MacroStep(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val type: ActionType = ActionType.CLICK_POINT,
    val enabled: Boolean = true,
    val delayBeforeMs: Long = 100L,
    val delayAfterMs: Long = 400L,
    val timeoutMs: Long = 6000L,
    // Coordinates normalized in 0..1 relative to screen dimensions
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val endX: Float = 0.5f,
    val endY: Float = 0.3f,
    val swipeDurationMs: Long = 350L,
    val holdDurationMs: Long = 700L,
    // OCR settings
    val targetText: String = "",
    val matchMode: TextMatchMode = TextMatchMode.FUZZY_NO_DIACRITICS,
    val caseSensitive: Boolean = false,
    val minConfidence: Float = 0.45f,
    // Image template matching settings
    val templateFileName: String = "",
    val matchThreshold: Float = 0.80f,
    val multiScale: Boolean = false,
    // Optional region of interest for OCR / image search
    val searchRegion: RegionF? = null,
    // Offset applied to found OCR/image center (in screen pixels)
    val clickOffsetX: Int = 0,
    val clickOffsetY: Int = 0,
    // Compare-with-previous settings
    val compareKey: String = "gia_1",
    val numbersOnly: Boolean = false,
    val onTrue: OnFailAction = OnFailAction.CONTINUE,
    val onTrueJumpStepIndex: Int = 0,
    // Failure handling (also used as "same as previous" branch for OCR_COMPARE_PREV)
    val onFail: OnFailAction = OnFailAction.CONTINUE,
    val jumpStepIndex: Int = 0
) {
    fun displayTitle(): String {
        if (name.isNotBlank()) return name
        return when (type) {
            ActionType.CLICK_POINT -> "Click (${(x * 100).toInt()}%, ${(y * 100).toInt()}%)"
            ActionType.LONG_PRESS -> "Nhấn giữ ${holdDurationMs}ms (${(x * 100).toInt()}%, ${(y * 100).toInt()}%)"
            ActionType.SWIPE -> "Vuốt (${(x * 100).toInt()}%,${(y * 100).toInt()}%) → (${(endX * 100).toInt()}%,${(endY * 100).toInt()}%)"
            ActionType.OCR_CLICK -> "OCR Click: \"$targetText\""
            ActionType.WAIT_TEXT -> "Chờ chữ: \"$targetText\""
            ActionType.OCR_COMPARE_PREV -> "So sánh [$compareKey] với lần trước"
            ActionType.IMAGE_CLICK -> "Ảnh Click: ${templateFileName.ifBlank { "(chưa chọn)" }}"
            ActionType.DELAY -> "Nghỉ ${delayAfterMs}ms"
            ActionType.PRESS_BACK -> "Nhấn Back"
            ActionType.PRESS_HOME -> "Nhấn Home"
        }
    }

    fun summarySubtitle(): String {
        val parts = mutableListOf<String>()
        parts += type.shortLabelVi
        if (type == ActionType.OCR_CLICK || type == ActionType.WAIT_TEXT) {
            parts += "tin cậy ≥ ${(minConfidence * 100).toInt()}%"
            parts += "chờ ${timeoutMs}ms"
        } else if (type == ActionType.IMAGE_CLICK) {
            parts += "khớp ≥ ${(matchThreshold * 100).toInt()}%"
            if (multiScale) parts += "đa tỉ lệ"
            parts += "chờ ${timeoutMs}ms"
        }
        if (searchRegion != null && (type == ActionType.OCR_CLICK || type == ActionType.WAIT_TEXT || type == ActionType.IMAGE_CLICK)) {
            parts += "ROI"
        }
        if (type != ActionType.DELAY && delayAfterMs > 0) {
            parts += "sau ${delayAfterMs}ms"
        }
        if (!enabled) parts += "Đang tắt"
        return parts.joinToString(" • ")
    }
}

data class MacroScript(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Kịch bản mới",
    val description: String = "",
    /** 0 means infinite loop until manually stopped. */
    val loopCount: Int = 1,
    val loopDelayMs: Long = 500L,
    val steps: List<MacroStep> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

data class OcrBox(
    val text: String,
    val confidence: Float,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val polygon: List<PointNorm> = emptyList()
) {
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
}

data class OcrScanResult(
    val boxes: List<OcrBox>,
    val inferenceMs: Long,
    val imageWidth: Int,
    val imageHeight: Int
)

data class ImageMatchResult(
    val score: Float,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val scale: Float = 1f,
    val elapsedMs: Long = 0L
) {
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}
