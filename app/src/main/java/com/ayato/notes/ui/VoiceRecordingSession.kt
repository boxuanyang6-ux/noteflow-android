package com.ayato.notes.ui

import android.content.Context
import android.media.MediaRecorder
import android.os.SystemClock
import java.io.File
import java.io.IOException

internal class VoiceRecordingSession private constructor(
    private val recorder: MediaRecorder,
    val file: File
) {
    private var startedAt = SystemClock.elapsedRealtime()
    private var accumulatedMs = 0L
    private var paused = false
    private var stopped = false

    val isPaused: Boolean get() = paused

    fun durationMs(): Long = accumulatedMs + if (paused || stopped) 0 else SystemClock.elapsedRealtime() - startedAt

    fun pause() {
        check(!stopped && !paused)
        recorder.pause()
        accumulatedMs += SystemClock.elapsedRealtime() - startedAt
        paused = true
    }

    fun resume() {
        check(!stopped && paused)
        recorder.resume()
        startedAt = SystemClock.elapsedRealtime()
        paused = false
    }

    fun stop(): Long {
        check(!stopped)
        if (!paused) accumulatedMs += SystemClock.elapsedRealtime() - startedAt
        stopped = true
        try {
            recorder.stop()
        } finally {
            recorder.release()
        }
        if (!file.isFile || file.length() <= 0L) throw IOException("没有录到可保存的音频")
        return accumulatedMs
    }

    fun discard() {
        if (!stopped) {
            stopped = true
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
        }
        file.delete()
    }

    companion object {
        fun start(context: Context): VoiceRecordingSession {
            val file = File.createTempFile("noteflow-recording-", ".m4a", context.cacheDir)
            val recorder = MediaRecorder()
            try {
                recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
                recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                recorder.setAudioSamplingRate(44_100)
                recorder.setAudioEncodingBitRate(96_000)
                recorder.setOutputFile(file.absolutePath)
                recorder.prepare()
                recorder.start()
                return VoiceRecordingSession(recorder, file)
            } catch (error: Exception) {
                runCatching { recorder.reset() }
                recorder.release()
                file.delete()
                throw error
            }
        }
    }
}
