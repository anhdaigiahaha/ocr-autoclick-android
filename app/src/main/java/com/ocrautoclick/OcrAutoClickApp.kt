package com.ocrautoclick

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.util.Log
import com.ocrautoclick.data.AppSettings
import com.ocrautoclick.data.MacroRepository
import com.ocrautoclick.data.TemplateStore
import com.ocrautoclick.ocr.PaddleOcrEngine
import com.ocrautoclick.service.MacroRunner
import org.opencv.android.OpenCVLoader

class OcrAutoClickApp : Application() {

    lateinit var settings: AppSettings
        private set
    lateinit var repository: MacroRepository
        private set
    lateinit var templateStore: TemplateStore
        private set
    lateinit var ocrEngine: PaddleOcrEngine
        private set
    lateinit var macroRunner: MacroRunner
        private set

    var isOpenCvReady: Boolean = false
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this

        isOpenCvReady = try {
            OpenCVLoader.initLocal()
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to initialize OpenCV", t)
            false
        }
        Log.i(TAG, "OpenCV initialized: $isOpenCvReady")

        createNotificationChannels()

        settings = AppSettings(this)
        templateStore = TemplateStore(this)
        repository = MacroRepository(this)
        ocrEngine = PaddleOcrEngine(this, settings)
        macroRunner = MacroRunner(this, ocrEngine, templateStore, settings)
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val overlayChannel = NotificationChannel(
                CHANNEL_OVERLAY,
                getString(R.string.channel_overlay_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.channel_overlay_desc)
                setShowBadge(false)
            }
            val captureChannel = NotificationChannel(
                CHANNEL_CAPTURE,
                getString(R.string.channel_capture_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.channel_capture_desc)
                setShowBadge(false)
            }
            nm.createNotificationChannel(overlayChannel)
            nm.createNotificationChannel(captureChannel)
        }
    }

    companion object {
        private const val TAG = "OcrAutoClickApp"
        const val CHANNEL_OVERLAY = "overlay_service"
        const val CHANNEL_CAPTURE = "capture_service"

        @Volatile
        lateinit var instance: OcrAutoClickApp
            private set
    }
}
