package com.ocrautoclick.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.ocrautoclick.OcrAutoClickApp
import com.ocrautoclick.R
import com.ocrautoclick.model.ActionType
import com.ocrautoclick.model.MacroScript
import com.ocrautoclick.model.MacroStep
import com.ocrautoclick.model.TextMatchMode
import com.ocrautoclick.ui.CrosshairPickerView
import com.ocrautoclick.ui.MainActivity
import com.ocrautoclick.ui.OcrResultsOverlayView
import com.ocrautoclick.ui.RegionCropOverlayView
import com.ocrautoclick.ui.TapRippleView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

class FloatingOverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var toolbarView: View
    private lateinit var toolbarParams: WindowManager.LayoutParams
    private lateinit var statusTv: TextView
    private lateinit var playPauseBtn: ImageButton

    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var auxiliaryOverlay: View? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        windowManager = getSystemService(WindowManager::class.java)

        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Vui lòng cấp quyền hiển thị trên ứng dụng khác", Toast.LENGTH_LONG).show()
            stopSelf()
            return
        }

        startForegroundInternal()
        createToolbarOverlay()
        attachRunnerHooks()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startForegroundInternal() {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification: Notification = NotificationCompat.Builder(this, OcrAutoClickApp.CHANNEL_OVERLAY)
            .setSmallIcon(R.drawable.ic_target)
            .setContentTitle(getString(R.string.notif_overlay_title))
            .setContentText(getString(R.string.notif_overlay_text))
            .setOngoing(true)
            .setContentIntent(openIntent)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    @SuppressLint("InflateParams", "ClickableViewAccessibility")
    private fun createToolbarOverlay() {
        toolbarView = LayoutInflater.from(this).inflate(R.layout.overlay_toolbar, null)
        statusTv = toolbarView.findViewById(R.id.tv_overlay_status)
        playPauseBtn = toolbarView.findViewById(R.id.btn_overlay_play_pause)

        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        toolbarParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 180
        }

        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var dragging = false

        toolbarView.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = toolbarParams.x
                    initialY = toolbarParams.y
                    touchX = event.rawX
                    touchY = event.rawY
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > 8 || abs(dy) > 8) dragging = true
                    toolbarParams.x = initialX + dx
                    toolbarParams.y = initialY + dy
                    try { windowManager.updateViewLayout(toolbarView, toolbarParams) } catch (_: Exception) {}
                    true
                }
                else -> dragging
            }
        }

        playPauseBtn.setOnClickListener { handlePlayPause() }
        toolbarView.findViewById<ImageButton>(R.id.btn_overlay_stop).setOnClickListener {
            OcrAutoClickApp.instance.macroRunner.stop("Đã dừng từ thanh nổi")
        }
        toolbarView.findViewById<ImageButton>(R.id.btn_overlay_ocr_scan).setOnClickListener {
            performInteractiveOcrScan()
        }
        toolbarView.findViewById<ImageButton>(R.id.btn_overlay_add_point).setOnClickListener {
            openCrosshairPicker()
        }
        toolbarView.findViewById<ImageButton>(R.id.btn_overlay_crop_template).setOnClickListener {
            openTemplateCropPicker()
        }
        toolbarView.findViewById<ImageButton>(R.id.btn_overlay_close).setOnClickListener {
            OcrAutoClickApp.instance.macroRunner.stop("Đã đóng thanh nổi")
            stopSelf()
        }

        windowManager.addView(toolbarView, toolbarParams)
    }

    private fun attachRunnerHooks() {
        val runner = OcrAutoClickApp.instance.macroRunner
        runner.tapFeedbackListener = { x, y -> showTapRipple(x, y) }
        runner.overlayVisibilityHook = { visible ->
            mainHandler.post {
                if (::toolbarView.isInitialized) {
                    toolbarView.visibility = if (visible) View.VISIBLE else View.INVISIBLE
                }
            }
        }

        serviceScope.launch {
            runner.state.collectLatest { st ->
                statusTv.text = st.message
                playPauseBtn.setImageResource(
                    if (st.status == RunnerStatus.RUNNING) R.drawable.ic_pause else R.drawable.ic_play
                )
            }
        }
    }

    private fun activeScript(): MacroScript {
        val app = OcrAutoClickApp.instance
        val existing = app.repository.getById(app.settings.activeScriptId)
            ?: app.repository.getAll().firstOrNull()
        if (existing != null) return existing
        return app.repository.save(MacroScript(name = "Kịch bản nhanh")).also {
            app.settings.activeScriptId = it.id
        }
    }

    private fun handlePlayPause() {
        val app = OcrAutoClickApp.instance
        if (!AutoClickAccessibilityService.isConnected()) {
            Toast.makeText(this, "Hãy bật dịch vụ Trợ năng (Accessibility) trước", Toast.LENGTH_LONG).show()
            return
        }
        val runner = app.macroRunner
        when (runner.state.value.status) {
            RunnerStatus.IDLE -> {
                val script = activeScript()
                app.settings.activeScriptId = script.id
                runner.start(script)
            }
            RunnerStatus.RUNNING, RunnerStatus.PAUSED -> runner.togglePause()
        }
    }

    private fun performInteractiveOcrScan() {
        val app = OcrAutoClickApp.instance
        serviceScope.launch {
            statusTv.text = "Đang chụp & nhận diện OCR..."
            toolbarView.visibility = View.INVISIBLE
            delay(140L)
            val bmp = ScreenCaptureService.captureBestEffort()
            toolbarView.visibility = View.VISIBLE

            if (bmp == null) {
                statusTv.text = "Chưa chụp được màn hình"
                Toast.makeText(
                    this@FloatingOverlayService,
                    "Hãy bật dịch vụ Trợ năng (Android 11+) hoặc cấp quyền Chụp màn hình trong app",
                    Toast.LENGTH_LONG
                ).show()
                return@launch
            }

            val result = withContext(Dispatchers.Default) {
                try {
                    app.ocrEngine.recognize(bmp)
                } finally {
                    bmp.recycle()
                }
            }
            statusTv.text = "Thấy ${result.boxes.size} vùng chữ (${result.inferenceMs}ms)"

            val overlay = OcrResultsOverlayView(
                context = this@FloatingOverlayService,
                boxes = result.boxes,
                inferenceMs = result.inferenceMs,
                onBoxPicked = { box ->
                    removeAuxiliaryOverlay()
                    val script = activeScript()
                    val newStep = MacroStep(
                        name = "OCR Click: ${box.text.take(24)}",
                        type = ActionType.OCR_CLICK,
                        targetText = box.text,
                        matchMode = TextMatchMode.FUZZY_NO_DIACRITICS,
                        minConfidence = 0.45f,
                        timeoutMs = 5000L,
                        delayAfterMs = 500L
                    )
                    app.repository.save(script.copy(steps = script.steps + newStep))
                    app.settings.activeScriptId = script.id
                    Toast.makeText(
                        this@FloatingOverlayService,
                        "Đã thêm bước OCR Click: \"${box.text}\" vào \"${script.name}\"",
                        Toast.LENGTH_SHORT
                    ).show()
                },
                onDismiss = { removeAuxiliaryOverlay() }
            )
            showAuxiliaryOverlay(overlay)
        }
    }

    private fun openCrosshairPicker() {
        val picker = CrosshairPickerView(
            context = this,
            onConfirm = { nx, ny ->
                removeAuxiliaryOverlay()
                val app = OcrAutoClickApp.instance
                val script = activeScript()
                val step = MacroStep(
                    name = "Click (${(nx * 100).toInt()}%, ${(ny * 100).toInt()}%)",
                    type = ActionType.CLICK_POINT,
                    x = nx,
                    y = ny,
                    delayAfterMs = 450L
                )
                app.repository.save(script.copy(steps = script.steps + step))
                app.settings.activeScriptId = script.id
                Toast.makeText(this, "Đã thêm Click (${(nx * 100).toInt()}%, ${(ny * 100).toInt()}%)", Toast.LENGTH_SHORT).show()
            },
            onCancel = { removeAuxiliaryOverlay() }
        )
        showAuxiliaryOverlay(picker)
    }

    private fun openTemplateCropPicker() {
        val cropper = RegionCropOverlayView(
            context = this,
            title = "Kéo khung quanh nút/hình muốn làm ảnh mẫu",
            onRegionSelected = { region ->
                removeAuxiliaryOverlay()
                serviceScope.launch {
                    statusTv.text = "Đang cắt ảnh mẫu..."
                    toolbarView.visibility = View.INVISIBLE
                    delay(140L)
                    val bmp = ScreenCaptureService.captureBestEffort()
                    toolbarView.visibility = View.VISIBLE
                    if (bmp == null) {
                        statusTv.text = "Chưa chụp được màn hình"
                        Toast.makeText(this@FloatingOverlayService, "Cần bật Trợ năng hoặc Chụp màn hình", Toast.LENGTH_LONG).show()
                        return@launch
                    }
                    val fileName = withContext(Dispatchers.Default) {
                        try {
                            val b = region.toPixelBounds(bmp.width, bmp.height)
                            val crop = Bitmap.createBitmap(bmp, b[0], b[1], b[2], b[3])
                            try {
                                OcrAutoClickApp.instance.templateStore.saveTemplate(crop, "btn")
                            } finally {
                                crop.recycle()
                            }
                        } finally {
                            bmp.recycle()
                        }
                    }
                    val app = OcrAutoClickApp.instance
                    val script = activeScript()
                    val step = MacroStep(
                        name = "Ảnh Click ($fileName)",
                        type = ActionType.IMAGE_CLICK,
                        templateFileName = fileName,
                        matchThreshold = 0.80f,
                        timeoutMs = 5000L,
                        delayAfterMs = 500L
                    )
                    app.repository.save(script.copy(steps = script.steps + step))
                    app.settings.activeScriptId = script.id
                    statusTv.text = "Đã lưu ảnh mẫu: $fileName"
                    Toast.makeText(this@FloatingOverlayService, "Đã thêm bước Ảnh Click vào \"${script.name}\"", Toast.LENGTH_SHORT).show()
                }
            },
            onCancel = { removeAuxiliaryOverlay() }
        )
        showAuxiliaryOverlay(cropper)
    }

    private fun showAuxiliaryOverlay(view: View) {
        removeAuxiliaryOverlay()
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )
        auxiliaryOverlay = view
        windowManager.addView(view, params)
    }

    private fun removeAuxiliaryOverlay() {
        auxiliaryOverlay?.let {
            try { windowManager.removeView(it) } catch (_: Exception) {}
        }
        auxiliaryOverlay = null
    }

    private fun showTapRipple(x: Float, y: Float) {
        mainHandler.post {
            val ripple = TapRippleView(this, x, y)
            val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            )
            try {
                windowManager.addView(ripple, params)
                mainHandler.postDelayed({
                    try { windowManager.removeView(ripple) } catch (_: Exception) {}
                }, 220L)
            } catch (_: Exception) {}
        }
    }

    override fun onDestroy() {
        isRunning = false
        val runner = OcrAutoClickApp.instance.macroRunner
        runner.tapFeedbackListener = null
        runner.overlayVisibilityHook = null
        removeAuxiliaryOverlay()
        if (::toolbarView.isInitialized) {
            try { windowManager.removeView(toolbarView) } catch (_: Exception) {}
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val NOTIF_ID = 2002
        const val ACTION_STOP = "com.ocrautoclick.overlay.STOP"

        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, FloatingOverlayService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, FloatingOverlayService::class.java))
        }
    }
}
