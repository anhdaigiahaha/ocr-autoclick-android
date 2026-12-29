package com.ocrautoclick

import com.ocrautoclick.model.ActionType
import com.ocrautoclick.model.MacroScript
import com.ocrautoclick.model.MacroStep
import com.ocrautoclick.model.OnFailAction
import com.ocrautoclick.model.RegionF
import com.ocrautoclick.model.ScriptJsonCodec
import com.ocrautoclick.model.TextMatchMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class MacroSerializationTest {

    @Test
    fun roundTripsAllStepTypesAndRegions() {
        val original = MacroScript(
            id = "s-1",
            name = "Kịch bản kiểm thử",
            description = "Mô tả tiếng Việt",
            loopCount = 5,
            loopDelayMs = 1200L,
            steps = listOf(
                MacroStep(
                    name = "OCR Step",
                    type = ActionType.OCR_CLICK,
                    targetText = "Xác nhận|OK",
                    matchMode = TextMatchMode.FUZZY_NO_DIACRITICS,
                    minConfidence = 0.65f,
                    searchRegion = RegionF(0.1f, 0.2f, 0.9f, 0.8f),
                    onFail = OnFailAction.JUMP_TO,
                    jumpStepIndex = 1
                ),
                MacroStep(
                    name = "Image Step",
                    type = ActionType.IMAGE_CLICK,
                    templateFileName = "btn_play.png",
                    matchThreshold = 0.88f,
                    multiScale = true
                ),
                MacroStep(
                    name = "Swipe Step",
                    type = ActionType.SWIPE,
                    x = 0.5f,
                    y = 0.8f,
                    endX = 0.5f,
                    endY = 0.2f,
                    swipeDurationMs = 450L
                )
            )
        )

        val json = ScriptJsonCodec.encodeScript(original)
        val decoded = ScriptJsonCodec.decodeScript(json)

        assertEquals(original.name, decoded.name)
        assertEquals(original.loopCount, decoded.loopCount)
        assertEquals(3, decoded.steps.size)
        assertEquals("Xác nhận|OK", decoded.steps[0].targetText)
        assertNotNull(decoded.steps[0].searchRegion)
        assertEquals(0.1f, decoded.steps[0].searchRegion!!.left, 0.001f)
        assertEquals(OnFailAction.JUMP_TO, decoded.steps[0].onFail)
        assertEquals("btn_play.png", decoded.steps[1].templateFileName)
        assertEquals(true, decoded.steps[1].multiScale)
        assertEquals(ActionType.SWIPE, decoded.steps[2].type)
    }
}
