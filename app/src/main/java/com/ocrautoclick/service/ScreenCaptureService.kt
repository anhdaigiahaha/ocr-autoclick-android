package com.ocrautoclick.service

import android.app.Activity
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.ocrautoclick.OcrAutoClickApp
import com.ocrautoclick.R
import com.ocrautoclick.ui.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Foreground service hosting MediaProjection for fast, continuous screen capture (Android 8–15).
 * Automatically handles row-stride padding and display density/dimensions.
 */
class ScreenCaptureService : Service() {

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var bgThread: HandlerThread? = null
    private var bgHandler: Handler? = null

    private val frameLock = Any()
    private var latestFrame: Bitmap? = null

    private var screenW = 0
    private var screenH = 0
    private var densityDpi = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        bgThread = HandlerThread("ScreenCaptureThread").also { it.start() }
        bgHandler = Handler(bgThread!!.looper)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopCapture()
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_START -> {
                startForegroundInternal()
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val data: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                if (resultCode == Activity.RESULT_OK && data != null) {
                    startProjection(resultCode, data)
                } else {
                    Log.w(TAG, "Missing MediaProjection permission result")
                    stopSelf()
                }
            }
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
        val notification: Notification = NotificationCompat.Builder(this, OcrAutoClickApp.CHANNEL_CAPTURE)
            .setSmallIcon(R.drawable.ic_eye)
            .setContentTitle(getString(R.string.notif_capture_title))
            .setContentText(getString(R.string.notif_capture_text))
            .setOngoing(true)
            .setContentIntent(openIntent)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun startProjection(resultCode: Int, data: Intent) {
        stopCapture()

        val wm = getSystemService(WindowManager::class.java)
        val dm = DisplayMetrics()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            screenW = bounds.width()
            screenH = bounds.height()
            densityDpi = resources.configuration.densityDpi
        } else {
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            screenW = dm.widthPixels
            screenH = dm.heightPixels
            densityDpi = dm.densityDpi
        }

        val mpm = getSystemService(MediaProjectionManager::class.java)
        val proj = mpm.getMediaProjection(resultCode, data) ?: run {
            Log.e(TAG, "getMediaProjection returned null")
            stopSelf()
            return
        }
        mediaProjection = proj

        proj.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                Log.i(TAG, "MediaProjection stopped by system")
                stopCapture()
                stopSelf()
            }
        }, bgHandler)

        val reader = ImageReader.newInstance(screenW, screenH, PixelFormat.RGBA_8888, 2)
        imageReader = reader
        reader.setOnImageAvailableListener({ r ->
            var img: Image? = null
            try {
                img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
                val bmp = imageToBitmap(img) ?: return@setOnImageAvailableListener
                synchronized(frameLock) {
                    val old = latestFrame
                    latestFrame = bmp
                    old?.recycle()
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Frame capture error: ${t.message}")
            } finally {
                img?.close()
            }
        }, bgHandler)

        virtualDisplay = proj.createVirtualDisplay(
            "OcrAutoClickCapture",
            screenW,
            screenH,
            densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            bgHandler
        )

        _activeFlow.value = true
        Log.i(TAG, "MediaProjection started (${screenW}x$screenH @ ${densityDpi}dpi)")
    }

    private fun imageToBitmap(image: Image): Bitmap? {
        val planes = image.planes
        if (planes.isEmpty()) return null
        val buffer = planes[0].buffer
        val pixelStride = planes[0].pixelStride
        val rowStride = planes[0].rowStride
        val rowPadding = rowStride - pixelStride * image.width
        val paddedW = image.width + (rowPadding / pixelStride.coerceAtLeast(1))
        val paddedBmp = Bitmap.createBitmap(paddedW, image.height, Bitmap.Config.ARGB_8888)
        paddedBmp.copyPixelsFromBuffer(buffer)
        return if (paddedW == image.width) {
            paddedBmp
        } else {
            val cropped = Bitmap.createBitmap(paddedBmp, 0, 0, image.width, image.height)
            paddedBmp.recycle()
            cropped
        }
    }

    /** Returns a fresh mutable/software copy of the latest frame, safe to use and recycle by caller. */
    fun acquireLatestBitmapCopy(): Bitmap? {
        synchronized(frameLock) {
            val frame = latestFrame ?: return null
            if (frame.isRecycled) return null
            return frame.copy(Bitmap.Config.ARGB_8888, false)
        }
    }

    private fun stopCapture() {
        _activeFlow.value = false
        try { virtualDisplay?.release() } catch (_: Exception) {}
        virtualDisplay = null
        try { imageReader?.close() } catch (_: Exception) {}
        imageReader = null
        try { mediaProjection?.stop() } catch (_: Exception) {}
        mediaProjection = null
        synchronized(frameLock) {
            latestFrame?.recycle()
            latestFrame = null
        }
    }

    override fun onDestroy() {
        stopCapture()
        bgThread?.quitSafely()
        bgThread = null
        bgHandler = null
        if (instance === this) {
            instance = null
        }
        super.onDestroy()
    }

    companion object {
        private const val TAG = "ScreenCaptureService"
        private const val NOTIF_ID = 2001
        const val ACTION_START = "com.ocrautoclick.capture.START"
        const val ACTION_STOP = "com.ocrautoclick.capture.STOP"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"

        @Volatile
        var instance: ScreenCaptureService? = null
            private set

        private val _activeFlow = MutableStateFlow(false)
        val isActiveFlow: StateFlow<Boolean> = _activeFlow.asStateFlow()

        fun isActive(): Boolean = _activeFlow.value && instance != null

        fun start(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, ScreenCaptureService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.startService(
                Intent(context, ScreenCaptureService::class.java).apply { action = ACTION_STOP }
            )
        }

        /** Captures a bitmap via MediaProjection if active, else falls back to AccessibilityService (API 30+). */
        suspend fun captureBestEffort(): Bitmap? {
            val projBmp = instance?.takeIf { isActive() }?.acquireLatestBitmapCopy()
            if (projBmp != null) return projBmp
            return AutoClickAccessibilityService.instance?.captureScreenshotApi30()
        }
    }
}
