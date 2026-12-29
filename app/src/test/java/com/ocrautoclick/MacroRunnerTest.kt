package com.ocrautoclick

import com.ocrautoclick.model.ActionType
import com.ocrautoclick.model.ImageMatchResult
import com.ocrautoclick.model.MacroScript
import com.ocrautoclick.model.MacroStep
import com.ocrautoclick.model.OcrBox
import com.ocrautoclick.model.OnFailAction
import com.ocrautoclick.service.MacroExecutionDriver
import com.ocrautoclick.service.MacroRunner
import com.ocrautoclick.service.RunnerStatus
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class MacroRunnerTest {

    private class FakeDriver(
        private val ocrMap: Map<String, OcrBox?> = emptyMap(),
        private val tplMap: Map<String, ImageMatchResult?> = emptyMap()
    ) : MacroExecutionDriver {
        val taps = mutableListOf<Pair<Int, Int>>()
        var backCount = 0

        override fun screenSize(): Pair<Int, Int> = 1000 to 2000
        override suspend fun tap(x: Float, y: Float, holdMs: Long): Boolean {
            taps += x.toInt() to y.toInt()
            return true
        }
        override suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): Boolean = true
        override fun pressBack(): Boolean { backCount++; return true }
        override fun pressHome(): Boolean = true
        override suspend fun findTextOnScreen(step: MacroStep): OcrBox? = ocrMap[step.targetText]
        override suspend fun findTemplateOnScreen(step: MacroStep): ImageMatchResult? = tplMap[step.templateFileName]
        override fun randomOffsetPx(): Int = 0
        override fun pollIntervalMs(): Long = 50L
    }

    @Test
    fun executesFixedOcrImageAndBackSteps() = runTest {
        val driver = FakeDriver(
            ocrMap = mapOf("Bắt đầu" to OcrBox("Bắt đầu", 0.92f, 100f, 300f, 300f, 400f)),
            tplMap = mapOf("ok.png" to ImageMatchResult(0.95f, 400f, 800f, 600f, 900f))
        )
        val runner = MacroRunner(customDriver = driver, scope = this)
        val script = MacroScript(
            name = "Test Flow",
            loopCount = 2,
            loopDelayMs = 0L,
            steps = listOf(
                MacroStep(type = ActionType.CLICK_POINT, x = 0.2f, y = 0.1f, delayBeforeMs = 0, delayAfterMs = 0),
                MacroStep(type = ActionType.OCR_CLICK, targetText = "Bắt đầu", timeoutMs = 200, delayBeforeMs = 0, delayAfterMs = 0),
                MacroStep(type = ActionType.IMAGE_CLICK, templateFileName = "ok.png", timeoutMs = 200, delayBeforeMs = 0, delayAfterMs = 0),
                MacroStep(type = ActionType.PRESS_BACK, delayBeforeMs = 0, delayAfterMs = 0)
            )
        )

        runner.runLoop(script, driver)

        assertEquals(RunnerStatus.IDLE, runner.state.value.status)
        assertEquals(6, driver.taps.size) // 3 taps x 2 loops
        assertEquals(200 to 200, driver.taps[0])
        assertEquals(200 to 350, driver.taps[1])
        assertEquals(500 to 850, driver.taps[2])
        assertEquals(2, driver.backCount)
    }

    @Test
    fun stopsImmediatelyWhenOnFailIsStop() = runTest {
        val driver = FakeDriver(ocrMap = mapOf("Không thấy" to null))
        val runner = MacroRunner(customDriver = driver, scope = this)
        val script = MacroScript(
            name = "Stop On Fail",
            loopCount = 3,
            loopDelayMs = 0L,
            steps = listOf(
                MacroStep(
                    type = ActionType.OCR_CLICK,
                    targetText = "Không thấy",
                    timeoutMs = 120,
                    delayBeforeMs = 0,
                    delayAfterMs = 0,
                    onFail = OnFailAction.STOP
                ),
                MacroStep(type = ActionType.CLICK_POINT, x = 0.5f, y = 0.5f, delayBeforeMs = 0, delayAfterMs = 0)
            )
        )

        runner.runLoop(script, driver)
        assertEquals(0, driver.taps.size)
    }
}
