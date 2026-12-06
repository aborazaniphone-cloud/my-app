package com.sawti.studio.wa

import android.content.Context
import com.sawti.studio.data.ApiException
import com.sawti.studio.data.ElevenApi
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Asks a text-only ElevenLabs agent for one reply over its WebSocket. */
object TextAgent {

    suspend fun ask(context: Context, api: ElevenApi, prompt: String, userText: String): String {
        val prefs = context.getSharedPreferences("sawti", Context.MODE_PRIVATE)
        val kb = WaInbox.kbDocs.value
        val sig = (prompt + "|" + kb.joinToString(",") { it.id }).hashCode().toString()
        var agentId = prefs.getString("wa_agent_id", null)
        if (agentId == null) {
            agentId = api.createTextAgent("Sawti WhatsApp", prompt, kb)
            prefs.edit().putString("wa_agent_id", agentId).putString("wa_agent_sig", sig).apply()
        } else if (prefs.getString("wa_agent_sig", null) != sig) {
            // Same agent, updated in place: knowledge stays attached.
            try {
                api.updateTextAgent(agentId, prompt, kb)
            } catch (e: com.sawti.studio.data.ApiException) {
                if (e.message?.contains("غير موجود") == true) {
                    agentId = api.createTextAgent("Sawti WhatsApp", prompt, kb)
                    prefs.edit().putString("wa_agent_id", agentId).apply()
                } else throw e
            }
            prefs.edit().putString("wa_agent_sig", sig).apply()
        }
        val url = api.agentSignedUrl(agentId)
        return withTimeout(60_000) { converse(api, url, userText) }
    }

    /** A separate helper agent (no knowledge base) kept under [key]; updated in place when the prompt changes. */
    suspend fun askWith(context: Context, api: ElevenApi, key: String, name: String, prompt: String, userText: String): String {
        val prefs = context.getSharedPreferences("sawti", Context.MODE_PRIVATE)
        val sig = prompt.hashCode().toString()
        var agentId = prefs.getString(key + "_id", null)
        if (agentId == null) {
            agentId = api.createTextAgent(name, prompt)
            prefs.edit().putString(key + "_id", agentId).putString(key + "_sig", sig).apply()
        } else if (prefs.getString(key + "_sig", null) != sig) {
            try {
                api.updateTextAgent(agentId, prompt, emptyList())
            } catch (e: ApiException) {
                if (e.message?.contains("غير موجود") == true) {
                    agentId = api.createTextAgent(name, prompt)
                    prefs.edit().putString(key + "_id", agentId).apply()
                } else throw e
            }
            prefs.edit().putString(key + "_sig", sig).apply()
        }
        val url = api.agentSignedUrl(agentId)
        return withTimeout(90_000) { converse(api, url, userText) }
    }

    private suspend fun converse(api: ElevenApi, url: String, userText: String): String =
        suspendCancellableCoroutine { cont ->
            var sent = false
            var done = false
            val ws = api.client.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    webSocket.send(JSONObject().put("type", "conversation_initiation_client_data").toString())
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val o = try { JSONObject(text) } catch (_: Exception) { return }
                    when (o.optString("type")) {
                        "conversation_initiation_metadata" -> {
                            webSocket.send(JSONObject().put("type", "user_message").put("text", userText).toString())
                            sent = true
                        }
                        "ping" -> webSocket.send(
                            JSONObject().put("type", "pong")
                                .put("event_id", o.optJSONObject("ping_event")?.optLong("event_id") ?: 0L).toString()
                        )
                        "agent_response" -> {
                            val r = o.optJSONObject("agent_response_event")?.optString("agent_response").orEmpty()
                            if (sent && r.isNotBlank() && !done) {
                                done = true
                                webSocket.close(1000, "done")
                                if (cont.isActive) cont.resume(r.trim())
                            }
                        }
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (!done && cont.isActive) {
                        done = true
                        cont.resumeWithException(ApiException("تعذّر الاتصال بالذكاء الاصطناعي: ${t.message ?: ""}"))
                    }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (!done && cont.isActive) {
                        done = true
                        cont.resumeWithException(ApiException("انتهت المحادثة بدون رد ($code) $reason"))
                    }
                }
            })
            cont.invokeOnCancellation { ws.cancel() }
        }
}
