package com.sawti.studio

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import com.sawti.studio.data.DialogueLine
import com.sawti.studio.data.DUB_LANGUAGES
import com.sawti.studio.data.fileKind
import com.sawti.studio.data.mimeOf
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
    var ttsModel by mutableStateOf(prefs.getString("model", "eleven_v4")!!.let { if (it == "eleven_turbo_v2_5") "eleven_v4_turbo" else it })
        private set
    var stability by mutableFloatStateOf(0.5f)
    var similarity by mutableFloatStateOf(0.75f)

    // ---------- dialogue options ----------
    var dialogueModel by mutableStateOf("eleven_v4")
    var dlgStability by mutableFloatStateOf(0.5f)
    var dlgSimilarity by mutableFloatStateOf(1f)
    var dialect by mutableStateOf("natural")
    var dialogueTopic by mutableStateOf("")
    var dialogueCount by mutableFloatStateOf(10f)
    /** Lines as they were before the last dialect rewrite (for undo). */
    var dialectUndo by mutableStateOf<List<com.sawti.studio.data.DialogueLine>?>(null)
    /** The dialect the current lines were rewritten into (null = not rewritten since the last edit). */
    var dialectApplied by mutableStateOf<String?>(null)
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
        agentSession?.stop()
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
            try { collections = api.collections() } catch (_: Exception) { collections = emptyList() }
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

    private fun newOutFile(tool: Tool, ext: String = "mp3") =
        File(File(ctx.filesDir, "results").apply { mkdirs() }, "${tool.name.lowercase()}_${System.currentTimeMillis()}.$ext")

    private fun addResult(tool: Tool, voice: String?, text: String, file: File?, reusable: Boolean) {
        val item = ResultItem(System.currentTimeMillis(), tool, voice, System.currentTimeMillis(), text, file, reusable)
        results.add(0, item)
        saveResults()
        if (file != null && fileKind(file) == "audio") audio.play(resultKey(item), file.absolutePath)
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
            send.type = mimeOf(f)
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
            if (ttsModel !in setOf("eleven_v3", "eleven_v4", "eleven_v4_turbo")) {
                selectModel("eleven_v4")
                toast("بدّلنا النموذج إلى v4 لأن وسوم المشاعر تعمل معه")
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
        if (dialect != "natural" && dialectApplied != dialect) {
            // Rewrite first so the user can review the dialect text before spending credits on audio.
            rewriteDialect(thenNotify = true)
            return
        }
        runTask(Tool.DIALOGUE) {
            val out = newOutFile(Tool.DIALOGUE)
            api.dialogue(
                lines.map { (if (it.speaker == 0) a.id else b.id) to it.text.trim() },
                dialogueModel, dlgStability, dlgSimilarity, out,
            )
            val script = lines.joinToString("\n") { (if (it.speaker == 0) a.name else b.name) + ": " + it.text.trim() }
            val d = com.sawti.studio.data.DIALECTS.firstOrNull { it.key == dialect }?.label ?: ""
            addResult(Tool.DIALOGUE, "${a.name} و ${b.name}" + if (dialect != "natural") " · $d" else "", script, out, false)
            refreshCredits()
        }
    }

    /** Rewrites every dialogue line into the chosen dialect with a helper AI agent. */
    fun rewriteDialect(thenNotify: Boolean = false) {
        val d = com.sawti.studio.data.DIALECTS.firstOrNull { it.key == dialect } ?: return
        if (d.key == "natural") return
        val lines = dialogueLines.toList()
        if (lines.none { it.text.isNotBlank() }) return toast("اكتب الحوار أولاً")
        runTask(Tool.DIALOGUE) {
            val msg = buildString {
                append("اللهجة المطلوبة: ").append(d.label).append("\n").append(d.guide).append("\n\nالحوار:\n")
                lines.forEachIndexed { i, l -> append("[[").append(i + 1).append("]] ").append(l.text.trim()).append("\n") }
            }
            val reply = com.sawti.studio.wa.TextAgent.askWith(
                ctx, api, "dlg_agent", "Sawti Dialects", com.sawti.studio.data.dialectPrompt(), msg,
            )
            val found = Regex("""\[\[(\d+)]]\s*(.*?)(?=\[\[\d+]]|$)""", RegexOption.DOT_MATCHES_ALL)
                .findAll(reply).associate { it.groupValues[1].toInt() to it.groupValues[2].trim() }
            if (found.isEmpty()) throw com.sawti.studio.data.ApiException("ما قدرت أحوّل النص، جرّب مرة ثانية")
            dialectUndo = lines
            lines.forEachIndexed { i, l ->
                val t = found[i + 1]
                if (!t.isNullOrBlank() && l.text.isNotBlank()) {
                    val idx = dialogueLines.indexOfFirst { it.id == l.id }
                    if (idx >= 0) dialogueLines[idx] = dialogueLines[idx].copy(text = t)
                }
            }
            dialectApplied = d.key
            toast(if (thenNotify) "حوّلت النص إلى ${d.label} — راجعه ثم اضغط «أنشئ الحوار»" else "تم التحويل إلى ${d.label}")
        }
    }

    /** Writes a whole dialogue (A/B alternating) from a topic with a helper AI agent. */
    fun writeDialogue() {
        val topic = dialogueTopic.trim()
        if (topic.isEmpty()) return toast("اكتب موضوع الحوار")
        val n = dialogueCount.toInt().coerceIn(2, 30)
        val a = speakerVoice(0)?.name ?: "أ"
        val b = speakerVoice(1)?.name ?: "ب"
        val d = com.sawti.studio.data.DIALECTS.firstOrNull { it.key == dialect }
        runTask(Tool.DIALOGUE) {
            val msg = buildString {
                append("الموضوع: ").append(topic).append("\n")
                append("عدد الأسطر: ").append(n).append("\n")
                append("المتحدث أ اسمه ").append(a).append(" والمتحدث ب اسمه ").append(b).append(". يبدأ أ ويتبادلان.\n")
                if (d != null && d.key != "natural") append("اللهجة: ").append(d.label).append(". ").append(d.guide).append("\n")
                else append("اللهجة: سعودية بيضاء طبيعية.\n")
            }
            val prompt = """أنت كاتب حوارات صوتية عربية قصيرة وطبيعية. تكتب حواراً بين شخصين أ و ب حسب الموضوع والعدد واللهجة المطلوبة.
أرجع الحوار فقط بهذا الشكل، سطراً لكل جملة حوار، بلا مقدمة ولا شرح:
[[A]] كلام المتحدث أ
[[B]] كلام المتحدث ب
قواعد: جمل طبيعية قصيرة إلى متوسطة كأنها كلام حقيقي. يمكنك إضافة وسوم مشاعر إنجليزية بين أقواس مربعة مفردة مثل [laughs] [excited] [whispers] [sighs] [curious] بشكل معتدل. اكتب الأرقام كلاماً. لا تذكر أسماء المتحدثين داخل الأسطر إلا إذا كان طبيعياً. التزم بالعدد المطلوب تماماً."""
            val reply = com.sawti.studio.wa.TextAgent.askWith(ctx, api, "dlg_writer", "Sawti Dialogue Writer", prompt, msg)
            val out = Regex("""\[\[([AB])]]\s*(.*?)(?=\[\[[AB]]]|$)""", RegexOption.DOT_MATCHES_ALL)
                .findAll(reply).map { (if (it.groupValues[1] == "A") 0 else 1) to it.groupValues[2].trim() }
                .filter { it.second.isNotBlank() }.toList()
            if (out.isEmpty()) throw com.sawti.studio.data.ApiException("ما قدرت أكتب الحوار، جرّب مرة ثانية")
            dialectUndo = dialogueLines.toList()
            dialogueLines.clear()
            out.forEachIndexed { i, (sp, t) -> dialogueLines.add(com.sawti.studio.data.DialogueLine(System.nanoTime() + i, sp, t)) }
            dialectApplied = dialect   // already written in the chosen dialect
            toast("كتبت ${out.size} سطر — راجعها ثم اضغط «أنشئ الحوار»")
        }
    }

    fun undoDialect() {
        val prev = dialectUndo ?: return
        dialogueLines.clear(); dialogueLines.addAll(prev)
        dialectUndo = null; dialectApplied = null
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
            api.textToSpeech(voice.id, text, ttsModel, stability, similarity, style, speed, out, activeDictionary())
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
            val (raw, lang, words) = api.speechToTextDetailed(input, sttDiarize)
            sttWords = words
            val text = if (sttDiarize && words.any { it.speaker != null }) speakerTranscript(words) else raw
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
            else -> { inputs[Tool.ISO.tab] = input; tab = Tool.ISO.tab }
        }
    }

    fun clearInput(forTab: Int) {
        inputs.remove(forTab)?.file?.delete()
    }

    // ---------- download ----------

    fun saveToDownloads(item: ResultItem) {
        val src = item.file ?: return
        viewModelScope.launch {
            val name = "Sawti_${item.tool.name.lowercase()}_${item.id}.${src.extension}"
            val ok = withContext(Dispatchers.IO) {
                try {
                    if (Build.VERSION.SDK_INT >= 29) {
                        val cr = ctx.contentResolver
                        val values = ContentValues().apply {
                            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                            put(MediaStore.MediaColumns.MIME_TYPE, mimeOf(src))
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

    // =====================================================================
    // v1.4: More tools
    // =====================================================================

    var moreTool by mutableStateOf<Tool?>(null)

    // ---------- collections ----------
    var collections by mutableStateOf<List<Pair<String, String>>>(emptyList())
        private set
    var collectionFilter by mutableStateOf<String?>(null)
        private set
    var collectionVoiceIds by mutableStateOf<Set<String>>(emptySet())
        private set

    fun selectCollection(id: String?) {
        collectionFilter = id
        collectionVoiceIds = emptySet()
        if (id == null) return
        genderFilter = "all"
        viewModelScope.launch {
            try { collectionVoiceIds = api.collectionVoiceIds(id) }
            catch (e: ApiException) { toast(e.message ?: "تعذّر جلب المجموعة"); collectionFilter = null }
        }
    }

    // ---------- STT extras / SRT ----------
    var sttDiarize by mutableStateOf(false)
    var sttWords by mutableStateOf<List<ElevenApi.SttWord>>(emptyList())
        private set

    private fun speakerTranscript(words: List<ElevenApi.SttWord>): String {
        val sb = StringBuilder()
        var current: String? = null
        val names = mutableMapOf<String, Int>()
        words.forEach { w ->
            val sp = w.speaker ?: current
            if (sp != null && sp != current) {
                val n = names.getOrPut(sp) { names.size + 1 }
                if (sb.isNotEmpty()) sb.append("\n\n")
                sb.append("المتحدث ").append(n).append(": ")
                current = sp
            }
            sb.append(w.text)
        }
        return sb.toString().replace(Regex(" {2,}"), " ").trim()
    }

    private fun srtTime(t: Double): String {
        val ms = (t * 1000).toLong().coerceAtLeast(0)
        return "%02d:%02d:%02d,%03d".format(java.util.Locale.US, ms / 3_600_000, (ms / 60_000) % 60, (ms / 1000) % 60, ms % 1000)
    }

    /** Groups words into subtitle cues of ~7 words / 3.5 s. */
    private fun buildSrt(words: List<ElevenApi.SttWord>): String {
        val real = words.filter { it.text.isNotBlank() }
        val sb = StringBuilder()
        var i = 0
        var n = 1
        while (i < real.size) {
            val start = real[i].start
            var j = i
            while (j + 1 < real.size && j - i < 7 && real[j + 1].end - start < 3.5) j++
            val line = real.subList(i, j + 1).joinToString(" ") { it.text.trim() }
            sb.append(n++).append('\n').append(srtTime(start)).append(" --> ").append(srtTime(real[j].end))
                .append('\n').append(line).append("\n\n")
            i = j + 1
        }
        return sb.toString()
    }

    fun srtFromStt() {
        if (sttWords.isEmpty()) return toast("فرّغ مقطعاً أولاً")
        val out = newOutFile(Tool.SRT, "srt")
        out.writeText(buildSrt(sttWords))
        addResult(Tool.SRT, null, "ترجمة SRT من التفريغ (${sttWords.count { it.text.isNotBlank() }} كلمة)", out, false)
        toast("تم إنشاء ملف الترجمة ✓ — تجده في النتائج")
    }

    /** Forced alignment for a generated voice result -> SRT. */
    fun srtForResult(item: ResultItem) {
        val f = item.file ?: return
        if (fileKind(f) != "audio" || item.text.isBlank()) return toast("هذه النتيجة بدون نص")
        runTask(Tool.SRT) {
            val words = api.forcedAlignment(f, mimeOf(f), item.text.replace(Regex("\\[[^\\]]*\\]"), " "))
            val out = newOutFile(Tool.SRT, "srt")
            out.writeText(buildSrt(words))
            addResult(Tool.SRT, item.voiceName, "ترجمة SRT: " + item.text.take(60), out, false)
            toast("تم إنشاء ملف الترجمة ✓")
        }
    }

    // ---------- voice design ----------
    var designDescription by mutableStateOf("")
    var designText by mutableStateOf("مرحباً بكم، هذا صوتي الجديد الذي صممته بالذكاء الاصطناعي. أتمنى أن يعجبكم، وأن يكون مناسباً لإعلاناتكم وقصصكم ومقاطعكم القادمة.")
    var designModel by mutableStateOf("eleven_ttv_v3")
    var designEnhance by mutableStateOf(true)
    var designPreviews by mutableStateOf<List<Pair<String, File>>>(emptyList())
        private set
    var designPick by mutableStateOf<String?>(null)
    var designName by mutableStateOf("")

    fun designVoice() {
        val d = designDescription.trim()
        if (d.length < 20) return toast("اكتب وصفاً أطول للصوت (20 حرفاً على الأقل)")
        val t = designText.trim()
        if (t.isNotEmpty() && t.length < 100) return toast("نص التجربة يجب أن يكون 100 حرف على الأقل، أو اتركه فارغاً")
        runTask(Tool.DESIGN) {
            designPreviews.forEach { it.second.delete() }
            designPreviews = emptyList()
            designPick = null
            val previews = api.designVoice(d, t.take(1000).ifBlank { null }, designModel, designEnhance)
            val dir = File(ctx.cacheDir, "design").apply { mkdirs() }
            designPreviews = previews.mapIndexed { i, p ->
                val f = File(dir, "preview_${System.currentTimeMillis()}_$i.mp3")
                f.writeBytes(p.audio)
                p.generatedVoiceId to f
            }
            designPreviews.firstOrNull()?.let { (id, f) -> designPick = id; audio.play("design_$id", f.absolutePath) }
            refreshCredits()
        }
    }

    fun saveDesign() {
        val id = designPick ?: return toast("اختر واحدة من العيّنات")
        val name = designName.trim().ifBlank { return toast("اكتب اسماً للصوت") }
        runTask(Tool.DESIGN) {
            val voiceId = api.saveDesignedVoice(name, designDescription.trim(), id)
            rememberMyVoice(voiceId, name)
            val v = Voice(voiceId, name, null, "صوت مصمَّم بالوصف", null, cloned = true)
            voices = listOf(v) + voices.filter { it.id != voiceId }
            selectVoice(voiceId)
            designPreviews.forEach { it.second.delete() }
            designPreviews = emptyList()
            designPick = null
            designName = ""
            toast("تم حفظ صوت «$name» واختياره ✓")
            loadVoices()
        }
    }

    // ---------- dubbing ----------
    var dubTarget by mutableStateOf("en")
    var dubSource by mutableStateOf("")
    var dubStatus by mutableStateOf<String?>(null)
        private set

    fun dub() {
        val input = inputs[DUB_TAB] ?: return toast("اختر ملف فيديو أو صوت أولاً")
        runTask(Tool.DUB) {
            dubStatus = "جاري رفع الملف…"
            val project = api.createDubProject(input, dubTarget, dubSource.ifBlank { null })
            val started = System.currentTimeMillis()
            var url: String? = null
            while (System.currentTimeMillis() - started < 30 * 60_000) {
                delay(6000)
                val st = api.dubStatus(project)
                dubStatus = when {
                    st.project == "queued" || st.project == "preparing" -> "جاري تحليل الملف…"
                    st.target == "queued" -> "في الطابور…"
                    st.target == "processing" -> "جاري الدبلجة… (قد تأخذ عدة دقائق)"
                    else -> "جاري المعالجة…"
                }
                if (st.project == "failed" || st.target == "failed") throw ApiException("فشلت الدبلجة: ${st.error ?: "خطأ غير معروف"}")
                if (st.target == "completed" && st.audioUrl != null) { url = st.audioUrl; break }
            }
            if (url == null) throw ApiException("الدبلجة أخذت وقتاً طويلاً، حاول لاحقاً")
            dubStatus = "جاري تنزيل الصوت المدبلج…"
            val out = newOutFile(Tool.DUB, "flac")
            api.download(url, out)
            val lang = DUB_LANGUAGES.firstOrNull { it.first == dubTarget }?.second ?: dubTarget
            addResult(Tool.DUB, null, "دبلجة «${input.label}» إلى $lang", out, false)
            refreshCredits()
        }
    }

    fun clearDubStatus() { dubStatus = null }

    // ---------- pronunciation dictionary ----------
    val dictRules = mutableStateListOf<Pair<String, String>>()
    var dictEnabled by mutableStateOf(prefs.getBoolean("dict_enabled", true))
        private set
    var dictWord by mutableStateOf("")
    var dictAlias by mutableStateOf("")

    private fun loadDictionary() {
        try {
            val arr = JSONArray(prefs.getString("dict_rules", "[]"))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                dictRules.add(o.getString("w") to o.getString("a"))
            }
        } catch (_: Exception) { }
    }

    private fun saveDictionaryLocal() {
        val arr = JSONArray()
        dictRules.forEach { arr.put(JSONObject().put("w", it.first).put("a", it.second)) }
        prefs.edit().putString("dict_rules", arr.toString()).apply()
    }

    private fun activeDictionary(): Pair<String, String>? {
        if (!dictEnabled || dictRules.isEmpty()) return null
        val id = prefs.getString("dict_id", null) ?: return null
        val ver = prefs.getString("dict_version", null) ?: return null
        return id to ver
    }

    fun changeDictEnabled(on: Boolean) {
        dictEnabled = on
        prefs.edit().putBoolean("dict_enabled", on).apply()
    }

    fun addDictRule() {
        val w = dictWord.trim()
        val a = dictAlias.trim()
        if (w.isEmpty() || a.isEmpty()) return toast("اكتب الكلمة وطريقة نطقها")
        runTask(Tool.DICT) {
            val id = prefs.getString("dict_id", null)
            val version = if (id == null) {
                val (newId, ver) = api.createDictionary(listOf(w to a))
                prefs.edit().putString("dict_id", newId).apply()
                ver
            } else api.addDictionaryRules(id, listOf(w to a))
            prefs.edit().putString("dict_version", version).apply()
            dictRules.removeAll { it.first == w }
            dictRules.add(0, w to a)
            saveDictionaryLocal()
            dictWord = ""; dictAlias = ""
            toast("أُضيفت القاعدة ✓")
        }
    }

    fun removeDictRule(word: String) {
        val id = prefs.getString("dict_id", null)
        runTask(Tool.DICT) {
            if (id != null) {
                val ver = api.removeDictionaryRules(id, listOf(word))
                prefs.edit().putString("dict_version", ver).apply()
            }
            dictRules.removeAll { it.first == word }
            saveDictionaryLocal()
        }
    }

    // ---------- image & video ----------
    var mediaKind by mutableStateOf("image")
    var mediaPrompt by mutableStateOf("")
    var mediaAspect by mutableStateOf("1:1")
    var mediaImageModel by mutableStateOf("gemini-3.1-flash-image")
    var mediaVideoModel by mutableStateOf("bytedance-seedance-v2-fast")
    var mediaStatus by mutableStateOf<String?>(null)
        private set

    fun generateMedia() {
        val prompt = mediaPrompt.trim()
        if (prompt.isEmpty()) return toast("اكتب وصف ما تريد إنشاءه")
        val video = mediaKind == "video"
        val tool = if (video) Tool.VIDEO else Tool.IMAGE
        runTask(tool) {
            mediaStatus = "جاري الإرسال…"
            val body = JSONObject().put("prompt", prompt)
            if (video) {
                body.put("model_id", mediaVideoModel)
                val veo = mediaVideoModel.startsWith("veo")
                body.put("aspect_ratio", if (veo && mediaAspect == "1:1") "16:9" else mediaAspect)
                body.put("duration_secs", if (veo) 6 else 5)
            } else {
                body.put("model_id", mediaImageModel)
                body.put("aspect_ratio", mediaAspect)
            }
            val kind = if (video) "video" else "image"
            val id = api.flowsCreate(kind, body)
            val started = System.currentTimeMillis()
            var state: ElevenApi.FlowState? = null
            while (System.currentTimeMillis() - started < 15 * 60_000) {
                delay(if (video) 5000 else 2500)
                val st = api.flowsGet(kind, id)
                mediaStatus = if (st.status == "pending") "في الطابور…" else if (video) "جاري إنشاء الفيديو… (دقيقة أو أكثر)" else "جاري الرسم…"
                if (st.status == "failed") throw ApiException("فشل الإنشاء: ${st.error ?: "خطأ غير معروف"}")
                if (st.status == "completed" && st.url != null) { state = st; break }
            }
            val done = state ?: throw ApiException("أخذ وقتاً طويلاً، حاول لاحقاً")
            mediaStatus = "جاري التنزيل…"
            val ext = when {
                done.mime.contains("png") -> "png"
                done.mime.contains("webp") -> "webp"
                done.mime.contains("jpeg") || done.mime.contains("jpg") -> "jpg"
                done.mime.contains("mp4") || video -> "mp4"
                else -> "png"
            }
            val out = newOutFile(tool, ext)
            api.download(done.url!!, out)
            addResult(tool, null, prompt, out, false)
            refreshCredits()
        }
    }

    fun clearMediaStatus() { mediaStatus = null }

    // ---------- voice agent ----------
    var agentPrompt by mutableStateOf(
        prefs.getString(
            "agent_prompt",
            "أنت مساعد ودود وخفيف الدم تتكلم باللهجة السعودية البيضاء. تجاوب باختصار وبوضوح، وتساعد المستخدم في أي سؤال."
        )!!
    )
    var agentFirst by mutableStateOf(prefs.getString("agent_first", "هلا والله! وش أقدر أخدمك فيه اليوم؟")!!)
    var agentActive by mutableStateOf(false)
        private set
    var agentStatus by mutableStateOf("")
        private set
    var agentSpeaking by mutableStateOf(false)
        private set
    var agentMuted by mutableStateOf(false)
        private set
    val agentMessages = mutableStateListOf<Pair<String, String>>()
    private var agentSession: com.sawti.studio.audio.AgentSession? = null

    fun startAgent() {
        if (agentActive) return
        val voice = selectedVoice ?: return toast("اختر صوتاً من التبويب الأول")
        audio.stop()
        if (recordingTab != null) stopRecording()
        agentActive = true
        agentMuted = false
        agentMessages.clear()
        agentStatus = "جاري تجهيز المساعد…"
        viewModelScope.launch {
            try {
                val sig = "${voice.id}|$agentPrompt|$agentFirst"
                var agentId = prefs.getString("agent_id", null)
                if (agentId == null || prefs.getString("agent_sig", null) != sig) {
                    agentId = api.createAgent("Sawti — ${voice.name}", agentPrompt.trim(), agentFirst.trim(), voice.id, "ar")
                    prefs.edit().putString("agent_id", agentId).putString("agent_sig", sig)
                        .putString("agent_prompt", agentPrompt).putString("agent_first", agentFirst).apply()
                }
                val url = api.agentSignedUrl(agentId)
                val main = android.os.Handler(android.os.Looper.getMainLooper())
                val session = com.sawti.studio.audio.AgentSession(
                    ctx, api.client,
                    onStatus = { st -> main.post { agentStatus = st } },
                    onMessage = { role, text -> main.post { agentMessages.add(role to text) } },
                    onSpeaking = { sp -> main.post { agentSpeaking = sp } },
                    onEnded = { err ->
                        main.post {
                            agentActive = false
                            agentSpeaking = false
                            agentSession = null
                            agentStatus = err ?: "انتهت المحادثة"
                            refreshCredits()
                        }
                    },
                )
                agentSession = session
                session.start(url)
            } catch (e: ApiException) {
                agentActive = false
                agentStatus = e.message ?: "تعذّر بدء المحادثة"
                toast(agentStatus)
            } catch (e: Exception) {
                agentActive = false
                agentStatus = "تعذّر بدء المحادثة"
            }
        }
    }

    fun stopAgent() {
        agentSession?.stop()
        agentSession = null
        agentActive = false
    }

    fun toggleAgentMute() {
        agentMuted = !agentMuted
        agentSession?.setMuted(agentMuted)
    }

    // ---------- in-app update ----------
    data class UpdateInfo(val versionCode: Int, val versionName: String, val notes: String)

    var updateInfo by mutableStateOf<UpdateInfo?>(null)
        private set
    var updateProgress by mutableStateOf<Float?>(null)
        private set
    var updateChecking by mutableStateOf(false)
        private set

    fun checkUpdate(manual: Boolean) {
        if (updateChecking) return
        updateChecking = true
        viewModelScope.launch {
            try {
                val txt = api.fetchText(UPDATE_BASE + "sawti-version.json?t=" + System.currentTimeMillis())
                val o = JSONObject(txt)
                val info = UpdateInfo(o.getInt("versionCode"), o.optString("versionName"), o.optString("notes"))
                if (info.versionCode > BuildConfig.VERSION_CODE) {
                    updateInfo = info
                    if (manual) toast("يوجد تحديث جديد: ${info.versionName}")
                } else {
                    updateInfo = null
                    if (manual) toast("أنت على آخر نسخة ✓ (${BuildConfig.VERSION_NAME})")
                }
            } catch (e: Exception) {
                if (manual) toast("تعذّر التحقق من التحديث")
            } finally {
                updateChecking = false
            }
        }
    }

    /** Downloads the new APK; calls onReady with the file when done. */
    fun downloadUpdate(onReady: (File) -> Unit) {
        if (updateProgress != null) return
        updateProgress = 0f
        viewModelScope.launch {
            try {
                val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
                dir.listFiles()?.forEach { it.delete() }
                val out = File(dir, "Sawti.apk")
                api.download(UPDATE_BASE + "Sawti.apk?t=" + System.currentTimeMillis(), out) { p ->
                    viewModelScope.launch { updateProgress = p }
                }
                updateProgress = null
                onReady(out)
            } catch (e: Exception) {
                updateProgress = null
                toast((e as? ApiException)?.message ?: "تعذّر تنزيل التحديث")
            }
        }
    }

    fun installIntent(apk: File): Intent {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", apk)
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    // Runs after every property above is initialised.
    init {
        loadDictionary()
        checkUpdate(manual = false)
    }

    companion object {
        const val CLONE_TAB = 6
        const val DUB_TAB = 7
        const val UPDATE_BASE = "https://github.com/aborazaniphone-cloud/salla-releases/releases/download/sawti/"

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
