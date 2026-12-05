package com.sawti.studio.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.audiofx.Visualizer
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow

/**
 * One shared player for the whole app: starting anything stops whatever was playing.
 * Exposes 48 frequency bands from android.media.audiofx.Visualizer for the header wave.
 */
class AudioController(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var player: MediaPlayer? = null
    private var visualizer: Visualizer? = null
    private var progressJob: Job? = null

    private val _playing = MutableStateFlow<String?>(null)
    val playing: StateFlow<String?> = _playing.asStateFlow()

    private val _progress = MutableStateFlow(0f)
    val progress: StateFlow<Float> = _progress.asStateFlow()

    private val _durationMs = MutableStateFlow(0)
    val durationMs: StateFlow<Int> = _durationMs.asStateFlow()

    /** null when no real spectrum is available (the UI then animates on its own). */
    private val _levels = MutableStateFlow<FloatArray?>(null)
    val levels: StateFlow<FloatArray?> = _levels.asStateFlow()

    var onError: ((String) -> Unit)? = null

    fun toggle(key: String, source: String) {
        if (_playing.value == key) stop() else play(key, source)
    }

    fun play(key: String, source: String) {
        stop()
        val mp = MediaPlayer()
        player = mp
        _playing.value = key
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            mp.setDataSource(source)
            mp.setOnPreparedListener { p ->
                if (player === p) {
                    _durationMs.value = p.duration.coerceAtLeast(0)
                    p.start()
                    attachVisualizer(p.audioSessionId)
                    startProgress()
                }
            }
            mp.setOnCompletionListener { p -> if (player === p) stop() }
            mp.setOnErrorListener { p, _, _ ->
                if (player === p) {
                    stop()
                    onError?.invoke("تعذّر تشغيل الصوت")
                }
                true
            }
            mp.prepareAsync()
        } catch (e: Exception) {
            stop()
            onError?.invoke("تعذّر تشغيل الصوت")
        }
    }

    fun seekTo(fraction: Float) {
        val p = player ?: return
        try {
            if (p.duration > 0) p.seekTo((fraction.coerceIn(0f, 1f) * p.duration).toInt())
        } catch (_: Exception) { }
    }

    fun stop() {
        progressJob?.cancel()
        progressJob = null
        visualizer?.let {
            try {
                it.setEnabled(false)
                it.release()
            } catch (_: Throwable) { }
        }
        visualizer = null
        player?.let {
            try { it.stop() } catch (_: Throwable) { }
            try { it.release() } catch (_: Throwable) { }
        }
        player = null
        _playing.value = null
        _progress.value = 0f
        _durationMs.value = 0
        _levels.value = null
    }

    fun release() {
        stop()
        scope.cancel()
    }

    private fun startProgress() {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (isActive) {
                player?.let { p ->
                    try {
                        if (p.duration > 0) _progress.value = p.currentPosition.toFloat() / p.duration
                    } catch (_: Exception) { }
                }
                delay(100)
            }
        }
    }

    private fun attachVisualizer(sessionId: Int) {
        if (sessionId == 0) return
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) return
        try {
            val v = Visualizer(sessionId)
            v.setCaptureSize(min(1024, Visualizer.getCaptureSizeRange()[1]))
            v.setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(vis: Visualizer?, waveform: ByteArray?, rate: Int) {}
                override fun onFftDataCapture(vis: Visualizer?, fft: ByteArray?, rate: Int) {
                    if (fft != null) processFft(fft)
                }
            }, Visualizer.getMaxCaptureRate() / 2, false, true)
            v.setEnabled(true)
            visualizer = v
        } catch (_: Throwable) {
            visualizer = null
        }
    }

    private var smooth = FloatArray(BARS)

    private fun processFft(fft: ByteArray) {
        val bins = fft.size / 2
        if (bins < 4) return
        val top = min(bins - 1, 220).toFloat()
        val out = FloatArray(BARS)
        val maxMag = ln(1f + 128f)
        for (i in 0 until BARS) {
            val start = top.pow(i / BARS.toFloat()).toInt().coerceAtLeast(1)
            val end = top.pow((i + 1) / BARS.toFloat()).toInt().coerceAtLeast(start + 1)
            var sum = 0f
            var n = 0
            for (k in start until min(end, bins)) {
                val re = fft[2 * k].toFloat()
                val im = fft[2 * k + 1].toFloat()
                sum += hypot(re, im)
                n++
            }
            val mag = if (n > 0) sum / n else 0f
            val v = (ln(1f + mag) / maxMag).coerceIn(0f, 1f)
            out[i] = smooth[i] * 0.55f + v * 0.45f
        }
        smooth = out
        _levels.value = out
    }

    companion object {
        const val BARS = 48
    }
}
