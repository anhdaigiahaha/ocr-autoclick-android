package com.ocrautoclick.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.os.Build
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.view.KeyEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import com.ocrautoclick.OcrAutoClickApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.Executors
import kotlin.coroutines.resume

class AutoClickAccessibilityService : AccessibilityService() {

    private val screenshotExecutor = Executors.newSingleThreadExecutor()
    private var lastScreenshotAtMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _connected.value = true
        Log.i(TAG, "AccessibilityService connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Events not required for gesture/OCR polling loop
    }

    override fun onInterrupt() {
        Log.w(TAG, "AccessibilityService interrupted")
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            val app = OcrAutoClickApp.instance
            if (app.settings.volumeDownEmergencyStop && app.macroRunner.isRunning()) {
                app.macroRunner.stop("Đã dừng khẩn cấp bằng nút Giảm âm lượng")
                return true
            }
        }
        return super.onKeyEvent(event)
    }

    override fun onDestroy() {
        screenshotExecutor.shutdownNow()
        if (instance === this) {
            instance = null
            _connected.value = false
        }
        super.onDestroy()
    }

    fun getScreenSize(): Pair<Int, Int> {
        val wm = getSystemService(WindowManager::class.java)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.currentWindowMetrics.bounds
            b.width() to b.height()
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            dm.widthPixels to dm.heightPixels
        }
    }

    suspend fun performTap(x: Float, y: Float, durationMs: Long = 45L): Boolean {
        val (w, h) = getScreenSize()
        val cx = x.coerceIn(1f, (w - 1).coerceAtLeast(1).toFloat())
        val cy = y.coerceIn(1f, (h - 1).coerceAtLeast(1).toFloat())
        val path = Path().apply { moveTo(cx, cy) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(1L, 10000L))
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGestureAwait(gesture)
    }

    suspend fun performSwipe(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long = 350L
    ): Boolean {
        val (w, h) = getScreenSize()
        val sx = startX.coerceIn(1f, (w - 1).coerceAtLeast(1).toFloat())
        val sy = startY.coerceIn(1f, (h - 1).coerceAtLeast(1).toFloat())
        val ex = endX.coerceIn(1f, (w - 1).coerceAtLeast(1).toFloat())
        val ey = endY.coerceIn(1f, (h - 1).coerceAtLeast(1).toFloat())
        val path = Path().apply {
            moveTo(sx, sy)
            lineTo(ex, ey)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(50L, 10000L))
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGestureAwait(gesture)
    }

    private suspend fun dispatchGestureAwait(gesture: GestureDescription): Boolean =
        suspendCancellableCoroutine { cont ->
            val accepted = dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(false)
                    }
                },
                null
            )
            if (!accepted && cont.isActive) {
                cont.resume(false)
            }
        }

    /**
     * Captures the screen via AccessibilityService.takeScreenshot() (Android 11 / API 30+).
     * Returns a software ARGB_8888 Bitmap safe for OpenCV and pixel access.
     */
    suspend fun captureScreenshotApi30(): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null

        // Respect Android's internal takeScreenshot throttle (~1000ms)
        val elapsed = System.currentTimeMillis() - lastScreenshotAtMs
        if (elapsed in 0..340) {
            kotlinx.coroutines.delay(350L - elapsed)
        }

        return suspendCancellableCoroutine { cont ->
            try {
                takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    screenshotExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            lastScreenshotAtMs = System.currentTimeMillis()
                            val hardwareBuffer = screenshot.hardwareBuffer
                            val colorSpace = screenshot.colorSpace
                            try {
                                val hwBitmap = Bitmap.wrapHardwareBuffer(hardwareBuffer, colorSpace)
                                val softBitmap = hwBitmap?.copy(Bitmap.Config.ARGB_8888, false)
                                hwBitmap?.recycle()
                                if (cont.isActive) cont.resume(softBitmap)
                                else softBitmap?.recycle()
                            } catch (t: Throwable) {
                                Log.e(TAG, "Failed converting screenshot buffer", t)
                                if (cont.isActive) cont.resume(null)
                            } finally {
                                hardwareBuffer.close()
                            }
                        }

                        override fun onFailure(errorCode: Int) {
                            Log.w(TAG, "takeScreenshot failed with errorCode=$errorCode")
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                )
            } catch (t: Throwable) {
                Log.e(TAG, "takeScreenshot exception", t)
                if (cont.isActive) cont.resume(null)
            }
        }
    }

    fun pressBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun pressHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

    companion object {
        private const val TAG = "AutoClickA11y"

        @Volatile
        var instance: AutoClickAccessibilityService? = null
            private set

        private val _connected = MutableStateFlow(false)
        val isConnectedFlow: StateFlow<Boolean> = _connected.asStateFlow()

        fun isConnected(): Boolean = instance != null
    }
}
