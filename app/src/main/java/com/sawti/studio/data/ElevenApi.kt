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

    val client: OkHttpClient = OkHttpClient.Builder()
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
        dictionary: Pair<String, String>? = null,
        outputFormat: String = "mp3_44100_128",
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
        if (dictionary != null) {
            body.put(
                "pronunciation_dictionary_locators", JSONArray().put(
                    JSONObject().put("pronunciation_dictionary_id", dictionary.first).put("version_id", dictionary.second)
                )
            )
        }
        execToFile(
            request("/text-to-speech/$voiceId?output_format=$outputFormat")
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

    /**
     * Dialogue. lines = (voiceId, text). model = eleven_v4 (stability + similarity) or eleven_v3 (stability 0/0.5/1 only).
     * Tries the highest quality first and steps down if the plan or model refuses an option.
     */
    suspend fun dialogue(
        lines: List<Pair<String, String>>, model: String, stability: Float, similarity: Float, out: File,
    ) {
        val inputs = JSONArray()
        lines.forEach { (voiceId, text) -> inputs.put(JSONObject().put("text", text).put("voice_id", voiceId)) }
        val v3 = model == "eleven_v3"
        val stab = if (v3) listOf(0f, 0.5f, 1f).minByOrNull { abs(it - stability) }!! else stability
        fun body(withSimilarity: Boolean): String {
            val st = JSONObject().put("stability", stab.toDouble())
            if (withSimilarity) st.put("similarity_boost", similarity.toDouble())
            return JSONObject().put("inputs", inputs).put("model_id", model).put("settings", st).toString()
        }
        val attempts = buildList {
            if (!v3) add(true to "mp3_44100_192")
            add(false to "mp3_44100_192")
            add(false to "mp3_44100_128")
        }
        var last: ApiException? = null
        for ((sim, fmt) in attempts) {
            try {
                execToFile(
                    request("/text-to-dialogue?output_format=$fmt")
                        .post(body(sim).toRequestBody(json)).build(),
                    out,
                )
                return
            } catch (e: ApiException) {
                last = e
            }
        }
        throw last ?: ApiException("تعذّر إنشاء الحوار")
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

    // ---------- speech-to-text with timestamps ----------

    data class SttWord(val text: String, val start: Double, val end: Double, val speaker: String?)

    /** Returns (text, language, words incl. spacing). */
    suspend fun speechToTextDetailed(input: AudioInput, diarize: Boolean): Triple<String, String, List<SttWord>> {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", input.file.name, input.file.asBody(input.mime))
            .addFormDataPart("model_id", "scribe_v1")
            .addFormDataPart("diarize", diarize.toString())
            .addFormDataPart("timestamps_granularity", "word")
            .build()
        val o = execJson(request("/speech-to-text").post(body).build())
        val arr = o.optJSONArray("words") ?: JSONArray()
        val words = (0 until arr.length()).mapNotNull { i ->
            val w = arr.getJSONObject(i)
            if (w.optString("type") == "audio_event") null
            else SttWord(
                w.optString("text"), w.optDouble("start", 0.0), w.optDouble("end", 0.0),
                w.optString("speaker_id").ifBlank { null },
            )
        }
        return Triple(o.optString("text").trim(), o.optString("language_code"), words)
    }

    /** Forced alignment: word timings for known text + audio. */
    suspend fun forcedAlignment(audio: File, mime: String, text: String): List<SttWord> {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", audio.name, audio.asBody(mime))
            .addFormDataPart("text", text)
            .build()
        val o = execJson(request("/forced-alignment").post(body).build())
        val arr = o.optJSONArray("words") ?: JSONArray()
        return (0 until arr.length()).map {
            val w = arr.getJSONObject(it)
            SttWord(w.optString("text"), w.optDouble("start"), w.optDouble("end"), null)
        }
    }

    // ---------- voice design ----------

    data class DesignPreview(val generatedVoiceId: String, val audio: ByteArray, val durationSecs: Double)

    suspend fun designVoice(description: String, text: String?, modelId: String, enhance: Boolean): List<DesignPreview> {
        val body = JSONObject()
            .put("voice_description", description)
            .put("model_id", modelId)
            .put("should_enhance", enhance)
        if (text.isNullOrBlank()) body.put("auto_generate_text", true) else body.put("text", text)
        val o = execJson(
            request("/text-to-voice/design?output_format=mp3_44100_128")
                .post(body.toString().toRequestBody(json)).build()
        )
        val arr = o.optJSONArray("previews") ?: JSONArray()
        return (0 until arr.length()).map {
            val p = arr.getJSONObject(it)
            DesignPreview(
                p.getString("generated_voice_id"),
                android.util.Base64.decode(p.getString("audio_base_64"), android.util.Base64.DEFAULT),
                p.optDouble("duration_secs", 0.0),
            )
        }
    }

    suspend fun saveDesignedVoice(name: String, description: String, generatedVoiceId: String): String {
        val body = JSONObject()
            .put("voice_name", name)
            .put("voice_description", description.take(1000))
            .put("generated_voice_id", generatedVoiceId)
        val o = execJson(request("/text-to-voice").post(body.toString().toRequestBody(json)).build())
        return o.optString("voice_id").ifBlank { throw ApiException("لم يرجع الخادم معرّف الصوت") }
    }

    // ---------- dubbing (projects API) ----------

    suspend fun createDubProject(input: AudioInput, targetLanguage: String, sourceLanguage: String?): String {
        val b = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", input.file.name, input.file.asBody(input.mime))
            .addFormDataPart("target_language", targetLanguage)
            .addFormDataPart("reference", "Sawti")
        if (!sourceLanguage.isNullOrBlank()) b.addFormDataPart("source_language", sourceLanguage)
        val o = execJson(request("/dubbing/project").post(b.build()).build())
        return o.optString("project_id").ifBlank { throw ApiException("لم يرجع الخادم رقم مشروع الدبلجة") }
    }

    /** Returns (projectStatus, targetStatus, audioUrl, errorMessage). */
    suspend fun dubStatus(projectId: String): DubState {
        val p = execJson(request("/dubbing/project/$projectId").get().build())
        val projStatus = p.optString("status")
        val projErr = p.optJSONObject("error")?.optString("error")
        val l = execJson(request("/dubbing/project/$projectId/language").get().build())
        val first = l.optJSONArray("languages")?.optJSONObject(0)
        return DubState(
            projStatus,
            first?.optString("status"),
            first?.optJSONObject("outputs")?.optString("lossless_audio")?.takeIf { it.startsWith("http") },
            first?.optJSONObject("error")?.optString("message") ?: projErr,
        )
    }

    data class DubState(val project: String, val target: String?, val audioUrl: String?, val error: String?)

    // ---------- pronunciation dictionary ----------

    private fun aliasRules(rules: List<Pair<String, String>>) = JSONArray().apply {
        rules.forEach { (word, alias) ->
            put(JSONObject().put("string_to_replace", word).put("type", "alias").put("alias", alias))
        }
    }

    /** Returns (dictionaryId, versionId). */
    suspend fun createDictionary(rules: List<Pair<String, String>>): Pair<String, String> {
        val body = JSONObject().put("name", "Sawti").put("rules", aliasRules(rules))
            .put("description", "قاموس نطق تطبيق صوتي")
        val o = execJson(request("/pronunciation-dictionaries/add-from-rules").post(body.toString().toRequestBody(json)).build())
        return o.getString("id") to o.getString("version_id")
    }

    suspend fun addDictionaryRules(id: String, rules: List<Pair<String, String>>): String {
        val body = JSONObject().put("rules", aliasRules(rules))
        val o = execJson(request("/pronunciation-dictionaries/$id/add-rules").post(body.toString().toRequestBody(json)).build())
        return o.getString("version_id")
    }

    suspend fun removeDictionaryRules(id: String, words: List<String>): String {
        val body = JSONObject().put("rule_strings", JSONArray(words))
        val o = execJson(request("/pronunciation-dictionaries/$id/remove-rules").post(body.toString().toRequestBody(json)).build())
        return o.getString("version_id")
    }

    // ---------- voice collections ----------

    suspend fun collections(): List<Pair<String, String>> {
        val o = execJson(request("/voices/collections").get().build())
        val arr = o.optJSONArray("collections") ?: JSONArray()
        return (0 until arr.length()).map {
            val c = arr.getJSONObject(it)
            c.optString("collection_id") to (c.optString("icon").let { i -> if (i.isNotBlank() && i.length <= 4) "$i " else "" } + c.optString("title"))
        }
    }

    suspend fun collectionVoiceIds(collectionId: String): Set<String> {
        val url = "https://api.elevenlabs.io/v2/voices?page_size=100&collection_id=" +
            java.net.URLEncoder.encode(collectionId, "UTF-8")
        val o = execJson(Request.Builder().url(url).header("xi-api-key", keyProvider()).get().build())
        val arr = o.optJSONArray("voices") ?: JSONArray()
        return (0 until arr.length()).map { arr.getJSONObject(it).optString("voice_id") }.toSet()
    }

    // ---------- image & video (Flows) ----------

    suspend fun flowsCreate(kind: String, body: JSONObject): String {
        val o = execJson(request("/flows/$kind").post(body.toString().toRequestBody(json)).build())
        return o.optString("id").ifBlank { throw ApiException("لم يرجع الخادم رقم الطلب") }
    }

    /** Returns (status, contentUrl, mime, error). */
    suspend fun flowsGet(kind: String, id: String): FlowState {
        val o = execJson(request("/flows/$kind/$id").get().build())
        return FlowState(
            o.optString("status"),
            o.optString("content_url").takeIf { it.startsWith("http") },
            o.optString("content_mime_type"),
            o.optString("error_message").ifBlank { o.optString("failure_reason") }.ifBlank { null },
        )
    }

    data class FlowState(val status: String, val url: String?, val mime: String, val error: String?)

    // ---------- agents ----------

    suspend fun createAgent(name: String, prompt: String, firstMessage: String, voiceId: String, language: String): String {
        val body = JSONObject()
            .put("name", name)
            .put(
                "conversation_config", JSONObject()
                    .put(
                        "agent", JSONObject()
                            .put("prompt", JSONObject().put("prompt", prompt))
                            .put("first_message", firstMessage)
                            .put("language", language)
                    )
                    .put("tts", JSONObject().put("voice_id", voiceId).put("model_id", "eleven_v4_turbo"))
            )
        val o = execJson(request("/convai/agents/create").post(body.toString().toRequestBody(json)).build())
        return o.optString("agent_id").ifBlank { throw ApiException("لم يرجع الخادم رقم المساعد") }
    }

    /** A knowledge-base document attached to the WhatsApp agent: type is "file", "url" or "text". */
    data class KbDoc(val id: String, val name: String, val type: String)

    private fun textAgentConfig(prompt: String, kb: List<KbDoc>): JSONObject {
        val kbArr = JSONArray()
        kb.forEach { kbArr.put(JSONObject().put("type", it.type).put("name", it.name).put("id", it.id).put("usage_mode", "auto")) }
        val promptObj = JSONObject().put("prompt", prompt).put("knowledge_base", kbArr)
        if (kb.isNotEmpty()) {
            promptObj.put("rag", JSONObject().put("enabled", true).put("embedding_model", "multilingual_e5_large_instruct"))
        }
        return JSONObject()
            .put("agent", JSONObject().put("prompt", promptObj).put("first_message", "").put("language", "ar"))
            .put("conversation", JSONObject().put("text_only", true))
    }

    /** Text-only agent used as the "brain" for WhatsApp replies. */
    suspend fun createTextAgent(name: String, prompt: String, kb: List<KbDoc> = emptyList()): String {
        val body = JSONObject().put("name", name).put("conversation_config", textAgentConfig(prompt, kb))
        val o = execJson(request("/convai/agents/create").post(body.toString().toRequestBody(json)).build())
        return o.optString("agent_id").ifBlank { throw ApiException("لم يرجع الخادم رقم المساعد") }
    }

    /** Updates the same agent in place (keeps its id), so nothing attached to it is lost. */
    suspend fun updateTextAgent(agentId: String, prompt: String, kb: List<KbDoc>) {
        val body = JSONObject().put("conversation_config", textAgentConfig(prompt, kb))
        execJson(request("/convai/agents/$agentId").patch(body.toString().toRequestBody(json)).build())
    }

    // ---------- knowledge base ----------

    suspend fun kbAddFile(file: File, mime: String, name: String): KbDoc {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", file.name, file.asBody(mime))
            .addFormDataPart("name", name)
            .build()
        val o = execJson(request("/convai/knowledge-base/file").post(body).build())
        return KbDoc(o.getString("id"), o.optString("name", name), "file")
    }

    suspend fun kbAddUrl(url: String, name: String): KbDoc {
        val body = JSONObject().put("url", url).put("name", name)
        val o = execJson(request("/convai/knowledge-base/url").post(body.toString().toRequestBody(json)).build())
        return KbDoc(o.getString("id"), o.optString("name", name), "url")
    }

    suspend fun kbAddText(text: String, name: String): KbDoc {
        val body = JSONObject().put("text", text).put("name", name)
        val o = execJson(request("/convai/knowledge-base/text").post(body.toString().toRequestBody(json)).build())
        return KbDoc(o.getString("id"), o.optString("name", name), "text")
    }

    suspend fun kbDelete(id: String) = withContext(Dispatchers.IO) {
        try {
            client.newCall(request("/convai/knowledge-base/$id?force=true").delete().build()).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 404) throw ApiException(errorMessage(resp.code, resp.body?.string().orEmpty()))
            }
        } catch (e: IOException) {
            throw ApiException(networkMessage(e))
        }
    }

    suspend fun agentSignedUrl(agentId: String): String {
        val o = execJson(request("/convai/conversation/get-signed-url?agent_id=$agentId").get().build())
        return o.optString("signed_url").ifBlank { throw ApiException("تعذّر الحصول على رابط المحادثة") }
    }

    // ---------- generic download (signed URLs, no API key) ----------

    suspend fun download(url: String, out: File, onProgress: ((Float) -> Unit)? = null) = withContext(Dispatchers.IO) {
        try {
            client.newCall(Request.Builder().url(url).get().build()).execute().use { resp ->
                if (!resp.isSuccessful) throw ApiException("تعذّر تنزيل الملف (${resp.code})")
                val body = resp.body ?: throw ApiException("الملف فارغ")
                val total = body.contentLength()
                out.parentFile?.mkdirs()
                out.outputStream().use { os ->
                    val input = body.byteStream()
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        os.write(buf, 0, n)
                        done += n
                        if (total > 0) onProgress?.invoke(done.toFloat() / total)
                    }
                }
            }
        } catch (e: IOException) {
            out.delete()
            throw ApiException(networkMessage(e))
        }
    }

    /** Plain GET returning text (public URLs, used by the updater). */
    suspend fun fetchText(url: String): String = withContext(Dispatchers.IO) {
        try {
            client.newCall(Request.Builder().url(url).header("Cache-Control", "no-cache").get().build()).execute().use { resp ->
                if (!resp.isSuccessful) throw ApiException("تعذّر التحقق من التحديث (${resp.code})")
                resp.body?.string().orEmpty()
            }
        } catch (e: IOException) {
            throw ApiException(networkMessage(e))
        }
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
