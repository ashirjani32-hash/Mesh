package com.example.media

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import java.io.File
import java.util.UUID

/**
 * Real Android voice message recorder and player backed by internal app storage.
 */
class VoiceRecorderManager(private val context: Context) {

    private var recorder: MediaRecorder? = null
    private var player: MediaPlayer? = null
    private var activeOutputFile: File? = null
    private var startedAtMs: Long = 0L

    fun startRecording(): File? {
        stopRecording()
        val dir = File(context.filesDir, "voice_notes").apply { mkdirs() }
        val out = File(dir, "vn_${UUID.randomUUID()}.m4a")
        return runCatching {
            val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            rec.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(64_000)
                setAudioSamplingRate(22_050)
                setOutputFile(out.absolutePath)
                prepare()
                start()
            }
            recorder = rec
            activeOutputFile = out
            startedAtMs = System.currentTimeMillis()
            out
        }.getOrNull()
    }

    /**
     * Stops recording and returns Pair(filePath, durationSec) or null if too short/failed.
     */
    fun stopRecording(): Pair<String, Int>? {
        val rec = recorder ?: return null
        val file = activeOutputFile
        val elapsedSec = ((System.currentTimeMillis() - startedAtMs) / 1000L).toInt().coerceAtLeast(1)
        recorder = null
        activeOutputFile = null
        val ok = runCatching {
            rec.stop()
            rec.release()
            true
        }.getOrDefault(false)
        if (!ok || file == null || !file.exists() || file.length() == 0L) {
            runCatching { rec.release() }
            return null
        }
        return file.absolutePath to elapsedSec
    }

    fun cancelRecording() {
        val rec = recorder
        val file = activeOutputFile
        recorder = null
        activeOutputFile = null
        runCatching { rec?.stop() }
        runCatching { rec?.release() }
        runCatching { file?.delete() }
    }

    fun play(filePath: String, onComplete: () -> Unit): Boolean {
        stopPlayback()
        val f = File(filePath)
        if (!f.exists()) return false
        return runCatching {
            player = MediaPlayer().apply {
                setDataSource(filePath)
                setOnCompletionListener {
                    stopPlayback()
                    onComplete()
                }
                prepare()
                start()
            }
            true
        }.getOrDefault(false)
    }

    fun stopPlayback() {
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
    }

    fun release() {
        cancelRecording()
        stopPlayback()
    }
}
