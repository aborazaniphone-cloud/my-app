package com.sawti.studio.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.math.abs

class ElevenApi(private val keyProvider: () -> String) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(240, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    private val json = "application/json; charset=utf-8".toMediaType()

    private fun request(path: String): Request.Builder =
        Request.Builder()
            .url(BASE + path)
            .header("xi-api-key", keyProvider())

    // ---------- account ----------

    /** Returns (characterLimit, characterCount). */
    suspend fun subscription(): Pair<Long, Long> {
        val o = execJson(request("/user/subscription").get().build())
        return o.optLong("character_limit") to o.optLong("character_count")
    }

    suspend fun voices(): List<Voice> {
        val o = execJson(request("/voices").get().build())
        val arr: JSONArray = o.optJSONArray("voices") ?: JSONArray()
        return (0 until arr.length()).map { i ->
            val v = arr.getJSONObject(i)
            val labels = v.optJSONObject("labels")
            val desc = listOfNotNull(
                labels?.optString("description")?.takeIf { it.isNotBlank() },
                labels?.optString("accent")?.takeIf { it.isNotBlank() },
                labels?.optString("use_case")?.takeIf { it.isNotBlank() },
            ).joinToString(" · ").ifBlank { v.optString("description").take(60) }
            Voice(
                id = v.getString("voice_id"),
                name = v.optString("name").substringBefore(" - ").ifBlank { "صوت" },
                gender = labels?.optString("gender")?.takeIf { it.isNotBlank() },
                description = desc.replace('_', ' '),
                previewUrl = v.optString("preview_url").takeIf { it.startsWith("http") },
                cloned = v.optString("category") in setOf("cloned", "professional", "generated"),
            )
        }
    }

    // ---------- generation ----------

    suspend fun textToSpeech(
        voiceId: String,
        text: String,
        modelId: String,
        stability: Float,
        similarity: Float,
        style: Float,
        speed: Float,
        out: File,
    ) {
        // eleven_v3 only accepts stability 0.0 / 0.5 / 1.0
        val stab = if (modelId == "eleven_v3")
            listOf(0f, 0.5f, 1f).minByOrNull { abs(it - stability) }!! else stability
        val body = JSONObject()
            .put("text", text)
            .put("model_id", modelId)
            .put(
                "voice_settings", JSONObject()
                    .put("stability", stab.toDouble())
                    .put("similarity_boost", similarity.toDouble())
                    .put("style", style.toDouble())
                    .put("speed", speed.toDouble())
                    .put("use_speaker_boost", true)
            )
        execToFile(
            request("/text-to-speech/$voiceId?output_format=mp3_44100_128")
                .header("Accept", "audio/mpeg")
                .post(body.toString().toRequestBody(json)).build(),
            out,
        )
    }

    suspend fun soundEffect(text: String, seconds: Float, influence: Float, out: File) {
        val body = JSONObject()
            .put("text", text)
            .put("duration_seconds", seconds.toDouble())
            .put("prompt_influence", influence.toDouble())
        execToFile(
            request("/sound-generation").post(body.toString().toRequestBody(json)).build(),
            out,
        )
    }

    suspend fun music(prompt: String, lengthMs: Int, out: File) {
        val body = JSONObject()
            .put("prompt", prompt)
            .put("music_length_ms", lengthMs)
        execToFile(
            request("/music").post(body.toString().toRequestBody(json)).build(),
            out,
        )
    }

    suspend fun speechToSpeech(voiceId: String, input: AudioInput, out: File) {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("audio", input.file.name, input.file.asBody(input.mime))
            .addFormDataPart("model_id", "eleven_multilingual_sts_v2")
            .addFormDataPart("remove_background_noise", "true")
            .build()
        execToFile(
            request("/speech-to-speech/$voiceId?output_format=mp3_44100_128").post(body).build(),
            out,
        )
    }

    /** Returns (text, languageCode). */
    suspend fun speechToText(input: AudioInput): Pair<String, String> {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", input.file.name, input.file.asBody(input.mime))
            .addFormDataPart("model_id", "scribe_v1")
            .build()
        val o = execJson(request("/speech-to-text").post(body).build())
        return o.optString("text").trim() to o.optString("language_code")
    }

    suspend fun audioIsolation(input: AudioInput, out: File) {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("audio", input.file.name, input.file.asBody(input.mime))
            .build()
        execToFile(request("/audio-isolation").post(body).build(), out)
    }

    /** Two-voice dialogue with eleven_v3. lines = (voiceId, text). */
    suspend fun dialogue(lines: List<Pair<String, String>>, stability: Float, out: File) {
        val inputs = JSONArray()
        lines.forEach { (voiceId, text) -> inputs.put(JSONObject().put("text", text).put("voice_id", voiceId)) }
        val stab = listOf(0f, 0.5f, 1f).minByOrNull { abs(it - stability) }!!
        val body = JSONObject()
            .put("inputs", inputs)
            .put("model_id", "eleven_v3")
            .put("settings", JSONObject().put("stability", stab.toDouble()))
        execToFile(
            request("/text-to-dialogue?output_format=mp3_44100_128")
                .header("Accept", "audio/mpeg")
                .post(body.toString().toRequestBody(json)).build(),
            out,
        )
    }

    /** Instant voice cloning. Returns the new voice_id. */
    suspend fun addVoice(name: String, sample: AudioInput, removeNoise: Boolean): String {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("name", name)
            .addFormDataPart("files", sample.file.name, sample.file.asBody(sample.mime))
            .addFormDataPart("remove_background_noise", removeNoise.toString())
            .addFormDataPart("description", "صوت مستنسخ من تطبيق صوتي")
            .build()
        val o = execJson(request("/voices/add").post(body).build())
        return o.optString("voice_id").ifBlank { throw ApiException("لم يرجع الخادم معرّف الصوت") }
    }

    // ---------- plumbing ----------

    private fun File.asBody(mime: String): RequestBody = asRequestBody(mime.toMediaType())

    private suspend fun execJson(req: Request): JSONObject = withContext(Dispatchers.IO) {
        try {
            client.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw ApiException(errorMessage(resp.code, text))
                try {
                    JSONObject(text)
                } catch (e: Exception) {
                    throw ApiException("وصل رد غير مفهوم من الخادم")
                }
            }
        } catch (e: IOException) {
            throw ApiException(networkMessage(e))
        }
    }

    private suspend fun execToFile(req: Request, out: File) = withContext(Dispatchers.IO) {
        try {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw ApiException(errorMessage(resp.code, resp.body?.string().orEmpty()))
                }
                val body = resp.body ?: throw ApiException("الرد فارغ من الخادم")
                out.parentFile?.mkdirs()
                out.outputStream().use { os -> body.byteStream().copyTo(os) }
                if (out.length() == 0L) throw ApiException("الملف الصوتي المستلم فارغ")
            }
        } catch (e: IOException) {
            out.delete()
            throw ApiException(networkMessage(e))
        }
    }

    private fun networkMessage(e: IOException): String = when (e) {
        is UnknownHostException, is ConnectException ->
            "لا يوجد اتصال بالإنترنت. تأكد من الشبكة وحاول مرة ثانية."
        is SocketTimeoutException -> "انتهت مهلة الاتصال، حاول مرة ثانية."
        is SSLException -> "تعذّر إنشاء اتصال آمن بالخادم."
        else -> "تعذّر الاتصال بالخادم: ${e.message ?: "خطأ في الشبكة"}"
    }

    private fun errorMessage(code: Int, body: String): String {
        var status = ""
        var detailMsg = ""
        try {
            val o = JSONObject(body)
            when (val d = o.opt("detail")) {
                is JSONObject -> {
                    status = d.optString("status")
                    detailMsg = d.optString("message")
                }
                is JSONArray -> detailMsg = d.optJSONObject(0)?.optString("msg").orEmpty()
                is String -> detailMsg = d
            }
        } catch (_: Exception) { }
        val s = status.lowercase()
        return when {
            "missing_permission" in s -> {
                val perm = Regex("permission ([a-z_]+)").find(detailMsg)?.groupValues?.get(1)
                if (perm != null) "المفتاح ينقصه صلاحية «$perm». فعّلها من ElevenLabs ← API Keys ← تعديل المفتاح."
                else "الصلاحية ناقصة لهذه الميزة. فعّلها للمفتاح من لوحة ElevenLabs."
            }
            "quota" in s || "credit" in s || "insufficient" in s ->
                "الرصيد أو الخطة لا تكفي لهذا الطلب."
            "paid_plan" in s || "subscription" in s || "plan" in s ->
                "هذه الميزة تحتاج خطة مدفوعة في ElevenLabs."
            code == 401 -> "المفتاح غير صحيح. غيّره من الإعدادات."
            code == 402 -> "الرصيد أو الخطة لا تكفي (402)."
            code == 403 -> "الصلاحية ناقصة لهذه الميزة."
            code == 404 -> "العنصر المطلوب غير موجود (مثلاً الصوت محذوف)."
            code == 413 -> "الملف كبير جداً."
            code == 429 -> "طلبات كثيرة في وقت قصير، انتظر قليلاً ثم حاول."
            code == 400 || code == 422 ->
                "الطلب غير مقبول" + if (detailMsg.isNotBlank()) ": $detailMsg" else "."
            code >= 500 -> "خادم ElevenLabs يواجه مشكلة الآن، حاول لاحقاً."
            else -> "حدث خطأ ($code)" + if (detailMsg.isNotBlank()) ": $detailMsg" else ""
        }
    }

    companion object {
        const val BASE = "https://api.elevenlabs.io/v1"
    }
}
