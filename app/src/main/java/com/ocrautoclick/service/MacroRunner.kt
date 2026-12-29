package com.ocrautoclick.service

import android.content.Context
import android.graphics.Bitmap
import com.ocrautoclick.data.AppSettings
import com.ocrautoclick.data.TemplateStore
import com.ocrautoclick.model.ActionType
import com.ocrautoclick.model.ImageMatchResult
import com.ocrautoclick.model.MacroScript
import com.ocrautoclick.model.MacroStep
import com.ocrautoclick.model.OcrBox
import com.ocrautoclick.model.OnFailAction
import com.ocrautoclick.ocr.ImageTemplateMatcher
import com.ocrautoclick.ocr.PaddleOcrEngine
import com.ocrautoclick.ocr.TextMatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

enum class RunnerStatus { IDLE, RUNNING, PAUSED }

data class RunnerState(
    val status: RunnerStatus = RunnerStatus.IDLE,
    val scriptName: String = "",
    val currentLoop: Int = 0,
    val totalLoops: Int = 1,
    val currentStepIndex: Int = -1,
    val totalSteps: Int = 0,
    val message: String = "Sẵn sàng"
)

data class LogEntry(val timestamp: String, val level: String, val message: String)

/** Abstraction allowing deterministic JVM unit testing of [MacroRunner] without Android services. */
interface MacroExecutionDriver {
    fun screenSize(): Pair<Int, Int>
    suspend fun tap(x: Float, y: Float, holdMs: Long): Boolean
    suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): Boolean
    fun pressBack(): Boolean
    fun pressHome(): Boolean
    suspend fun findTextOnScreen(step: MacroStep): OcrBox?
    suspend fun readTextInRegion(step: MacroStep): String? = null
    suspend fun findTemplateOnScreen(step: MacroStep): ImageMatchResult?
    fun randomOffsetPx(): Int
    fun pollIntervalMs(): Long
    fun onTapVisual(x: Float, y: Float) {}
}

class MacroRunner(
    private val context: Context? = null,
    private val ocrEngine: PaddleOcrEngine? = null,
    private val templateStore: TemplateStore? = null,
    private val settings: AppSettings? = null,
    private val customDriver: MacroExecutionDriver? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
) {
    private var job: Job? = null
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)
    private val memoryValues = mutableMapOf<String, String>()

    private val _state = MutableStateFlow(RunnerState())
    val state: StateFlow<RunnerState> = _state.asStateFlow()

    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs.asStateFlow()

    /** Optional UI hook to show a brief ripple circle where a gesture occurred. */
    var tapFeedbackListener: ((x: Float, y: Float) -> Unit)? = null

    /** Optional UI hook to hide floating overlays briefly while taking a screenshot. */
    var overlayVisibilityHook: ((visible: Boolean) -> Unit)? = null

    fun isRunning(): Boolean = _state.value.status != RunnerStatus.IDLE

    fun log(message: String, level: String = "INFO") {
        val entry = LogEntry(timeFmt.format(Date()), level, message)
        val current = _logs.value
        val next = if (current.size >= MAX_LOGS) current.drop(1) + entry else current + entry
        _logs.value = next
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }

    fun start(script: MacroScript) {
        if (script.steps.none { it.enabled }) {
            log("Kịch bản \"${script.name}\" không có bước nào đang bật.", "WARN")
            _state.value = RunnerState(message = "Không có bước nào đang bật")
            return
        }
        stop()
        val driver = customDriver ?: createAndroidDriver()
        job = scope.launch {
            runLoop(script, driver)
        }
    }

    fun togglePause() {
        val cur = _state.value
        if (cur.status == RunnerStatus.RUNNING) {
            _state.value = cur.copy(status = RunnerStatus.PAUSED, message = "Đang tạm dừng")
            log("Tạm dừng kịch bản")
        } else if (cur.status == RunnerStatus.PAUSED) {
            _state.value = cur.copy(status = RunnerStatus.RUNNING, message = "Tiếp tục chạy...")
            log("Tiếp tục chạy kịch bản")
        }
    }

    fun stop(reason: String = "Đã dừng") {
        job?.cancel()
        job = null
        if (_state.value.status != RunnerStatus.IDLE || _state.value.message != reason) {
            _state.value = RunnerState(status = RunnerStatus.IDLE, message = reason)
            log(reason)
        }
    }

    internal suspend fun runLoop(script: MacroScript, driver: MacroExecutionDriver) {
        val steps = script.steps
        val maxLoops = script.loopCount
        var loop = 0
        memoryValues.clear()

        log("Bắt đầu kịch bản: \"${script.name}\" (${steps.count { it.enabled }} bước, lặp=${if (maxLoops == 0) "vô hạn" else maxLoops})")
        _state.value = RunnerState(
            status = RunnerStatus.RUNNING,
            scriptName = script.name,
            currentLoop = 1,
            totalLoops = maxLoops,
            currentStepIndex = 0,
            totalSteps = steps.size,
            message = "Đang khởi động..."
        )

        try {
            while (scope.isActive && (maxLoops == 0 || loop < maxLoops)) {
                loop++
                var idx = 0
                var aborted = false

                while (scope.isActive && idx < steps.size) {
                    waitIfPaused()
                    val step = steps[idx]
                    if (!step.enabled) {
                        idx++
                        continue
                    }

                    _state.value = _state.value.copy(
                        currentLoop = loop,
                        currentStepIndex = idx,
                        message = "Lặp $loop • B${idx + 1}/${steps.size}: ${step.displayTitle()}"
                    )

                    if (step.delayBeforeMs > 0) {
                        delay(step.delayBeforeMs)
                        waitIfPaused()
                    }

                    if (step.type == ActionType.OCR_COMPARE_PREV) {
                        val raw = driver.readTextInRegion(step)
                        if (raw.isNullOrBlank()) {
                            log("B${idx + 1} [${step.compareKey}] Không đọc được chữ/số trong vùng chọn", "WARN")
                            val action = step.onFail
                            when (action) {
                                OnFailAction.STOP -> { aborted = true; break }
                                OnFailAction.SKIP_NEXT -> { idx += 2; continue }
                                OnFailAction.JUMP_TO -> { idx = step.jumpStepIndex.coerceIn(0, steps.size - 1); continue }
                                OnFailAction.CONTINUE -> {}
                            }
                        } else {
                            val currentVal = if (step.numbersOnly) {
                                raw.filter { it.isDigit() }
                            } else {
                                TextMatcher.normalizeFuzzy(raw, caseSensitive = step.caseSensitive)
                            }
                            val key = step.compareKey.ifBlank { "default" }
                            val prev = memoryValues[key]
                            memoryValues[key] = currentVal

                            if (prev == null) {
                                log("B${idx + 1} [$key] Lưu giá trị ban đầu: \"$currentVal\" (gốc: \"$raw\")")
                            } else if (currentVal != prev) {
                                log("B${idx + 1} [$key] KHÁC lần trước: \"$prev\" → \"$currentVal\"")
                                when (step.onTrue) {
                                    OnFailAction.STOP -> { aborted = true; break }
                                    OnFailAction.SKIP_NEXT -> { idx += 2; continue }
                                    OnFailAction.JUMP_TO -> { idx = step.onTrueJumpStepIndex.coerceIn(0, steps.size - 1); continue }
                                    OnFailAction.CONTINUE -> {}
                                }
                            } else {
                                log("B${idx + 1} [$key] GIỐNG lần trước: \"$currentVal\"")
                                when (step.onFail) {
                                    OnFailAction.STOP -> { aborted = true; break }
                                    OnFailAction.SKIP_NEXT -> { idx += 2; continue }
                                    OnFailAction.JUMP_TO -> { idx = step.jumpStepIndex.coerceIn(0, steps.size - 1); continue }
                                    OnFailAction.CONTINUE -> {}
                                }
                            }
                        }
                        if (step.delayAfterMs > 0) delay(step.delayAfterMs)
                        idx++
                        continue
                    }

                    val ok = executeStep(step, idx, driver)
                    if (!ok) {
                        log("Bước ${idx + 1} thất bại: ${step.displayTitle()}", "WARN")
                        when (step.onFail) {
                            OnFailAction.STOP -> {
                                log("Dừng kịch bản theo cấu hình onFail=STOP", "WARN")
                                aborted = true
                                break
                            }
                            OnFailAction.SKIP_NEXT -> {
                                idx += 2
                                continue
                            }
                            OnFailAction.JUMP_TO -> {
                                val target = step.jumpStepIndex.coerceIn(0, steps.size - 1)
                                idx = target
                                continue
                            }
                            OnFailAction.CONTINUE -> {
                                // fall through to idx++
                            }
                        }
                    }

                    if (step.delayAfterMs > 0 && step.type != ActionType.DELAY) {
                        delay(step.delayAfterMs)
                    }
                    idx++
                }

                if (aborted) break
                if (maxLoops == 0 || loop < maxLoops) {
                    if (script.loopDelayMs > 0) {
                        delay(script.loopDelayMs)
                    }
                }
            }
            _state.value = RunnerState(status = RunnerStatus.IDLE, message = "Hoàn thành ($loop vòng)")
            log("Hoàn thành kịch bản \"${script.name}\" ($loop vòng)")
        } catch (_: CancellationException) {
            _state.value = RunnerState(status = RunnerStatus.IDLE, message = "Đã dừng")
        } catch (t: Throwable) {
            log("Lỗi khi chạy macro: ${t.message}", "ERROR")
            _state.value = RunnerState(status = RunnerStatus.IDLE, message = "Lỗi: ${t.message}")
        } finally {
            job = null
        }
    }

    private suspend fun waitIfPaused() {
        while (_state.value.status == RunnerStatus.PAUSED) {
            delay(150L)
        }
    }

    private suspend fun executeStep(step: MacroStep, idx: Int, driver: MacroExecutionDriver): Boolean {
        val (w, h) = driver.screenSize()
        val jitter = driver.randomOffsetPx()
        fun applyJitter(v: Float, max: Int): Float {
            if (jitter <= 0) return v
            return (v + Random.nextInt(-jitter, jitter + 1)).coerceIn(1f, (max - 1).coerceAtLeast(1).toFloat())
        }

        return when (step.type) {
            ActionType.CLICK_POINT -> {
                val tx = applyJitter(step.x * w, w)
                val ty = applyJitter(step.y * h, h)
                driver.onTapVisual(tx, ty)
                val ok = driver.tap(tx, ty, 45L)
                log("B${idx + 1} Click (${tx.toInt()}, ${ty.toInt()}) -> ${if (ok) "OK" else "Lỗi"}")
                ok
            }

            ActionType.LONG_PRESS -> {
                val tx = applyJitter(step.x * w, w)
                val ty = applyJitter(step.y * h, h)
                driver.onTapVisual(tx, ty)
                val ok = driver.tap(tx, ty, step.holdDurationMs)
                log("B${idx + 1} Nhấn giữ (${tx.toInt()}, ${ty.toInt()}) ${step.holdDurationMs}ms")
                ok
            }

            ActionType.SWIPE -> {
                val sx = step.x * w
                val sy = step.y * h
                val ex = step.endX * w
                val ey = step.endY * h
                val ok = driver.swipe(sx, sy, ex, ey, step.swipeDurationMs)
                log("B${idx + 1} Vuốt (${sx.toInt()},${sy.toInt()})→(${ex.toInt()},${ey.toInt()})")
                ok
            }

            ActionType.DELAY -> {
                delay(step.delayAfterMs.coerceAtLeast(0L))
                log("B${idx + 1} Nghỉ ${step.delayAfterMs}ms")
                true
            }

            ActionType.PRESS_BACK -> {
                val ok = driver.pressBack()
                log("B${idx + 1} Nhấn Back -> ${if (ok) "OK" else "Lỗi"}")
                ok
            }

            ActionType.PRESS_HOME -> {
                val ok = driver.pressHome()
                log("B${idx + 1} Nhấn Home -> ${if (ok) "OK" else "Lỗi"}")
                ok
            }

            ActionType.OCR_CLICK -> {
                val found = pollUntil(step.timeoutMs, driver.pollIntervalMs()) {
                    waitIfPaused()
                    driver.findTextOnScreen(step)
                } ?: return false

                val tx = applyJitter(found.centerX + step.clickOffsetX, w)
                val ty = applyJitter(found.centerY + step.clickOffsetY, h)
                driver.onTapVisual(tx, ty)
                val ok = driver.tap(tx, ty, 45L)
                log("B${idx + 1} OCR thấy \"${found.text}\" (${(found.confidence * 100).toInt()}%) → Click (${tx.toInt()}, ${ty.toInt()})")
                ok
            }

            ActionType.WAIT_TEXT -> {
                val found = pollUntil(step.timeoutMs, driver.pollIntervalMs()) {
                    waitIfPaused()
                    driver.findTextOnScreen(step)
                } ?: return false
                log("B${idx + 1} Đã thấy chữ \"${found.text}\" (${(found.confidence * 100).toInt()}%)")
                true
            }

            ActionType.OCR_COMPARE_PREV -> true

            ActionType.IMAGE_CLICK -> {
                val found = pollUntil(step.timeoutMs, driver.pollIntervalMs()) {
                    waitIfPaused()
                    driver.findTemplateOnScreen(step)
                } ?: return false

                val tx = applyJitter(found.centerX + step.clickOffsetX, w)
                val ty = applyJitter(found.centerY + step.clickOffsetY, h)
                driver.onTapVisual(tx, ty)
                val ok = driver.tap(tx, ty, 45L)
                log("B${idx + 1} Khớp ảnh ${(found.score * 100).toInt()}% (x${"%.2f".format(found.scale)}) → Click (${tx.toInt()}, ${ty.toInt()})")
                ok
            }
        }
    }

    private suspend fun <T> pollUntil(
        timeoutMs: Long,
        intervalMs: Long,
        check: suspend () -> T?
    ): T? {
        val deadline = System.nanoTime() + timeoutMs.coerceAtLeast(100L) * 1_000_000L
        while (true) {
            val res = check()
            if (res != null) return res
            if (System.nanoTime() >= deadline) return null
            delay(intervalMs.coerceAtLeast(50L))
        }
    }

    private fun createAndroidDriver(): MacroExecutionDriver = object : MacroExecutionDriver {
        override fun screenSize(): Pair<Int, Int> {
            return AutoClickAccessibilityService.instance?.getScreenSize()
                ?: run {
                    val dm = context?.resources?.displayMetrics
                    (dm?.widthPixels ?: 1080) to (dm?.heightPixels ?: 2400)
                }
        }

        override suspend fun tap(x: Float, y: Float, holdMs: Long): Boolean {
            return AutoClickAccessibilityService.instance?.performTap(x, y, holdMs) ?: false
        }

        override suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): Boolean {
            return AutoClickAccessibilityService.instance?.performSwipe(x1, y1, x2, y2, durationMs) ?: false
        }

        override fun pressBack(): Boolean = AutoClickAccessibilityService.instance?.pressBack() ?: false
        override fun pressHome(): Boolean = AutoClickAccessibilityService.instance?.pressHome() ?: false

        override suspend fun findTextOnScreen(step: MacroStep): OcrBox? {
            val engine = ocrEngine ?: return null
            val bmp = captureCleanScreenshot() ?: return null
            return try {
                val res = engine.recognize(bmp, step.searchRegion)
                TextMatcher.findBestMatch(
                    boxes = res.boxes,
                    queryExpression = step.targetText,
                    mode = step.matchMode,
                    caseSensitive = step.caseSensitive,
                    minConfidence = step.minConfidence
                )
            } finally {
                bmp.recycle()
            }
        }

        override suspend fun readTextInRegion(step: MacroStep): String? {
            val engine = ocrEngine ?: return null
            val bmp = captureCleanScreenshot() ?: return null
            return try {
                val res = engine.recognize(bmp, step.searchRegion)
                res.boxes
                    .filter { it.confidence >= step.minConfidence }
                    .joinToString(" ") { it.text }
                    .trim()
                    .ifBlank { null }
            } finally {
                bmp.recycle()
            }
        }

        override suspend fun findTemplateOnScreen(step: MacroStep): ImageMatchResult? {
            val store = templateStore ?: return null
            val tpl = store.loadTemplate(step.templateFileName) ?: run {
                log("Không tìm thấy ảnh mẫu: ${step.templateFileName}", "WARN")
                return null
            }
            val bmp = captureCleanScreenshot() ?: run {
                tpl.recycle()
                return null
            }
            return try {
                ImageTemplateMatcher.findTemplate(
                    screen = bmp,
                    template = tpl,
                    region = step.searchRegion,
                    threshold = step.matchThreshold,
                    multiScale = step.multiScale
                )
            } finally {
                tpl.recycle()
                bmp.recycle()
            }
        }

        private suspend fun captureCleanScreenshot(): Bitmap? {
            val hideHook = overlayVisibilityHook
            return try {
                if (!ScreenCaptureService.isActive() && hideHook != null) {
                    hideHook(false)
                    delay(40L)
                }
                ScreenCaptureService.captureBestEffort()
            } finally {
                if (!ScreenCaptureService.isActive() && hideHook != null) {
                    hideHook(true)
                }
            }
        }

        override fun randomOffsetPx(): Int = settings?.randomOffsetPx ?: 0
        override fun pollIntervalMs(): Long = settings?.pollIntervalMs ?: 450L

        override fun onTapVisual(x: Float, y: Float) {
            if (settings?.showTapIndicator == true) {
                tapFeedbackListener?.invoke(x, y)
            }
        }
    }

    companion object {
        private const val MAX_LOGS = 200
    }
}
