package com.sawti.studio.audio

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File

class Recorder(private val context: Context) {

    private var recorder: MediaRecorder? = null
    private var file: File? = null

    val isRecording: Boolean get() = recorder != null

    fun start(): File {
        cancel()
        val f = File(context.cacheDir, "rec_${System.currentTimeMillis()}.m4a")
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
        try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioSamplingRate(44100)
            r.setAudioEncodingBitRate(128_000)
            r.setOutputFile(f.absolutePath)
            r.prepare()
            r.start()
        } catch (e: Exception) {
            r.release()
            throw e
        }
        recorder = r
        file = f
        return f
    }

    /** Returns the recorded file, or null if nothing usable was captured. */
    fun stop(): File? {
        val r = recorder ?: return null
        val f = file
        var ok = true
        try { r.stop() } catch (_: Exception) { ok = false }
        r.release()
        recorder = null
        file = null
        return if (ok && f != null && f.length() > 0) f else { f?.delete(); null }
    }

    fun cancel() {
        recorder?.let {
            try { it.stop() } catch (_: Exception) { }
            it.release()
        }
        recorder = null
        file?.delete()
        file = null
    }
}
