package com.ocrautoclick.data

import android.content.Context
import com.ocrautoclick.model.ActionType
import com.ocrautoclick.model.MacroScript
import com.ocrautoclick.model.MacroStep
import com.ocrautoclick.model.OnFailAction
import com.ocrautoclick.model.ScriptJsonCodec
import com.ocrautoclick.model.TextMatchMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.UUID

class MacroRepository(context: Context) {

    private val dir: File = File(context.filesDir, "macros").also { it.mkdirs() }
    private val _scriptsFlow = MutableStateFlow<List<MacroScript>>(emptyList())
    val scriptsFlow: StateFlow<List<MacroScript>> = _scriptsFlow.asStateFlow()

    init {
        val loaded = readAllFromDisk()
        if (loaded.isEmpty()) {
            seedSampleScripts().forEach { writeToDisk(it) }
        }
        reload()
    }

    fun reload() {
        _scriptsFlow.value = readAllFromDisk().sortedByDescending { it.updatedAt }
    }

    fun getAll(): List<MacroScript> = _scriptsFlow.value

    fun getById(id: String?): MacroScript? {
        if (id.isNullOrBlank()) return null
        return _scriptsFlow.value.firstOrNull { it.id == id }
    }

    fun save(script: MacroScript): MacroScript {
        val updated = script.copy(updatedAt = System.currentTimeMillis())
        writeToDisk(updated)
        reload()
        return updated
    }

    fun duplicate(script: MacroScript): MacroScript {
        val copy = script.copy(
            id = UUID.randomUUID().toString(),
            name = "${script.name} (Bản sao)",
            steps = script.steps.map { it.copy(id = UUID.randomUUID().toString()) },
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )
        return save(copy)
    }

    fun delete(id: String) {
        File(dir, "$id.json").delete()
        reload()
    }

    fun importFromJson(json: String): MacroScript {
        val decoded = ScriptJsonCodec.decodeScript(json)
        val fresh = decoded.copy(
            id = UUID.randomUUID().toString(),
            steps = decoded.steps.map { it.copy(id = UUID.randomUUID().toString()) },
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis()
        )
        return save(fresh)
    }

    fun exportToJson(script: MacroScript): String = ScriptJsonCodec.encodeScript(script)

    private fun writeToDisk(script: MacroScript) {
        val file = File(dir, "${script.id}.json")
        file.writeText(ScriptJsonCodec.encodeScript(script), Charsets.UTF_8)
    }

    private fun readAllFromDisk(): List<MacroScript> {
        val files = dir.listFiles { f -> f.isFile && f.extension.lowercase() == "json" } ?: return emptyList()
        return files.mapNotNull { file ->
            try {
                ScriptJsonCodec.decodeScript(file.readText(Charsets.UTF_8))
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun seedSampleScripts(): List<MacroScript> {
        val now = System.currentTimeMillis()
        val ocrDemo = MacroScript(
            id = "sample-ocr-skip",
            name = "Mẫu: Tự nhấn Bỏ qua / Xác nhận",
            description = "Liên tục quét chữ trên màn hình bằng PaddleOCR tiếng Việt và tự nhấn khi thấy nút phù hợp.",
            loopCount = 0,
            loopDelayMs = 800L,
            steps = listOf(
                MacroStep(
                    name = "Tìm nút Bỏ qua / Đóng / Skip",
                    type = ActionType.OCR_CLICK,
                    targetText = "Bỏ qua|Đóng|Skip",
                    matchMode = TextMatchMode.FUZZY_NO_DIACRITICS,
                    minConfidence = 0.45f,
                    timeoutMs = 3000L,
                    delayAfterMs = 500L,
                    onFail = OnFailAction.CONTINUE
                ),
                MacroStep(
                    name = "Tìm nút Xác nhận / Tiếp tục / OK",
                    type = ActionType.OCR_CLICK,
                    targetText = "Xác nhận|Tiếp tục|OK",
                    matchMode = TextMatchMode.FUZZY_NO_DIACRITICS,
                    minConfidence = 0.45f,
                    timeoutMs = 3000L,
                    delayAfterMs = 600L,
                    onFail = OnFailAction.CONTINUE
                )
            ),
            createdAt = now,
            updatedAt = now
        )

        val comboDemo = MacroScript(
            id = "sample-combo",
            name = "Mẫu: Chuỗi Click + Chờ OCR",
            description = "Click giữa màn hình, chờ chữ xuất hiện rồi vuốt lên trên.",
            loopCount = 3,
            loopDelayMs = 700L,
            steps = listOf(
                MacroStep(
                    name = "Click giữa màn hình",
                    type = ActionType.CLICK_POINT,
                    x = 0.50f,
                    y = 0.50f,
                    delayAfterMs = 400L
                ),
                MacroStep(
                    name = "Vuốt lên",
                    type = ActionType.SWIPE,
                    x = 0.50f,
                    y = 0.75f,
                    endX = 0.50f,
                    endY = 0.28f,
                    swipeDurationMs = 380L,
                    delayAfterMs = 500L
                )
            ),
            createdAt = now - 1000L,
            updatedAt = now - 1000L
        )
        return listOf(ocrDemo, comboDemo)
    }
}
