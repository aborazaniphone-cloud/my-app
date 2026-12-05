package com.sawti.studio

import android.app.Application
import android.content.ContentValues
import android.content.Context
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

    init {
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
                voices = list.ifEmpty { FALLBACK_VOICES }
                voicesFallback = list.isEmpty()
            } catch (e: ApiException) {
                voices = FALLBACK_VOICES
                voicesFallback = true
                voicesNote = e.message
            } catch (e: Exception) {
                voices = FALLBACK_VOICES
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
        if (file != null) audio.play(resultKey(item), file.absolutePath)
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

    fun useUpload(forTab: Int, uri: Uri) {
        viewModelScope.launch {
            try {
                val input = withContext(Dispatchers.IO) {
                    val cr = ctx.contentResolver
                    val mime = cr.getType(uri) ?: "audio/mpeg"
                    var name = "ملف صوتي"
                    cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) name = c.getString(0) ?: name
                    }
                    val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
                        ?: name.substringAfterLast('.', "mp3")
                    val f = File(ctx.cacheDir, "upload_${System.currentTimeMillis()}.$ext")
                    cr.openInputStream(uri)?.use { input -> f.outputStream().use { input.copyTo(it) } }
                        ?: throw IllegalStateException()
                    AudioInput(f, name, mime)
                }
                inputs[forTab] = input
            } catch (e: Exception) {
                toast("تعذّر قراءة الملف")
            }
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
