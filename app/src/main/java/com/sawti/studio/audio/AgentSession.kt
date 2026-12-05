package com.sawti.studio.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Real-time conversation with an ElevenLabs agent over WebSocket:
 * mic (PCM16 mono 16 kHz) -> user_audio_chunk, audio events -> AudioTrack.
 */
class AgentSession(
    private val context: Context,
    baseClient: OkHttpClient,
    private val onStatus: (String) -> Unit,
    private val onMessage: (role: String, text: String) -> Unit,
    private val onSpeaking: (Boolean) -> Unit,
    private val onEnded: (String?) -> Unit,
) {
    private val client = baseClient.newBuilder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    private var ws: WebSocket? = null
    @Volatile private var running = false
    private var recordThread: Thread? = null
    private var playThread: Thread? = null
    private var track: AudioTrack? = null
    private var outRate = 16000
    private val queue = LinkedBlockingQueue<ByteArray>()
    private var aec: AcousticEchoCanceler? = null
    private var ns: NoiseSuppressor? = null
    @Volatile private var muted = false
    @Volatile private var ended = false

    fun setMuted(m: Boolean) { muted = m }

    fun start(signedUrl: String) {
        running = true
        ended = false
        onStatus("جاري الاتصال…")
        ws = client.newWebSocket(Request.Builder().url(signedUrl).build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(JSONObject().put("type", "conversation_initiation_client_data").toString())
                onStatus("متصل — تكلّم الآن")
                startMic()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handle(webSocket, text)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                finish(if (code == 1000) null else "انتهت المحادثة ($code) $reason")
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                finish("انقطع الاتصال: ${t.message ?: "خطأ في الشبكة"}")
            }
        })
    }

    private fun handle(webSocket: WebSocket, text: String) {
        val o = try { JSONObject(text) } catch (_: Exception) { return }
        when (o.optString("type")) {
            "conversation_initiation_metadata" -> {
                val fmt = o.optJSONObject("conversation_initiation_metadata_event")
                    ?.optString("agent_output_audio_format").orEmpty()
                outRate = fmt.substringAfter("pcm_", "16000").toIntOrNull() ?: 16000
                startPlayer()
            }
            "audio" -> {
                val b64 = o.optJSONObject("audio_event")?.optString("audio_base_64").orEmpty()
                if (b64.isNotEmpty()) {
                    if (track == null) startPlayer()
                    queue.offer(Base64.decode(b64, Base64.DEFAULT))
                }
            }
            "interruption" -> {
                queue.clear()
                track?.let { try { it.pause(); it.flush(); it.play() } catch (_: Exception) { } }
                onSpeaking(false)
            }
            "ping" -> {
                val ev = o.optJSONObject("ping_event")
                webSocket.send(JSONObject().put("type", "pong").put("event_id", ev?.optLong("event_id") ?: 0L).toString())
            }
            "user_transcript" -> {
                val t = o.optJSONObject("user_transcription_event")?.optString("user_transcript").orEmpty()
                if (t.isNotBlank()) onMessage("user", t)
            }
            "agent_response" -> {
                val t = o.optJSONObject("agent_response_event")?.optString("agent_response").orEmpty()
                if (t.isNotBlank()) onMessage("agent", t)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startMic() {
        val rate = 16000
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION, rate,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 8000),
            )
        } catch (e: Exception) {
            finish("تعذّر فتح المايكروفون"); return
        }
        if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); finish("تعذّر فتح المايكروفون"); return }
        try {
            if (AcousticEchoCanceler.isAvailable()) aec = AcousticEchoCanceler.create(rec.audioSessionId)?.apply { setEnabled(true) }
            if (NoiseSuppressor.isAvailable()) ns = NoiseSuppressor.create(rec.audioSessionId)?.apply { setEnabled(true) }
        } catch (_: Exception) { }
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.mode = AudioManager.MODE_IN_COMMUNICATION
        @Suppress("DEPRECATION")
        am.isSpeakerphoneOn = true

        recordThread = Thread {
            val buf = ByteArray(4000) // 125 ms
            try {
                rec.startRecording()
                while (running) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n > 0 && !muted) {
                        val b64 = Base64.encodeToString(buf, 0, n, Base64.NO_WRAP)
                        ws?.send(JSONObject().put("user_audio_chunk", b64).toString())
                    }
                }
            } catch (_: Exception) {
            } finally {
                try { rec.stop() } catch (_: Exception) { }
                rec.release()
            }
        }.apply { name = "agent-mic"; start() }
    }

    private fun startPlayer() {
        if (track != null) return
        val min = AudioTrack.getMinBufferSize(outRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(outRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(min * 4, 16000))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        track = t
        t.play()
        playThread = Thread {
            var speaking = false
            while (running) {
                val chunk = queue.poll(250, TimeUnit.MILLISECONDS)
                if (chunk == null) {
                    if (speaking) { speaking = false; onSpeaking(false) }
                    continue
                }
                if (!speaking) { speaking = true; onSpeaking(true) }
                try { t.write(chunk, 0, chunk.size) } catch (_: Exception) { }
            }
        }.apply { name = "agent-play"; start() }
    }

    fun stop() {
        ws?.close(1000, "bye")
        finish(null)
    }

    @Synchronized
    private fun finish(error: String?) {
        if (ended) return
        ended = true
        running = false
        ws = null
        queue.clear()
        try { recordThread?.join(400) } catch (_: Exception) { }
        try { playThread?.join(400) } catch (_: Exception) { }
        track?.let { try { it.stop() } catch (_: Exception) { }; it.release() }
        track = null
        try { aec?.release(); ns?.release() } catch (_: Exception) { }
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.mode = AudioManager.MODE_NORMAL
        @Suppress("DEPRECATION")
        am.isSpeakerphoneOn = false
        onSpeaking(false)
        onEnded(error)
    }
}
