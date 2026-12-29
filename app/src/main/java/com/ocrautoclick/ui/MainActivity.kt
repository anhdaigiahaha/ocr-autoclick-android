package com.ocrautoclick.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.ocrautoclick.OcrAutoClickApp
import com.ocrautoclick.R
import com.ocrautoclick.databinding.ActivityMainBinding
import com.ocrautoclick.model.MacroScript
import com.ocrautoclick.ocr.ImageTemplateMatcher
import com.ocrautoclick.service.AutoClickAccessibilityService
import com.ocrautoclick.service.FloatingOverlayService
import com.ocrautoclick.service.ScreenCaptureService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var scriptsAdapter: ScriptsAdapter

    private var testScreenBitmap: Bitmap? = null
    private var testTemplateBitmap: Bitmap? = null
    private var pendingCustomFileTarget: String = ""

    private val notifPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    private val pickTestImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri ?: return@registerForActivityResult
        loadBitmap(uri)?.let { bmp ->
            testScreenBitmap?.recycle()
            testScreenBitmap = bmp
            binding.viewAnnotatedImage.setImageAndResults(bmp)
            binding.tvTesterSummary.text = "Đã tải ảnh (${bmp.width}x${bmp.height}). Nhấn \"Quét PaddleOCR\" hoặc chọn ảnh mẫu."
            binding.tvTesterResults.text = ""
        }
    }

    private val pickTemplateImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri ?: return@registerForActivityResult
        loadBitmap(uri)?.let { bmp ->
            testTemplateBitmap?.recycle()
            testTemplateBitmap = bmp
            Toast.makeText(this, "Đã chọn ảnh mẫu (${bmp.width}x${bmp.height})", Toast.LENGTH_SHORT).show()
            binding.tvTesterSummary.text = "Đã nạp ảnh mẫu (${bmp.width}x${bmp.height}). Nhấn \"Tìm ảnh (OpenCV)\"."
        }
    }

    private val importJsonLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@registerForActivityResult
        try {
            val json = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: return@registerForActivityResult
            val imported = OcrAutoClickApp.instance.repository.importFromJson(json)
            OcrAutoClickApp.instance.settings.activeScriptId = imported.id
            Toast.makeText(this, "Đã nhập kịch bản \"${imported.name}\"", Toast.LENGTH_SHORT).show()
        } catch (t: Throwable) {
            Toast.makeText(this, "File JSON không hợp lệ: ${t.message}", Toast.LENGTH_LONG).show()
        }
    }

    private val importCustomModelFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@registerForActivityResult
        val fileName = pendingCustomFileTarget.ifBlank { return@registerForActivityResult }
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    val dest = File(OcrAutoClickApp.instance.ocrEngine.customModelDir, fileName)
                    contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(dest).use { output -> input.copyTo(output) }
                    }
                    true
                } catch (_: Exception) {
                    false
                }
            }
            if (ok) {
                OcrAutoClickApp.instance.ocrEngine.release()
                Toast.makeText(this@MainActivity, "Đã nhập $fileName", Toast.LENGTH_SHORT).show()
                updateSettingsInfo()
            } else {
                Toast.makeText(this@MainActivity, "Lỗi khi nhập $fileName", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        setupNavigation()
        setupPermissionsCard()
        setupScriptsList()
        setupTesterTab()
        setupSettingsTab()
        observeFlows()
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionBadges()
        refreshOverlayButtonLabel()
    }

    override fun onDestroy() {
        testScreenBitmap?.recycle()
        testTemplateBitmap?.recycle()
        super.onDestroy()
    }

    private fun setupNavigation() {
        binding.bottomNav.setOnItemSelectedListener { item ->
            binding.tabScripts.isVisible = item.itemId == R.id.nav_scripts
            binding.tabTester.isVisible = item.itemId == R.id.nav_tester
            binding.tabSettings.isVisible = item.itemId == R.id.nav_settings
            true
        }
    }

    private fun setupPermissionsCard() {
        binding.btnPermA11y.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            Toast.makeText(this, "Tìm và bật \"AutoClick OCR\"", Toast.LENGTH_LONG).show()
        }

        binding.btnPermOverlay.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            } else {
                Toast.makeText(this, "Đã cấp quyền hiển thị nổi", Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnPermCapture.setOnClickListener {
            if (ScreenCaptureService.isActive()) {
                ScreenCaptureService.stop(this)
            } else {
                ScreenCapturePermissionActivity.launch(this)
            }
        }

        binding.btnToggleOverlayService.setOnClickListener {
            if (FloatingOverlayService.isRunning) {
                FloatingOverlayService.stop(this)
                binding.root.postDelayed({ refreshOverlayButtonLabel() }, 250)
            } else {
                if (!Settings.canDrawOverlays(this)) {
                    Toast.makeText(this, "Hãy cấp quyền hiển thị trên ứng dụng khác trước", Toast.LENGTH_LONG).show()
                    binding.btnPermOverlay.performClick()
                    return@setOnClickListener
                }
                FloatingOverlayService.start(this)
                binding.root.postDelayed({ refreshOverlayButtonLabel() }, 250)
            }
        }
    }

    private fun refreshOverlayButtonLabel() {
        binding.btnToggleOverlayService.text =
            if (FloatingOverlayService.isRunning) "Tắt thanh công cụ nổi" else "Mở thanh công cụ nổi"
    }

    private fun refreshPermissionBadges() {
        val a11yOk = AutoClickAccessibilityService.isConnected()
        binding.tvStatusA11y.text = if (a11yOk) "Đã bật" else "Chưa bật"
        binding.tvStatusA11y.setTextColor(
            ContextCompat.getColor(this, if (a11yOk) R.color.status_ok else R.color.status_err)
        )
        binding.btnPermA11y.text = if (a11yOk) "Cài đặt" else "Bật"

        val overlayOk = Settings.canDrawOverlays(this)
        binding.tvStatusOverlay.text = if (overlayOk) "Đã cấp" else "Chưa cấp"
        binding.tvStatusOverlay.setTextColor(
            ContextCompat.getColor(this, if (overlayOk) R.color.status_ok else R.color.status_err)
        )
        binding.btnPermOverlay.text = if (overlayOk) "Xong" else "Cấp"

        val captureOk = ScreenCaptureService.isActive()
        binding.tvStatusCapture.text = when {
            captureOk -> "Đang hoạt động (tốc độ cao)"
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> "Tùy chọn (Android 11+ tự dùng Trợ năng)"
            else -> "Cần bật để quét OCR trên Android 8–10"
        }
        binding.tvStatusCapture.setTextColor(
            ContextCompat.getColor(
                this,
                when {
                    captureOk -> R.color.status_ok
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> R.color.status_warn
                    else -> R.color.status_err
                }
            )
        )
        binding.btnPermCapture.text = if (captureOk) "Tắt" else "Bật"
    }

    private fun setupScriptsList() {
        val app = OcrAutoClickApp.instance
        scriptsAdapter = ScriptsAdapter(
            onSelect = { script ->
                app.settings.activeScriptId = script.id
                scriptsAdapter.setActiveId(script.id)
                Toast.makeText(this, "Đã chọn chạy: \"${script.name}\"", Toast.LENGTH_SHORT).show()
            },
            onEdit = { script ->
                ScriptEditorActivity.open(this, script.id)
            },
            onExport = { script ->
                val json = app.repository.exportToJson(script)
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "application/json"
                    putExtra(Intent.EXTRA_SUBJECT, "${script.name}.json")
                    putExtra(Intent.EXTRA_TEXT, json)
                }
                startActivity(Intent.createChooser(share, "Xuất kịch bản JSON"))
            },
            onDelete = { script ->
                MaterialAlertDialogBuilder(this)
                    .setTitle("Xóa kịch bản?")
                    .setMessage("Xóa vĩnh viễn \"${script.name}\"?")
                    .setNegativeButton("Hủy", null)
                    .setPositiveButton("Xóa") { _, _ ->
                        app.repository.delete(script.id)
                        if (app.settings.activeScriptId == script.id) {
                            app.settings.activeScriptId = app.repository.getAll().firstOrNull()?.id
                        }
                    }
                    .show()
            }
        )

        binding.rvScripts.layoutManager = LinearLayoutManager(this)
        binding.rvScripts.adapter = scriptsAdapter

        binding.btnNewScript.setOnClickListener {
            val created = app.repository.save(MacroScript(name = "Kịch bản ${app.repository.getAll().size + 1}"))
            app.settings.activeScriptId = created.id
            ScriptEditorActivity.open(this, created.id)
        }

        binding.btnImportScript.setOnClickListener {
            importJsonLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
        }
    }

    private fun setupTesterTab() {
        binding.btnPickTestImage.setOnClickListener { pickTestImage.launch("image/*") }
        binding.btnPickTemplateImage.setOnClickListener { pickTemplateImage.launch("image/*") }

        binding.btnRunOcrTest.setOnClickListener {
            val bmp = testScreenBitmap ?: run {
                Toast.makeText(this, "Hãy chọn ảnh màn hình trước", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            binding.tvTesterSummary.text = "Đang chạy PaddleOCR (ONNX Runtime)..."
            binding.btnRunOcrTest.isEnabled = false
            lifecycleScope.launch {
                try {
                    val result = withContext(Dispatchers.Default) {
                        OcrAutoClickApp.instance.ocrEngine.recognize(bmp)
                    }
                    binding.viewAnnotatedImage.setImageAndResults(bmp, boxes = result.boxes)
                    binding.tvTesterSummary.text =
                        "Tìm thấy ${result.boxes.size} vùng chữ • Thời gian: ${result.inferenceMs}ms"
                    binding.tvTesterResults.text = if (result.boxes.isEmpty()) {
                        "(Không phát hiện chữ nào)"
                    } else {
                        result.boxes.mapIndexed { i, b ->
                            "${i + 1}. \"${b.text}\"  [${(b.confidence * 100).toInt()}%]  tâm=(${b.centerX.toInt()},${b.centerY.toInt()})"
                        }.joinToString("\n")
                    }
                } catch (t: Throwable) {
                    binding.tvTesterSummary.text = "Lỗi OCR: ${t.message}"
                    binding.tvTesterResults.text = t.stackTraceToString().take(600)
                } finally {
                    binding.btnRunOcrTest.isEnabled = true
                }
            }
        }

        binding.btnRunTemplateTest.setOnClickListener {
            val screen = testScreenBitmap ?: run {
                Toast.makeText(this, "Hãy chọn ảnh màn hình trước", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val tpl = testTemplateBitmap ?: run {
                Toast.makeText(this, "Hãy chọn ảnh mẫu trước", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            binding.tvTesterSummary.text = "Đang tìm ảnh mẫu bằng OpenCV..."
            lifecycleScope.launch {
                val match = withContext(Dispatchers.Default) {
                    ImageTemplateMatcher.findBestCandidate(screen, tpl, multiScale = true)
                }
                if (match != null) {
                    binding.viewAnnotatedImage.setImageAndResults(screen, match = match)
                    binding.tvTesterSummary.text =
                        "Độ khớp cao nhất: ${(match.score * 100).toInt()}% • Tỉ lệ: x${"%.2f".format(match.scale)} • ${match.elapsedMs}ms"
                    binding.tvTesterResults.text =
                        "Tâm: (${match.centerX.toInt()}, ${match.centerY.toInt()})\nKhung: [${match.left.toInt()}, ${match.top.toInt()}, ${match.right.toInt()}, ${match.bottom.toInt()}]"
                } else {
                    binding.tvTesterSummary.text = "Không khớp (ảnh mẫu lớn hơn ảnh màn hình hoặc OpenCV lỗi)"
                }
            }
        }

        binding.viewAnnotatedImage.onBoxTapped = { box, _ ->
            Toast.makeText(
                this,
                "\"${box.text}\" (${(box.confidence * 100).toInt()}%) tại (${box.centerX.toInt()}, ${box.centerY.toInt()})",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun setupSettingsTab() {
        val settings = OcrAutoClickApp.instance.settings
        binding.etOcrThreads.setText(settings.ocrThreads.toString())
        binding.etDetMaxSide.setText(settings.detMaxSide.toString())
        binding.etPollInterval.setText(settings.pollIntervalMs.toString())
        binding.etRandomOffset.setText(settings.randomOffsetPx.toString())
        binding.swTapIndicator.isChecked = settings.showTapIndicator
        binding.swVolumeStop.isChecked = settings.volumeDownEmergencyStop
        binding.swUseCustomModel.isChecked = settings.useCustomModel
        updateSettingsInfo()

        binding.btnSaveSettings.setOnClickListener {
            settings.ocrThreads = binding.etOcrThreads.text.toString().toIntOrNull() ?: 4
            settings.detMaxSide = binding.etDetMaxSide.text.toString().toIntOrNull() ?: 960
            settings.pollIntervalMs = binding.etPollInterval.text.toString().toLongOrNull() ?: 450L
            settings.randomOffsetPx = binding.etRandomOffset.text.toString().toIntOrNull() ?: 4
            settings.showTapIndicator = binding.swTapIndicator.isChecked
            settings.volumeDownEmergencyStop = binding.swVolumeStop.isChecked
            settings.useCustomModel = binding.swUseCustomModel.isChecked
            OcrAutoClickApp.instance.ocrEngine.release()
            updateSettingsInfo()
            Toast.makeText(this, "Đã lưu cài đặt", Toast.LENGTH_SHORT).show()
        }

        binding.btnImportCustomDet.setOnClickListener {
            pendingCustomFileTarget = "det.onnx"
            importCustomModelFile.launch(arrayOf("*/*"))
        }
        binding.btnImportCustomRec.setOnClickListener {
            pendingCustomFileTarget = "rec.onnx"
            importCustomModelFile.launch(arrayOf("*/*"))
        }
        binding.btnImportCustomDict.setOnClickListener {
            pendingCustomFileTarget = "dict.txt"
            importCustomModelFile.launch(arrayOf("text/plain", "*/*"))
        }

        binding.btnClearLogs.setOnClickListener {
            OcrAutoClickApp.instance.macroRunner.clearLogs()
        }
    }

    private fun updateSettingsInfo() {
        val engine = OcrAutoClickApp.instance.ocrEngine
        val customNote = if (engine.hasCustomModelFiles()) " (đã đủ 3 file custom)" else ""
        binding.tvActiveModelLabel.text = "Model: ${engine.activeModelLabel()}$customNote"
    }

    private fun observeFlows() {
        val app = OcrAutoClickApp.instance
        lifecycleScope.launch {
            app.repository.scriptsFlow.collectLatest { list ->
                val activeId = app.settings.activeScriptId ?: list.firstOrNull()?.id
                if (activeId != null && app.settings.activeScriptId == null) {
                    app.settings.activeScriptId = activeId
                }
                scriptsAdapter.submit(list, activeId)
                binding.tvEmptyScripts.isVisible = list.isEmpty()
            }
        }
        lifecycleScope.launch {
            AutoClickAccessibilityService.isConnectedFlow.collectLatest {
                refreshPermissionBadges()
            }
        }
        lifecycleScope.launch {
            ScreenCaptureService.isActiveFlow.collectLatest {
                refreshPermissionBadges()
            }
        }
        lifecycleScope.launch {
            app.macroRunner.logs.collectLatest { entries ->
                binding.tvLogsContent.text = if (entries.isEmpty()) {
                    "Chưa có nhật ký."
                } else {
                    entries.asReversed().joinToString("\n") { "[${it.timestamp}] ${it.level}: ${it.message}" }
                }
            }
        }
    }

    private fun loadBitmap(uri: Uri): Bitmap? = try {
        contentResolver.openInputStream(uri)?.use { stream ->
            val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
            BitmapFactory.decodeStream(stream, null, opts)
        }
    } catch (t: Throwable) {
        Toast.makeText(this, "Không đọc được ảnh: ${t.message}", Toast.LENGTH_SHORT).show()
        null
    }

    private class ScriptsAdapter(
        private val onSelect: (MacroScript) -> Unit,
        private val onEdit: (MacroScript) -> Unit,
        private val onExport: (MacroScript) -> Unit,
        private val onDelete: (MacroScript) -> Unit
    ) : RecyclerView.Adapter<ScriptsAdapter.VH>() {

        private var items: List<MacroScript> = emptyList()
        private var activeId: String? = null

        fun submit(list: List<MacroScript>, active: String?) {
            items = list
            activeId = active
            notifyDataSetChanged()
        }

        fun setActiveId(id: String?) {
            activeId = id
            notifyDataSetChanged()
        }

        class VH(view: View) : RecyclerView.ViewHolder(view) {
            val tvName: TextView = view.findViewById(R.id.tv_script_name)
            val tvMeta: TextView = view.findViewById(R.id.tv_script_meta)
            val tvDesc: TextView = view.findViewById(R.id.tv_script_desc)
            val tvBadge: TextView = view.findViewById(R.id.tv_active_badge)
            val btnSelect: MaterialButton = view.findViewById(R.id.btn_script_select)
            val btnEdit: MaterialButton = view.findViewById(R.id.btn_script_edit)
            val btnExport: MaterialButton = view.findViewById(R.id.btn_script_export)
            val btnDelete: ImageButton = view.findViewById(R.id.btn_script_delete)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_script, parent, false)
            return VH(v)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val s = items[position]
            val isActive = s.id == activeId
            holder.tvName.text = s.name
            val loopText = if (s.loopCount == 0) "lặp vô hạn" else "lặp ${s.loopCount} lần"
            holder.tvMeta.text = "${s.steps.size} bước • $loopText"
            holder.tvDesc.isVisible = s.description.isNotBlank()
            holder.tvDesc.text = s.description
            holder.tvBadge.isVisible = isActive
            holder.btnSelect.text = if (isActive) "Đang chọn" else "Chọn chạy"

            holder.btnSelect.setOnClickListener { onSelect(s) }
            holder.btnEdit.setOnClickListener { onEdit(s) }
            holder.btnExport.setOnClickListener { onExport(s) }
            holder.btnDelete.setOnClickListener { onDelete(s) }
        }
    }
}
