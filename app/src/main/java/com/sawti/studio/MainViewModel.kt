package com.sawti.studio

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import com.sawti.studio.data.DialogueLine
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sawti.studio.audio.AudioController
import com.sawti.studio.audio.Recorder
import com.sawti.studio.data.ApiException
import com.sawti.studio.data.AudioInput
import com.sawti.studio.data.ElevenApi
import com.sawti.studio.data.FALLBACK_VOICES
import com.sawti.studio.data.KeyStore
import com.sawti.studio.data.ResultItem
import com.sawti.studio.data.Tool
import com.sawti.studio.data.Voice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val ctx: Context get() = getApplication()
    private val keyStore = KeyStore(app)
    private val api = ElevenApi { keyStore.get() }
    private val recorder = Recorder(app)
    private val prefs = app.getSharedPreferences("sawti", Context.MODE_PRIVATE)
    val audio = AudioController(app)

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    // ---------- shared ----------
    var tab by mutableIntStateOf(0)
    var busyTool by mutableStateOf<Tool?>(null)
        private set

    var creditLimit by mutableStateOf(0L)
        private set
    var creditUsed by mutableStateOf(0L)
        private set
    var creditsKnown by mutableStateOf(false)
        private set
    var creditsError by mutableStateOf<String?>(null)
        private set

    var voices by mutableStateOf<List<Voice>>(emptyList())
        private set
    var voicesLoading by mutableStateOf(false)
        private set
    var voicesFallback by mutableStateOf(false)
        private set
    var voicesNote by mutableStateOf<String?>(null)
        private set
    var genderFilter by mutableStateOf("all")
    var selectedVoiceId by mutableStateOf(prefs.getString("voice_id", null))
        private set

    val selectedVoice: Voice?
        get() = voices.firstOrNull { it.id == selectedVoiceId } ?: voices.firstOrNull()

    val results = mutableStateListOf<ResultItem>()

    // ---------- TTS ----------
    var ttsText by mutableStateOf("")
    var ttsModel by mutableStateOf(prefs.getString("model", "eleven_multilingual_v2")!!)
        private set
    var stability by mutableFloatStateOf(0.5f)
    var similarity by mutableFloatStateOf(0.75f)
    var style by mutableFloatStateOf(0f)
    var speed by mutableFloatStateOf(1f)

    var ttsMode by mutableStateOf("single")   // "single" or "dialogue"
    val dialogueLines = mutableStateListOf(
        DialogueLine(1, 0, "السلام عليكم! وش رايك نجرب ميزة الحوار في صوتي؟"),
        DialogueLine(2, 1, "[excited] وعليكم السلام! يلا، خلنا نسوي مقطع يضحك."),
    )
    var speakerA by mutableStateOf<String?>(prefs.getString("speaker_a", null))
        private set
    var speakerB by mutableStateOf<String?>(prefs.getString("speaker_b", null))
        private set
    var focusedLine by mutableStateOf<Long?>(null)

    // ---------- clone ----------
    var cloneOpen by mutableStateOf(false)
    var cloneName by mutableStateOf("")
    var cloneRemoveNoise by mutableStateOf(true)
    var cloneConsent by mutableStateOf(false)

    // ---------- SFX ----------
    var sfxText by mutableStateOf("")
    var sfxSeconds by mutableFloatStateOf(5f)
    var sfxInfluence by mutableFloatStateOf(0.3f)

    // ---------- Music ----------
    var musicText by mutableStateOf("")
    var musicSeconds by mutableFloatStateOf(30f)

    // ---------- audio inputs (tabs 3,4,5) ----------
    val inputs = mutableStateMapOf<Int, AudioInput>()
    var recordingTab by mutableStateOf<Int?>(null)
        private set
    var recordSeconds by mutableIntStateOf(0)
        private set
    private var recordTicker: Job? = null

    // ---------- STT ----------
    var sttText by mutableStateOf("")
        private set
    var sttLanguage by mutableStateOf("")
        private set

    private val resultsFile = File(app.filesDir, "results.json")

    init {
        loadResults()
        audio.onError = { toast(it) }
        loadVoices()
        refreshCredits()
    }

    override fun onCleared() {
        audio.release()
        recorder.cancel()
    }

    fun toast(msg: String) {
        _messages.trySend(msg)
    }

    // ---------- settings ----------

    val currentKeyMasked: String
        get() = keyStore.get().let { if (it.length > 10) it.take(5) + "••••" + it.takeLast(4) else "••••" }
    val isCustomKey: Boolean get() = keyStore.isCustom()

    fun saveKey(key: String) {
        if (key.isBlank()) {
            toast("المفتاح فارغ")
            return
        }
        keyStore.set(key)
        toast("تم حفظ المفتاح")
        loadVoices(); refreshCredits()
    }

    fun resetKey() {
        keyStore.reset()
        toast("رجع المفتاح الافتراضي")
        loadVoices(); refreshCredits()
    }

    // ---------- data ----------

    fun loadVoices() {
        voicesLoading = true
        viewModelScope.launch {
            try {
                val list = api.voices()
                voicesNote = null
                val mine = myVoices().filter { m -> list.none { it.id == m.id } }
                voices = (mine + list).sortedByDescending { it.cloned }.ifEmpty { FALLBACK_VOICES }
                voicesFallback = list.isEmpty()
            } catch (e: ApiException) {
                voices = myVoices() + FALLBACK_VOICES
                voicesFallback = true
                voicesNote = e.message
            } catch (e: Exception) {
                voices = myVoices() + FALLBACK_VOICES
                voicesFallback = true
            } finally {
                voicesLoading = false
                if (voices.none { it.id == selectedVoiceId }) selectedVoiceId = voices.firstOrNull()?.id
            }
        }
    }

    fun refreshCredits() {
        viewModelScope.launch {
            try {
                val (limit, used) = api.subscription()
                creditLimit = limit
                creditUsed = used
                creditsKnown = true
                creditsError = null
            } catch (e: ApiException) {
                creditsKnown = false
                creditsError = if ("user_read" in (e.message ?: "")) "يحتاج صلاحية user_read"
                else if ("الإنترنت" in (e.message ?: "")) "لا يوجد إنترنت" else "تعذّر الجلب"
            } catch (_: Exception) {
                creditsKnown = false
                creditsError = "تعذّر الجلب"
            }
        }
    }

    fun selectVoice(id: String) {
        selectedVoiceId = id
        prefs.edit().putString("voice_id", id).apply()
    }

    fun selectModel(id: String) {
        ttsModel = id
        prefs.edit().putString("model", id).apply()
    }

    // ---------- tasks ----------

    private fun runTask(tool: Tool, block: suspend () -> Unit) {
        if (busyTool != null) {
            toast("انتظر حتى ينتهي الطلب الحالي")
            return
        }
        busyTool = tool
        viewModelScope.launch {
            try {
                block()
            } catch (e: ApiException) {
                toast(e.message ?: "حدث خطأ")
            } catch (e: Exception) {
                toast("حدث خطأ غير متوقع: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                busyTool = null
            }
        }
    }

    private fun newOutFile(tool: Tool) =
        File(File(ctx.filesDir, "results").apply { mkdirs() }, "${tool.name.lowercase()}_${System.currentTimeMillis()}.mp3")

    private fun addResult(tool: Tool, voice: String?, text: String, file: File?, reusable: Boolean) {
        val item = ResultItem(System.currentTimeMillis(), tool, voice, System.currentTimeMillis(), text, file, reusable)
        results.add(0, item)
        saveResults()
        if (file != null) audio.play(resultKey(item), file.absolutePath)
    }

    // ---------- persistence ----------

    private fun loadResults() {
        try {
            if (!resultsFile.exists()) return
            val arr = JSONArray(resultsFile.readText())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val tool = try { Tool.valueOf(o.getString("tool")) } catch (_: Exception) { continue }
                val path = o.optString("file")
                val file = if (path.isNotBlank()) File(path).takeIf { it.exists() } else null
                if (path.isNotBlank() && file == null) continue
                results.add(
                    ResultItem(
                        o.getLong("id"), tool,
                        o.optString("voice").ifBlank { null },
                        o.getLong("time"), o.optString("text"), file, o.optBoolean("reusable"),
                    )
                )
            }
        } catch (_: Exception) { }
    }

    private fun saveResults() {
        val snapshot = results.toList()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val arr = JSONArray()
                snapshot.forEach {
                    arr.put(
                        JSONObject()
                            .put("id", it.id).put("tool", it.tool.name)
                            .put("voice", it.voiceName ?: "").put("time", it.time)
                            .put("text", it.text).put("file", it.file?.absolutePath ?: "")
                            .put("reusable", it.reusable)
                    )
                }
                resultsFile.writeText(arr.toString())
            } catch (_: Exception) { }
        }
    }

    fun deleteResult(item: ResultItem) {
        if (audio.playing.value == resultKey(item)) audio.stop()
        results.remove(item)
        item.file?.delete()
        saveResults()
    }

    // ---------- share ----------

    fun shareIntent(item: ResultItem): Intent {
        val f = item.file
        val send = Intent(Intent.ACTION_SEND)
        if (f != null) {
            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
            send.type = "audio/mpeg"
            send.putExtra(Intent.EXTRA_STREAM, uri)
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } else {
            send.type = "text/plain"
            send.putExtra(Intent.EXTRA_TEXT, item.text)
        }
        return Intent.createChooser(send, "مشاركة عبر")
    }

    // ---------- cloned voices kept on device ----------

    private fun myVoices(): List<Voice> = try {
        val arr = JSONArray(prefs.getString("my_voices", "[]"))
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Voice(o.getString("id"), o.getString("name"), null, "صوتك المستنسخ", null, cloned = true)
        }
    } catch (_: Exception) { emptyList() }

    private fun rememberMyVoice(id: String, name: String) {
        val arr = try { JSONArray(prefs.getString("my_voices", "[]")) } catch (_: Exception) { JSONArray() }
        arr.put(JSONObject().put("id", id).put("name", name))
        prefs.edit().putString("my_voices", arr.toString()).apply()
    }

    // ---------- emotion tags / dialogue ----------

    fun insertTag(tag: String) {
        if (ttsMode == "dialogue") {
            val idx = dialogueLines.indexOfFirst { it.id == focusedLine }.takeIf { it >= 0 }
                ?: dialogueLines.lastIndex
            if (idx < 0) return
            val l = dialogueLines[idx]
            dialogueLines[idx] = l.copy(text = (l.text.trimEnd() + " " + tag + " ").trimStart())
        } else {
            ttsText = (ttsText.trimEnd() + " " + tag + " ").trimStart()
            if (ttsModel != "eleven_v3") {
                selectModel("eleven_v3")
                toast("بدّلنا النموذج إلى v3 لأن وسوم المشاعر تعمل معه")
            }
        }
    }

    fun setSpeaker(which: Int, voiceId: String) {
        if (which == 0) { speakerA = voiceId; prefs.edit().putString("speaker_a", voiceId).apply() }
        else { speakerB = voiceId; prefs.edit().putString("speaker_b", voiceId).apply() }
    }

    fun speakerVoice(which: Int): Voice? {
        val id = if (which == 0) speakerA else speakerB
        return voices.firstOrNull { it.id == id }
            ?: voices.getOrNull(if (which == 0) 0 else 1)
    }

    fun addDialogueLine() {
        if (dialogueLines.size >= 30) return toast("الحد 30 سطراً")
        val next = 1 - (dialogueLines.lastOrNull()?.speaker ?: 1)
        dialogueLines.add(DialogueLine(System.nanoTime(), next, ""))
    }

    fun updateLine(id: Long, text: String) {
        val i = dialogueLines.indexOfFirst { it.id == id }
        if (i >= 0) dialogueLines[i] = dialogueLines[i].copy(text = text)
    }

    fun toggleSpeaker(id: Long) {
        val i = dialogueLines.indexOfFirst { it.id == id }
        if (i >= 0) dialogueLines[i] = dialogueLines[i].copy(speaker = 1 - dialogueLines[i].speaker)
    }

    fun removeLine(id: Long) {
        if (dialogueLines.size <= 1) return
        dialogueLines.removeAll { it.id == id }
    }

    fun generateDialogue() {
        val a = speakerVoice(0) ?: return toast("اختر صوت المتحدث أ")
        val b = speakerVoice(1) ?: return toast("اختر صوت المتحدث ب")
        val lines = dialogueLines.filter { it.text.isNotBlank() }
        if (lines.isEmpty()) return toast("اكتب سطراً واحداً على الأقل")
        runTask(Tool.DIALOGUE) {
            val out = newOutFile(Tool.DIALOGUE)
            api.dialogue(lines.map { (if (it.speaker == 0) a.id else b.id) to it.text.trim() }, stability, out)
            val script = lines.joinToString("\n") { (if (it.speaker == 0) a.name else b.name) + ": " + it.text.trim() }
            addResult(Tool.DIALOGUE, "${a.name} و ${b.name}", script, out, false)
            refreshCredits()
        }
    }

    // ---------- cloning ----------

    fun cloneVoice() {
        val name = cloneName.trim()
        val sample = inputs[CLONE_TAB] ?: return toast("سجّل أو ارفع عينة من صوتك أولاً")
        if (name.isEmpty()) return toast("اكتب اسماً للصوت")
        if (!cloneConsent) return toast("أكّد أن الصوت صوتك أو لديك إذن صاحبه")
        runTask(Tool.CLONE) {
            val id = api.addVoice(name, sample, cloneRemoveNoise)
            rememberMyVoice(id, name)
            val v = Voice(id, name, null, "صوتك المستنسخ", null, cloned = true)
            voices = listOf(v) + voices.filter { it.id != id }
            selectVoice(id)
            genderFilter = "all"
            cloneOpen = false
            cloneName = ""
            clearInput(CLONE_TAB)
            toast("تم إنشاء صوت «$name» واختياره ✓")
            loadVoices()
        }
    }

    fun resultKey(item: ResultItem) = "res_${item.id}"

    fun generateTts() {
        val text = ttsText.trim()
        val voice = selectedVoice
        if (text.isEmpty()) return toast("اكتب النص أولاً")
        if (voice == null) return toast("اختر صوتاً أولاً")
        runTask(Tool.TTS) {
            val out = newOutFile(Tool.TTS)
            api.textToSpeech(voice.id, text, ttsModel, stability, similarity, style, speed, out)
            addResult(Tool.TTS, voice.name, text, out, true)
            refreshCredits()
        }
    }

    fun generateSfx() {
        val text = sfxText.trim()
        if (text.isEmpty()) return toast("اكتب وصف المؤثر أولاً")
        runTask(Tool.SFX) {
            val out = newOutFile(Tool.SFX)
            api.soundEffect(text, sfxSeconds, sfxInfluence, out)
            addResult(Tool.SFX, null, text, out, true)
            refreshCredits()
        }
    }

    fun generateMusic() {
        val text = musicText.trim()
        if (text.isEmpty()) return toast("اكتب وصف الموسيقى أولاً")
        runTask(Tool.MUSIC) {
            val out = newOutFile(Tool.MUSIC)
            api.music(text, (musicSeconds.toInt() * 1000), out)
            addResult(Tool.MUSIC, null, text, out, true)
            refreshCredits()
        }
    }

    fun convertVoice() {
        val input = inputs[Tool.STS.tab] ?: return toast("سجّل أو ارفع ملفاً صوتياً أولاً")
        val voice = selectedVoice ?: return toast("اختر صوتاً من التبويب الأول")
        runTask(Tool.STS) {
            val out = newOutFile(Tool.STS)
            api.speechToSpeech(voice.id, input, out)
            addResult(Tool.STS, voice.name, "تحويل: ${input.label}", out, false)
            refreshCredits()
        }
    }

    fun transcribe() {
        val input = inputs[Tool.STT.tab] ?: return toast("سجّل أو ارفع ملفاً صوتياً أولاً")
        runTask(Tool.STT) {
            val (text, lang) = api.speechToText(input)
            sttText = text
            sttLanguage = languageName(lang)
            if (text.isBlank()) toast("لم يُتعرّف على كلام في الملف")
            else addResult(Tool.STT, null, text, null, true)
        }
    }

    fun isolate() {
        val input = inputs[Tool.ISO.tab] ?: return toast("سجّل أو ارفع ملفاً صوتياً أولاً")
        runTask(Tool.ISO) {
            val out = newOutFile(Tool.ISO)
            api.audioIsolation(input, out)
            addResult(Tool.ISO, null, "تنقية: ${input.label}", out, false)
            refreshCredits()
        }
    }

    fun sendSttToTts() {
        if (sttText.isBlank()) return
        ttsText = sttText
        tab = 0
    }

    fun reuse(item: ResultItem) {
        when (item.tool) {
            Tool.SFX -> { sfxText = item.text; tab = 1 }
            Tool.MUSIC -> { musicText = item.text; tab = 2 }
            else -> { ttsText = item.text; tab = 0 }
        }
    }

    fun clearResults() {
        audio.stop()
        results.forEach { it.file?.delete() }
        results.clear()
        saveResults()
    }

    // ---------- recording / upload ----------

    fun startRecording(forTab: Int) {
        if (recordingTab != null) stopRecording()
        audio.stop()
        try {
            recorder.start()
            recordingTab = forTab
            recordSeconds = 0
            recordTicker = viewModelScope.launch {
                while (true) {
                    delay(1000)
                    recordSeconds++
                }
            }
        } catch (e: Exception) {
            recordingTab = null
            toast("تعذّر بدء التسجيل")
        }
    }

    fun stopRecording() {
        val t = recordingTab ?: return
        recordTicker?.cancel()
        recordingTab = null
        val f = recorder.stop()
        if (f == null) {
            toast("التسجيل قصير جداً، حاول مرة ثانية")
        } else {
            inputs[t] = AudioInput(f, "تسجيل ${formatSeconds(recordSeconds)}", "audio/mp4")
        }
    }

    private suspend fun importAudio(uri: Uri): AudioInput = withContext(Dispatchers.IO) {
        val cr = ctx.contentResolver
        var name = "ملف صوتي"
        try {
            cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) name = c.getString(0) ?: name
            }
        } catch (_: Exception) { }
        val mime = (cr.getType(uri) ?: "").substringBefore(';').trim().ifBlank {
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
                ?: "audio/mpeg"
        }
        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
            ?: name.substringAfterLast('.', "mp3")
        val f = File(ctx.cacheDir, "upload_${System.currentTimeMillis()}.$ext")
        cr.openInputStream(uri)?.use { input -> f.outputStream().use { input.copyTo(it) } }
            ?: throw IllegalStateException()
        if (f.length() == 0L) throw IllegalStateException()
        AudioInput(f, name, mime)
    }

    fun useUpload(forTab: Int, uri: Uri) {
        viewModelScope.launch {
            try {
                inputs[forTab] = importAudio(uri)
            } catch (e: Exception) {
                toast("تعذّر قراءة الملف")
            }
        }
    }

    // ---------- "Share to Sawti" ----------

    /** Audio received from another app, waiting for the user to choose what to do with it. */
    var sharedAudio by mutableStateOf<AudioInput?>(null)
        private set

    fun receiveShared(uri: Uri) {
        viewModelScope.launch {
            try {
                sharedAudio = importAudio(uri)
            } catch (e: Exception) {
                toast("تعذّر قراءة المقطع المُشارك")
            }
        }
    }

    fun dismissShared() {
        sharedAudio?.file?.delete()
        sharedAudio = null
    }

    /** target: Tool.CLONE / STT / ISO / STS */
    fun applyShared(target: Tool) {
        val input = sharedAudio ?: return
        sharedAudio = null
        if (recordingTab != null) stopRecording()
        when (target) {
            Tool.CLONE -> {
                inputs[CLONE_TAB] = input
                ttsMode = "single"
                cloneOpen = true
                tab = 0
            }
            Tool.STT -> { inputs[Tool.STT.tab] = input; sttText = ""; tab = Tool.STT.tab }
            Tool.ISO -> { inputs[Tool.ISO.tab] = input; tab = Tool.ISO.tab }
            else -> { inputs[Tool.STS.tab] = input; tab = Tool.STS.tab }
        }
    }

    fun clearInput(forTab: Int) {
        inputs.remove(forTab)?.file?.delete()
    }

    // ---------- download ----------

    fun saveToDownloads(item: ResultItem) {
        val src = item.file ?: return
        viewModelScope.launch {
            val name = "Sawti_${item.tool.name.lowercase()}_${item.id}.mp3"
            val ok = withContext(Dispatchers.IO) {
                try {
                    if (Build.VERSION.SDK_INT >= 29) {
                        val cr = ctx.contentResolver
                        val values = ContentValues().apply {
                            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                            put(MediaStore.MediaColumns.MIME_TYPE, "audio/mpeg")
                            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                            put(MediaStore.MediaColumns.IS_PENDING, 1)
                        }
                        val uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                            ?: return@withContext false
                        cr.openOutputStream(uri)?.use { os -> src.inputStream().use { it.copyTo(os) } }
                        values.clear()
                        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                        cr.update(uri, values, null, null)
                    } else {
                        @Suppress("DEPRECATION")
                        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                        dir.mkdirs()
                        src.copyTo(File(dir, name), overwrite = true)
                    }
                    true
                } catch (e: Exception) {
                    false
                }
            }
            toast(if (ok) "تم الحفظ في التنزيلات: $name" else "تعذّر حفظ الملف")
        }
    }

    companion object {
        const val CLONE_TAB = 6

        fun formatSeconds(s: Int) = "%d:%02d".format(s / 60, s % 60)

        fun languageName(code: String): String = when (code.lowercase()) {
            "ar", "ara" -> "العربية"
            "en", "eng" -> "الإنجليزية"
            "fr", "fra", "fre" -> "الفرنسية"
            "es", "spa" -> "الإسبانية"
            "de", "deu", "ger" -> "الألمانية"
            "tr", "tur" -> "التركية"
            "ur", "urd" -> "الأردية"
            "hi", "hin" -> "الهندية"
            "fa", "fas", "per" -> "الفارسية"
            "" -> "غير معروفة"
            else -> code
        }
    }
}
