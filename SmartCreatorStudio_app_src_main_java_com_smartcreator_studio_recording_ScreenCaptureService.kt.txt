package com.smartcreator.studio.recording

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.smartcreator.studio.MainActivity
import java.io.File

class ScreenCaptureService : Service() {

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var compositor: VideoCompositor? = null
    private var lastOutputPath: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val dataIntent: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                val width = ensureEven(intent.getIntExtra(EXTRA_WIDTH, 1080))
                val height = ensureEven(intent.getIntExtra(EXTRA_HEIGHT, 1920))
                val fps = intent.getIntExtra(EXTRA_FPS, 30)
                val bitrate = intent.getIntExtra(EXTRA_BITRATE, 8)
                val useHevc = intent.getBooleanExtra(EXTRA_HEVC, false)
                val recordMic = intent.getBooleanExtra(EXTRA_RECORD_MIC, true)
                val outPath = intent.getStringExtra(EXTRA_OUTPUT_PATH)

                startForegroundWithType()
                if (resultCode == Activity.RESULT_OK && dataIntent != null && outPath != null) {
                    lastOutputPath = outPath
                    beginProjection(resultCode, dataIntent, width, height, fps, bitrate, useHevc, recordMic, File(outPath))
                }
            }

            ACTION_PAUSE -> {
                compositor?.setPaused(true)
            }

            ACTION_RESUME -> {
                compositor?.setPaused(false)
            }

            ACTION_STOP -> {
                val savedFile = stopProjection()
                val broadcast = Intent(ACTION_RECORDING_COMPLETED).apply {
                    setPackage(packageName)
                    putExtra(EXTRA_OUTPUT_PATH, savedFile?.absolutePath ?: lastOutputPath)
                }
                sendBroadcast(broadcast)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun ensureEven(value: Int): Int {
        val v = value.coerceAtLeast(320)
        return if (v % 2 == 0) v else v - 1
    }

    private fun startForegroundWithType() {
        val channelId = "smart_creator_recording_channel"
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Smart Creator Studio Recording",
                NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(channel)
        }

        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("Smart Creator Studio")
            .setContentText("Recording MP4 screen session...")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun beginProjection(
        resultCode: Int,
        dataIntent: Intent,
        width: Int,
        height: Int,
        fps: Int,
        bitrate: Int,
        useHevc: Boolean,
        recordMic: Boolean,
        outputFile: File
    ) {
        stopProjection()
        val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = projectionManager.getMediaProjection(resultCode, dataIntent) ?: return
        mediaProjection = projection

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            projection.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    stopProjection()
                }
            }, null)
        }

        val comp = VideoCompositor(width, height, fps, bitrate, useHevc, recordMic, outputFile)
        compositor = comp
        val encodeSurface = comp.start()
        if (encodeSurface == null) {
            Log.e("ScreenCaptureService", "Could not create encoder surface")
            return
        }

        val densityDpi = resources.displayMetrics.densityDpi
        virtualDisplay = projection.createVirtualDisplay(
            "SmartCreatorVirtualDisplay",
            width,
            height,
            densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            encodeSurface,
            null,
            null
        )
    }

    private fun stopProjection(): File? {
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null

        val saved = compositor?.finishAndRelease()
        compositor = null

        runCatching { mediaProjection?.stop() }
        mediaProjection = null
        return saved
    }

    override fun onDestroy() {
        stopProjection()
        super.onDestroy()
    }

    companion object {
        const val NOTIFICATION_ID = 4091
        const val ACTION_START = "com.smartcreator.studio.action.START_CAPTURE"
        const val ACTION_PAUSE = "com.smartcreator.studio.action.PAUSE_CAPTURE"
        const val ACTION_RESUME = "com.smartcreator.studio.action.RESUME_CAPTURE"
        const val ACTION_STOP = "com.smartcreator.studio.action.STOP_CAPTURE"
        const val ACTION_RECORDING_COMPLETED = "com.smartcreator.studio.action.RECORDING_COMPLETED"

        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
        const val EXTRA_WIDTH = "extra_width"
        const val EXTRA_HEIGHT = "extra_height"
        const val EXTRA_FPS = "extra_fps"
        const val EXTRA_BITRATE = "extra_bitrate"
        const val EXTRA_HEVC = "extra_hevc"
        const val EXTRA_RECORD_MIC = "extra_record_mic"
        const val EXTRA_OUTPUT_PATH = "extra_output_path"
    }
}
