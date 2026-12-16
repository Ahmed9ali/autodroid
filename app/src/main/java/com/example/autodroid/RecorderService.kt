package com.example.autodroid

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager
import android.widget.Toast
import java.io.File
import kotlin.math.min

/** Foreground service that records the screen to an MP4 while the step recorder runs. */
class RecorderService : Service() {

    companion object {
        @Volatile var instance: RecorderService? = null
    }

    private var projection: MediaProjection? = null
    private var recorder: MediaRecorder? = null
    private var display: VirtualDisplay? = null
    private var outFile: File? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        instance = this
        startInForeground()
        val code = intent?.getIntExtra("code", 0) ?: 0
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33)
            intent?.getParcelableExtra("data", Intent::class.java)
        else @Suppress("DEPRECATION") intent?.getParcelableExtra("data")

        if (data == null) {
            fail("No screen-capture permission")
            return START_NOT_STICKY
        }
        try {
            startRecording(code, data)
            Recorder.activate(outFile?.absolutePath.orEmpty())
        } catch (e: Exception) {
            fail("Video recording failed: ${e.message}")
        }
        return START_NOT_STICKY
    }

    private fun fail(msg: String) {
        Toast.makeText(this, "$msg – recording steps only", Toast.LENGTH_LONG).show()
        release()
        instance = null
        stopSelf()
        Recorder.activate("")
    }

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("rec", "Recording", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "rec")
            .setContentTitle("AutoDroid is recording")
            .setContentText("Capturing screen video and steps")
            .setSmallIcon(android.R.drawable.presence_video_online)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else startForeground(1, n)
    }

    private fun startRecording(code: Int, data: Intent) {
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val proj = mpm.getMediaProjection(code, data) ?: return
        proj.registerCallback(object : MediaProjection.Callback() {}, Handler(Looper.getMainLooper()))
        projection = proj

        val dm = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(dm)
        val scale = min(1f, 1280f / maxOf(dm.widthPixels, dm.heightPixels))
        val w = (dm.widthPixels * scale).toInt() and 1.inv()
        val h = (dm.heightPixels * scale).toInt() and 1.inv()

        val dir = File(filesDir, "videos").apply { mkdirs() }
        val f = File(dir, "rec_${System.currentTimeMillis()}.mp4")
        outFile = f

        val rec = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else @Suppress("DEPRECATION") MediaRecorder()
        rec.setVideoSource(MediaRecorder.VideoSource.SURFACE)
        rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        rec.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
        rec.setVideoSize(w, h)
        rec.setVideoFrameRate(30)
        rec.setVideoEncodingBitRate(4_000_000)
        rec.setOutputFile(f.absolutePath)
        rec.prepare()
        recorder = rec

        display = proj.createVirtualDisplay(
            "autodroid", w, h, dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, rec.surface, null, null
        )
        rec.start()
    }

    private fun release() {
        runCatching { recorder?.release() }
        runCatching { display?.release() }
        runCatching { projection?.stop() }
        recorder = null; display = null; projection = null
    }

    /** Stops the video and returns the saved file path, or null if nothing usable was recorded. */
    fun finish(): String? {
        var ok = true
        runCatching { recorder?.stop() }.onFailure { ok = false }
        release()
        val f = outFile
        instance = null
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
        return if (ok && f != null && f.exists() && f.length() > 0) f.absolutePath
        else { f?.delete(); null }
    }

    override fun onDestroy() {
        release()
        if (instance === this) instance = null
        super.onDestroy()
    }
}
