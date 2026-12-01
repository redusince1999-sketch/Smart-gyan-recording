package com.smartcreator.studio.recording

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import android.view.Surface
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

class VideoCompositor(
    private val width: Int,
    private val height: Int,
    private val fps: Int,
    private val bitrateMbps: Int,
    private val preferHevc: Boolean,
    private val recordMic: Boolean,
    private val outputFile: File
) {
    private var videoEncoder: MediaCodec? = null
    private var audioEncoder: MediaCodec? = null
    private var audioRecord: AudioRecord? = null
    private var audioThread: Thread? = null
    private var drainThread: Thread? = null

    private var muxer: MediaMuxer? = null
    private var videoTrackIndex: Int = -1
    private var audioTrackIndex: Int = -1
    private var videoTrackAdded = false
    private var audioTrackAdded = false
    private var muxerStarted = false

    private var inputSurface: Surface? = null
    private val isRunning = AtomicBoolean(false)
    private val isPaused = AtomicBoolean(false)
    private val muxerLock = Any()

    fun start(): Surface? {
        return runCatching {
            outputFile.parentFile?.mkdirs()

            val mime = selectVideoMimeType()
            val vFormat = MediaFormat.createVideoFormat(mime, width, height).apply {
                setInteger(
                    MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
                )
                setInteger(MediaFormat.KEY_BIT_RATE, bitrateMbps.coerceAtLeast(2) * 1_000_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps.coerceIn(15, 60))
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }

            val vCodec = MediaCodec.createEncoderByType(mime)
            vCodec.configure(vFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surface = vCodec.createInputSurface()
            vCodec.start()

            val mediaMuxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            videoEncoder = vCodec
            inputSurface = surface
            muxer = mediaMuxer
            videoTrackIndex = -1
            audioTrackIndex = -1
            videoTrackAdded = false
            audioTrackAdded = false
            muxerStarted = false
            isPaused.set(false)
            isRunning.set(true)

            if (recordMic) {
                setupAudioPipeline()
            } else {
                audioTrackAdded = true
            }

            startVideoDrainThread()
            surface
        }.getOrElse {
            Log.e("VideoCompositor", "Failed to start MP4 pipeline", it)
            release()
            null
        }
    }

    fun setPaused(paused: Boolean) {
        isPaused.set(paused)
    }

    private fun selectVideoMimeType(): String {
        if (preferHevc && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return MediaFormat.MIMETYPE_VIDEO_HEVC
        }
        return MediaFormat.MIMETYPE_VIDEO_AVC
    }

    private fun setupAudioPipeline() {
        runCatching {
            val sampleRate = 44100
            val channelConfig = AudioFormat.CHANNEL_IN_MONO
            val audioEncoding = AudioFormat.ENCODING_PCM_16BIT
            val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioEncoding)
            if (minBuf <= 0) {
                audioTrackAdded = true
                return
            }

            val recorder = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                channelConfig,
                audioEncoding,
                minBuf * 2
            )
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                audioTrackAdded = true
                return
            }

            val aFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, minBuf * 2)
            }

            val aCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            aCodec.configure(aFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            aCodec.start()

            recorder.startRecording()
            audioRecord = recorder
            audioEncoder = aCodec

            audioThread = Thread({
                val pcmBuffer = ByteArray(minBuf)
                val info = MediaCodec.BufferInfo()
                val startNs = System.nanoTime()

                while (isRunning.get()) {
                    val read = recorder.read(pcmBuffer, 0, pcmBuffer.size)
                    if (read > 0 && !isPaused.get()) {
                        val inIdx = aCodec.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val inBuf = aCodec.getInputBuffer(inIdx)
                            inBuf?.clear()
                            inBuf?.put(pcmBuffer, 0, read)
                            val ptsUs = (System.nanoTime() - startNs) / 1000L
                            aCodec.queueInputBuffer(inIdx, 0, read, ptsUs, 0)
                        }
                    }
                    drainAudioCodec(aCodec, info, endOfStream = false)
                }
                drainAudioCodec(aCodec, info, endOfStream = true)
            }, "StudioAudioEncoderThread").apply { start() }
        }.onFailure {
            Log.w("VideoCompositor", "Audio capture fallback to video-only MP4", it)
            audioTrackAdded = true
        }
    }

    private fun drainAudioCodec(codec: MediaCodec, info: MediaCodec.BufferInfo, endOfStream: Boolean) {
        if (endOfStream) {
            runCatching {
                val idx = codec.dequeueInputBuffer(10_000L)
                if (idx >= 0) codec.queueInputBuffer(idx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            }
        }
        while (true) {
            val outIdx = codec.dequeueOutputBuffer(info, 0)
            when {
                outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> break
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    synchronized(muxerLock) {
                        val m = muxer
                        if (m != null && audioTrackIndex < 0) {
                            audioTrackIndex = m.addTrack(codec.outputFormat)
                            audioTrackAdded = true
                            tryStartMuxerLocked(m)
                        }
                    }
                }
                outIdx >= 0 -> {
                    val buf = codec.getOutputBuffer(outIdx)
                    if (buf != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        synchronized(muxerLock) {
                            val m = muxer
                            if (m != null && muxerStarted && audioTrackIndex >= 0) {
                                buf.position(info.offset)
                                buf.limit(info.offset + info.size)
                                m.writeSampleData(audioTrackIndex, buf, info)
                            }
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            }
        }
    }

    private fun startVideoDrainThread() {
        val codec = videoEncoder ?: return
        val info = MediaCodec.BufferInfo()
        drainThread = Thread({
            while (isRunning.get()) {
                drainVideoCodec(codec, info, endOfStream = false)
                try {
                    Thread.sleep(10L)
                } catch (_: InterruptedException) {
                    break
                }
            }
            drainVideoCodec(codec, info, endOfStream = true)
        }, "StudioVideoDrainThread").apply { start() }
    }

    private fun drainVideoCodec(codec: MediaCodec, info: MediaCodec.BufferInfo, endOfStream: Boolean) {
        if (endOfStream) {
            runCatching { codec.signalEndOfInputStream() }
        }
        while (true) {
            val outIdx = codec.dequeueOutputBuffer(info, 10_000L)
            when {
                outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> break
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    synchronized(muxerLock) {
                        val m = muxer
                        if (m != null && videoTrackIndex < 0) {
                            videoTrackIndex = m.addTrack(codec.outputFormat)
                            videoTrackAdded = true
                            tryStartMuxerLocked(m)
                        }
                    }
                }
                outIdx >= 0 -> {
                    val buf = codec.getOutputBuffer(outIdx)
                    if (buf != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        synchronized(muxerLock) {
                            val m = muxer
                            if (m != null && muxerStarted && videoTrackIndex >= 0) {
                                buf.position(info.offset)
                                buf.limit(info.offset + info.size)
                                m.writeSampleData(videoTrackIndex, buf, info)
                            }
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            }
        }
    }

    private fun tryStartMuxerLocked(m: MediaMuxer) {
        if (!muxerStarted && videoTrackAdded && audioTrackAdded) {
            m.start()
            muxerStarted = true
        }
    }

    fun finishAndRelease(): File? {
        isRunning.set(false)
        runCatching { audioThread?.join(1500L) }
        runCatching { drainThread?.join(2000L) }

        runCatching {
            audioRecord?.stop()
            audioRecord?.release()
        }
        audioRecord = null

        runCatching {
            audioEncoder?.stop()
            audioEncoder?.release()
        }
        audioEncoder = null

        runCatching {
            videoEncoder?.stop()
            videoEncoder?.release()
        }
        videoEncoder = null

        runCatching { inputSurface?.release() }
        inputSurface = null

        synchronized(muxerLock) {
            runCatching {
                if (muxerStarted) {
                    muxer?.stop()
                }
                muxer?.release()
            }
            muxer = null
            muxerStarted = false
        }

        return if (outputFile.exists() && outputFile.length() > 0L) outputFile else null
    }

    fun release() {
        finishAndRelease()
    }
}
