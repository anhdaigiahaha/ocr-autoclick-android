package com.ocrautoclick.model

import org.json.JSONArray
import org.json.JSONObject

object ScriptJsonCodec {

    private const val SCHEMA_VERSION = 1

    fun encodeScript(script: MacroScript): String {
        val root = JSONObject()
        root.put("schemaVersion", SCHEMA_VERSION)
        root.put("id", script.id)
        root.put("name", script.name)
        root.put("description", script.description)
        root.put("loopCount", script.loopCount)
        root.put("loopDelayMs", script.loopDelayMs)
        root.put("createdAt", script.createdAt)
        root.put("updatedAt", script.updatedAt)

        val stepsArr = JSONArray()
        for (step in script.steps) {
            stepsArr.put(encodeStep(step))
        }
        root.put("steps", stepsArr)
        return root.toString(2)
    }

    fun decodeScript(json: String): MacroScript {
        val root = JSONObject(json)
        val stepsArr = root.optJSONArray("steps") ?: JSONArray()
        val steps = buildList {
            for (i in 0 until stepsArr.length()) {
                val obj = stepsArr.optJSONObject(i) ?: continue
                add(decodeStep(obj))
            }
        }
        return MacroScript(
            id = root.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
            name = root.optString("name", "Kịch bản nhập"),
            description = root.optString("description", ""),
            loopCount = root.optInt("loopCount", 1).coerceAtLeast(0),
            loopDelayMs = root.optLong("loopDelayMs", 500L).coerceAtLeast(0L),
            steps = steps,
            createdAt = root.optLong("createdAt", System.currentTimeMillis()),
            updatedAt = root.optLong("updatedAt", System.currentTimeMillis())
        )
    }

    private fun encodeStep(step: MacroStep): JSONObject = JSONObject().apply {
        put("id", step.id)
        put("name", step.name)
        put("type", step.type.name)
        put("enabled", step.enabled)
        put("delayBeforeMs", step.delayBeforeMs)
        put("delayAfterMs", step.delayAfterMs)
        put("timeoutMs", step.timeoutMs)
        put("x", step.x.toDouble())
        put("y", step.y.toDouble())
        put("endX", step.endX.toDouble())
        put("endY", step.endY.toDouble())
        put("swipeDurationMs", step.swipeDurationMs)
        put("holdDurationMs", step.holdDurationMs)
        put("targetText", step.targetText)
        put("matchMode", step.matchMode.name)
        put("caseSensitive", step.caseSensitive)
        put("minConfidence", step.minConfidence.toDouble())
        put("templateFileName", step.templateFileName)
        put("matchThreshold", step.matchThreshold.toDouble())
        put("multiScale", step.multiScale)
        if (step.searchRegion != null) {
            put("searchRegion", JSONObject().apply {
                put("left", step.searchRegion.left.toDouble())
                put("top", step.searchRegion.top.toDouble())
                put("right", step.searchRegion.right.toDouble())
                put("bottom", step.searchRegion.bottom.toDouble())
            })
        }
        put("clickOffsetX", step.clickOffsetX)
        put("clickOffsetY", step.clickOffsetY)
        put("compareKey", step.compareKey)
        put("numbersOnly", step.numbersOnly)
        put("onTrue", step.onTrue.name)
        put("onTrueJumpStepIndex", step.onTrueJumpStepIndex)
        put("onFail", step.onFail.name)
        put("jumpStepIndex", step.jumpStepIndex)
    }

    private fun decodeStep(obj: JSONObject): MacroStep {
        val regionObj = obj.optJSONObject("searchRegion")
        val region = if (regionObj != null) {
            RegionF(
                left = regionObj.optDouble("left", 0.0).toFloat(),
                top = regionObj.optDouble("top", 0.0).toFloat(),
                right = regionObj.optDouble("right", 1.0).toFloat(),
                bottom = regionObj.optDouble("bottom", 1.0).toFloat()
            ).normalized().takeIf { it.isValid() }
        } else null

        val type = enumOrDefault(obj.optString("type"), ActionType.CLICK_POINT)
        val matchMode = enumOrDefault(obj.optString("matchMode"), TextMatchMode.FUZZY_NO_DIACRITICS)
        val onTrue = enumOrDefault(obj.optString("onTrue"), OnFailAction.CONTINUE)
        val onFail = enumOrDefault(obj.optString("onFail"), OnFailAction.CONTINUE)

        return MacroStep(
            id = obj.optString("id").ifBlank { java.util.UUID.randomUUID().toString() },
            name = obj.optString("name", ""),
            type = type,
            enabled = obj.optBoolean("enabled", true),
            delayBeforeMs = obj.optLong("delayBeforeMs", 100L).coerceAtLeast(0L),
            delayAfterMs = obj.optLong("delayAfterMs", 400L).coerceAtLeast(0L),
            timeoutMs = obj.optLong("timeoutMs", 6000L).coerceAtLeast(100L),
            x = obj.optDouble("x", 0.5).toFloat().coerceIn(0f, 1f),
            y = obj.optDouble("y", 0.5).toFloat().coerceIn(0f, 1f),
            endX = obj.optDouble("endX", 0.5).toFloat().coerceIn(0f, 1f),
            endY = obj.optDouble("endY", 0.3).toFloat().coerceIn(0f, 1f),
            swipeDurationMs = obj.optLong("swipeDurationMs", 350L).coerceAtLeast(50L),
            holdDurationMs = obj.optLong("holdDurationMs", 700L).coerceAtLeast(100L),
            targetText = obj.optString("targetText", ""),
            matchMode = matchMode,
            caseSensitive = obj.optBoolean("caseSensitive", false),
            minConfidence = obj.optDouble("minConfidence", 0.45).toFloat().coerceIn(0f, 1f),
            templateFileName = obj.optString("templateFileName", ""),
            matchThreshold = obj.optDouble("matchThreshold", 0.80).toFloat().coerceIn(0.1f, 1f),
            multiScale = obj.optBoolean("multiScale", false),
            searchRegion = region,
            clickOffsetX = obj.optInt("clickOffsetX", 0),
            clickOffsetY = obj.optInt("clickOffsetY", 0),
            compareKey = obj.optString("compareKey", "gia_1").ifBlank { "gia_1" },
            numbersOnly = obj.optBoolean("numbersOnly", false),
            onTrue = onTrue,
            onTrueJumpStepIndex = obj.optInt("onTrueJumpStepIndex", 0).coerceAtLeast(0),
            onFail = onFail,
            jumpStepIndex = obj.optInt("jumpStepIndex", 0).coerceAtLeast(0)
        )
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(value: String, fallback: T): T =
        try {
            enumValueOf<T>(value)
        } catch (_: IllegalArgumentException) {
            fallback
        }
}
