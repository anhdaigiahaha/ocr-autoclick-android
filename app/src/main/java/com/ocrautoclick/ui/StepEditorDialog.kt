package com.ocrautoclick.ui

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.Spinner
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import com.ocrautoclick.OcrAutoClickApp
import com.ocrautoclick.R
import com.ocrautoclick.model.ActionType
import com.ocrautoclick.model.MacroStep
import com.ocrautoclick.model.OnFailAction
import com.ocrautoclick.model.RegionF
import com.ocrautoclick.model.TextMatchMode
import java.util.UUID

object StepEditorDialog {

    fun show(
        context: Context,
        existing: MacroStep? = null,
        onSave: (MacroStep) -> Unit
    ) {
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_step_editor, null)
        val templateStore = OcrAutoClickApp.instance.templateStore
        val templates = templateStore.listTemplates()

        val spType = view.findViewById<Spinner>(R.id.sp_action_type)
        val etName = view.findViewById<TextInputEditText>(R.id.et_step_name)
        val sectionCoords = view.findViewById<View>(R.id.section_coords)
        val sectionSwipeEnd = view.findViewById<View>(R.id.section_swipe_end)
        val layoutDuration = view.findViewById<View>(R.id.layout_duration)
        val sectionOcr = view.findViewById<View>(R.id.section_ocr)
        val sectionImage = view.findViewById<View>(R.id.section_image)
        val sectionSearchCommon = view.findViewById<View>(R.id.section_search_common)

        val etX = view.findViewById<TextInputEditText>(R.id.et_x_pct)
        val etY = view.findViewById<TextInputEditText>(R.id.et_y_pct)
        val etEndX = view.findViewById<TextInputEditText>(R.id.et_end_x_pct)
        val etEndY = view.findViewById<TextInputEditText>(R.id.et_end_y_pct)
        val etGestureDuration = view.findViewById<TextInputEditText>(R.id.et_gesture_duration)

        val etTargetText = view.findViewById<TextInputEditText>(R.id.et_target_text)
        val spMatchMode = view.findViewById<Spinner>(R.id.sp_match_mode)
        val etMinConf = view.findViewById<TextInputEditText>(R.id.et_min_conf)

        val spTemplate = view.findViewById<Spinner>(R.id.sp_template_file)
        val ivPreview = view.findViewById<ImageView>(R.id.iv_template_preview)
        val etMatchThreshold = view.findViewById<TextInputEditText>(R.id.et_match_threshold)
        val swMultiScale = view.findViewById<MaterialSwitch>(R.id.sw_multi_scale)

        val etTimeout = view.findViewById<TextInputEditText>(R.id.et_timeout_ms)
        val etRoiL = view.findViewById<EditText>(R.id.et_roi_l)
        val etRoiT = view.findViewById<EditText>(R.id.et_roi_t)
        val etRoiR = view.findViewById<EditText>(R.id.et_roi_r)
        val etRoiB = view.findViewById<EditText>(R.id.et_roi_b)

        val etDelayBefore = view.findViewById<TextInputEditText>(R.id.et_delay_before)
        val etDelayAfter = view.findViewById<TextInputEditText>(R.id.et_delay_after)
        val sectionComparePrev = view.findViewById<View>(R.id.section_compare_prev)
        val etCompareKey = view.findViewById<TextInputEditText>(R.id.et_compare_key)
        val swNumbersOnly = view.findViewById<MaterialSwitch>(R.id.sw_numbers_only)
        val spOnTrue = view.findViewById<Spinner>(R.id.sp_on_true)
        val layoutTrueJump = view.findViewById<View>(R.id.layout_true_jump_index)
        val etTrueJumpIndex = view.findViewById<TextInputEditText>(R.id.et_true_jump_index)
        val tvOnFailLabel = view.findViewById<android.widget.TextView>(R.id.tv_on_fail_label)
        val spOnFail = view.findViewById<Spinner>(R.id.sp_on_fail)
        val layoutJump = view.findViewById<View>(R.id.layout_jump_index)
        val etJumpIndex = view.findViewById<TextInputEditText>(R.id.et_jump_index)

        val actionTypes = ActionType.entries
        spType.adapter = ArrayAdapter(
            context,
            android.R.layout.simple_spinner_dropdown_item,
            actionTypes.map { it.labelVi }
        )

        val matchModes = TextMatchMode.entries
        spMatchMode.adapter = ArrayAdapter(
            context,
            android.R.layout.simple_spinner_dropdown_item,
            matchModes.map { it.labelVi }
        )

        val onFailOptions = OnFailAction.entries
        val branchAdapter = ArrayAdapter(
            context,
            android.R.layout.simple_spinner_dropdown_item,
            onFailOptions.map { it.labelVi }
        )
        spOnTrue.adapter = branchAdapter
        spOnFail.adapter = branchAdapter

        val tplOptions = if (templates.isEmpty()) listOf("(Chưa có ảnh mẫu — dùng nút cắt trên thanh nổi)") else templates
        spTemplate.adapter = ArrayAdapter(
            context,
            android.R.layout.simple_spinner_dropdown_item,
            tplOptions
        )

        fun updatePreview() {
            if (templates.isEmpty()) {
                ivPreview.setImageDrawable(null)
                return
            }
            val file = templates.getOrNull(spTemplate.selectedItemPosition) ?: return
            ivPreview.setImageBitmap(templateStore.loadTemplate(file))
        }

        spTemplate.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, pos: Int, id: Long) = updatePreview()
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        fun updateVisibility(type: ActionType) {
            val isCompare = type == ActionType.OCR_COMPARE_PREV
            sectionCoords.isVisible = type in setOf(ActionType.CLICK_POINT, ActionType.LONG_PRESS, ActionType.SWIPE)
            sectionSwipeEnd.isVisible = type == ActionType.SWIPE
            layoutDuration.isVisible = type == ActionType.SWIPE || type == ActionType.LONG_PRESS
            sectionOcr.isVisible = type == ActionType.OCR_CLICK || type == ActionType.WAIT_TEXT
            sectionImage.isVisible = type == ActionType.IMAGE_CLICK
            sectionComparePrev.isVisible = isCompare
            sectionSearchCommon.isVisible = type in setOf(ActionType.OCR_CLICK, ActionType.WAIT_TEXT, ActionType.IMAGE_CLICK, ActionType.OCR_COMPARE_PREV)
            tvOnFailLabel.text = if (isCompare) {
                "Nếu GIỐNG giá trị lần trước (hoặc không đọc được) → làm gì?"
            } else {
                "Nếu bước thất bại (không tìm thấy chữ/ảnh)"
            }
            if (type == ActionType.IMAGE_CLICK) updatePreview()
        }

        spType.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                updateVisibility(actionTypes[pos])
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        spOnTrue.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                layoutTrueJump.isVisible = onFailOptions[pos] == OnFailAction.JUMP_TO
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        spOnFail.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                layoutJump.isVisible = onFailOptions[pos] == OnFailAction.JUMP_TO
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        val step = existing ?: MacroStep(type = ActionType.OCR_CLICK, minConfidence = 0.45f)
        spType.setSelection(actionTypes.indexOf(step.type))
        etName.setText(step.name)
        etX.setText((step.x * 100f).toInt().toString())
        etY.setText((step.y * 100f).toInt().toString())
        etEndX.setText((step.endX * 100f).toInt().toString())
        etEndY.setText((step.endY * 100f).toInt().toString())
        etGestureDuration.setText(
            if (step.type == ActionType.LONG_PRESS) step.holdDurationMs.toString() else step.swipeDurationMs.toString()
        )
        etTargetText.setText(step.targetText)
        spMatchMode.setSelection(matchModes.indexOf(step.matchMode))
        etMinConf.setText((step.minConfidence * 100f).toInt().toString())

        val tplIdx = templates.indexOf(step.templateFileName)
        if (tplIdx >= 0) spTemplate.setSelection(tplIdx)
        etMatchThreshold.setText((step.matchThreshold * 100f).toInt().toString())
        swMultiScale.isChecked = step.multiScale

        etTimeout.setText(step.timeoutMs.toString())
        step.searchRegion?.let { r ->
            etRoiL.setText((r.left * 100f).toInt().toString())
            etRoiT.setText((r.top * 100f).toInt().toString())
            etRoiR.setText((r.right * 100f).toInt().toString())
            etRoiB.setText((r.bottom * 100f).toInt().toString())
        }

        etDelayBefore.setText(step.delayBeforeMs.toString())
        etDelayAfter.setText(step.delayAfterMs.toString())
        etCompareKey.setText(step.compareKey)
        swNumbersOnly.isChecked = step.numbersOnly
        spOnTrue.setSelection(onFailOptions.indexOf(step.onTrue))
        etTrueJumpIndex.setText((step.onTrueJumpStepIndex + 1).toString())
        spOnFail.setSelection(onFailOptions.indexOf(step.onFail))
        etJumpIndex.setText((step.jumpStepIndex + 1).toString())

        updateVisibility(step.type)

        MaterialAlertDialogBuilder(context)
            .setTitle(if (existing == null) "Thêm bước mới" else "Sửa bước")
            .setView(view)
            .setNegativeButton("Hủy", null)
            .setPositiveButton("Lưu") { _, _ ->
                val chosenType = actionTypes[spType.selectedItemPosition]
                val roiL = etRoiL.text.toString().toFloatOrNull()
                val roiT = etRoiT.text.toString().toFloatOrNull()
                val roiR = etRoiR.text.toString().toFloatOrNull()
                val roiB = etRoiB.text.toString().toFloatOrNull()
                val roi = if (roiL != null && roiT != null && roiR != null && roiB != null) {
                    RegionF(roiL / 100f, roiT / 100f, roiR / 100f, roiB / 100f)
                        .normalized()
                        .takeIf { it.isValid() }
                } else null

                val dur = etGestureDuration.text.toString().toLongOrNull() ?: 350L
                val chosenTpl = if (templates.isNotEmpty()) templates.getOrNull(spTemplate.selectedItemPosition).orEmpty() else ""

                val saved = MacroStep(
                    id = existing?.id ?: UUID.randomUUID().toString(),
                    name = etName.text.toString().trim(),
                    type = chosenType,
                    enabled = existing?.enabled ?: true,
                    delayBeforeMs = (etDelayBefore.text.toString().toLongOrNull() ?: 100L).coerceAtLeast(0L),
                    delayAfterMs = (etDelayAfter.text.toString().toLongOrNull() ?: 400L).coerceAtLeast(0L),
                    timeoutMs = (etTimeout.text.toString().toLongOrNull() ?: 6000L).coerceAtLeast(200L),
                    x = ((etX.text.toString().toFloatOrNull() ?: 50f) / 100f).coerceIn(0f, 1f),
                    y = ((etY.text.toString().toFloatOrNull() ?: 50f) / 100f).coerceIn(0f, 1f),
                    endX = ((etEndX.text.toString().toFloatOrNull() ?: 50f) / 100f).coerceIn(0f, 1f),
                    endY = ((etEndY.text.toString().toFloatOrNull() ?: 30f) / 100f).coerceIn(0f, 1f),
                    swipeDurationMs = if (chosenType == ActionType.SWIPE) dur.coerceAtLeast(50L) else step.swipeDurationMs,
                    holdDurationMs = if (chosenType == ActionType.LONG_PRESS) dur.coerceAtLeast(100L) else step.holdDurationMs,
                    targetText = etTargetText.text.toString().trim(),
                    matchMode = matchModes[spMatchMode.selectedItemPosition],
                    caseSensitive = step.caseSensitive,
                    minConfidence = ((etMinConf.text.toString().toFloatOrNull() ?: 45f) / 100f).coerceIn(0.05f, 1f),
                    templateFileName = chosenTpl,
                    matchThreshold = ((etMatchThreshold.text.toString().toFloatOrNull() ?: 80f) / 100f).coerceIn(0.2f, 1f),
                    multiScale = swMultiScale.isChecked,
                    searchRegion = roi,
                    compareKey = etCompareKey.text.toString().trim().ifBlank { "gia_1" },
                    numbersOnly = swNumbersOnly.isChecked,
                    onTrue = onFailOptions[spOnTrue.selectedItemPosition],
                    onTrueJumpStepIndex = ((etTrueJumpIndex.text.toString().toIntOrNull() ?: 1) - 1).coerceAtLeast(0),
                    onFail = onFailOptions[spOnFail.selectedItemPosition],
                    jumpStepIndex = ((etJumpIndex.text.toString().toIntOrNull() ?: 1) - 1).coerceAtLeast(0)
                )
                onSave(saved)
            }
            .show()
    }
}
