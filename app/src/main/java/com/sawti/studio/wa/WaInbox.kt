package com.sawti.studio.wa

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import com.sawti.studio.data.ApiException
import com.sawti.studio.data.AudioInput
import com.sawti.studio.data.ElevenApi
import com.sawti.studio.data.KeyStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** One incoming WhatsApp voice note and the reply prepared for it. */
data class WaItem(
    val id: Long,
    val pkg: String,
    val sender: String,
    val jid: String?,
    val time: Long,
    val status: String,          // waiting_file / transcribing / thinking / speaking / ready / error / no_file
    val error: String? = null,
    val voiceFile: File? = null,
    val transcript: String = "",
    val reply: String = "",
    val replyFile: File? = null,
    val sent: Boolean = false,
)

/**
 * Shared state between the notification listener, the floating bubble and the panel.
 * Holds the pipeline: find voice note -> speech-to-text -> agent reply -> text-to-speech.
 */
object WaInbox {
    const val PKG_BUSINESS = "com.whatsapp.w4b"
    const val PKG_WHATSAPP = "com.whatsapp"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _items = MutableStateFlow<List<WaItem>>(emptyList())
    val items: StateFlow<List<WaItem>> = _items.asStateFlow()

    private lateinit var app: Context
    private lateinit var api: ElevenApi
    private val seen = HashSet<String>()

    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        val keys = KeyStore(app)
        api = ElevenApi { keys.get() }
    }

    private val prefs get() = app.getSharedPreferences("sawti", Context.MODE_PRIVATE)

    // ---------------- settings ----------------
    var enabled: Boolean
        get() = prefs.getBoolean("wa_enabled", false)
        set(v) { prefs.edit().putBoolean("wa_enabled", v).apply() }
    var watchPackage: String
        get() = prefs.getString("wa_pkg", PKG_BUSINESS)!!
        set(v) { prefs.edit().putString("wa_pkg", v).apply() }
    var autoPrepare: Boolean
        get() = prefs.getBoolean("wa_auto", true)
        set(v) { prefs.edit().putBoolean("wa_auto", v).apply() }
    var businessInfo: String
        get() = prefs.getString("wa_info", "")!!
        set(v) { prefs.edit().putString("wa_info", v).apply() }
    var replyStyle: String
        get() = prefs.getString("wa_style", "ودود ومحترم باللهجة السعودية البيضاء، مختصر")!!
        set(v) { prefs.edit().putString("wa_style", v).apply() }
    var folderUri: String?
        get() = prefs.getString("wa_folder_${watchPackage}", null)
        set(v) { prefs.edit().putString("wa_folder_${watchPackage}", v).apply() }
    val voiceId: String? get() = prefs.getString("wa_voice", null) ?: prefs.getString("voice_id", null)
    fun setVoice(id: String) { prefs.edit().putString("wa_voice", id).apply() }

    fun pendingCount(): Int = _items.value.count { !it.sent && it.status != "dismissed" }

    // ---------------- intake ----------------

    /** Called by the notification listener for each WhatsApp voice-note notification. */
    fun onVoiceNotification(pkg: String, key: String, sender: String, jid: String?, postTime: Long) {
        if (!::app.isInitialized || !enabled) return
        if (pkg != watchPackage) return
        val dedupe = "$key|$postTime"
        if (!seen.add(dedupe)) return
        val item = WaItem(System.nanoTime(), pkg, sender, jid, postTime, "waiting_file")
        _items.value = listOf(item) + _items.value.take(29)
        process(item.id)
    }

    /** Manual: grab the newest voice note in the folder (no notification needed). */
    fun takeLatestManually() {
        val item = WaItem(System.nanoTime(), watchPackage, "آخر فويس", null, 0L, "waiting_file")
        _items.value = listOf(item) + _items.value
        process(item.id)
    }

    private fun update(id: Long, f: (WaItem) -> WaItem) {
        _items.value = _items.value.map { if (it.id == id) f(it) else it }
    }

    private fun get(id: Long) = _items.value.firstOrNull { it.id == id }

    fun dismiss(id: Long) {
        _items.value.firstOrNull { it.id == id }?.let { it.voiceFile?.delete(); it.replyFile?.delete() }
        _items.value = _items.value.filterNot { it.id == id }
    }

    fun markSent(id: Long) = update(id) { it.copy(sent = true) }

    fun editReply(id: Long, text: String) = update(id) { it.copy(reply = text, replyFile = null, status = if (it.status == "ready") "edited" else it.status) }

    // ---------------- pipeline ----------------

    fun process(id: Long, fromStep: String = "file") {
        scope.launch {
            try {
                var item = get(id) ?: return@launch
                if (fromStep == "file") {
                    update(id) { it.copy(status = "waiting_file", error = null) }
                    val f = findVoiceFile(item.time) ?: run {
                        update(id) { it.copy(status = "no_file", error = "لم أجد الفويس في مجلد واتساب. افتح المحادثة ليتنزل، ثم اضغط «أعد المحاولة».") }
                        return@launch
                    }
                    update(id) { it.copy(voiceFile = f) }
                    item = get(id) ?: return@launch
                }
                if (fromStep == "file" || fromStep == "stt") {
                    update(id) { it.copy(status = "transcribing", error = null) }
                    val vf = item.voiceFile ?: return@launch
                    val text = api.speechToText(AudioInput(vf, vf.name, "audio/ogg")).first
                    update(id) { it.copy(transcript = text) }
                    if (!autoPrepare && fromStep == "file") {
                        update(id) { it.copy(status = "transcribed") }
                        return@launch
                    }
                }
                if (fromStep != "tts") {
                    update(id) { it.copy(status = "thinking", error = null) }
                    val t = get(id)?.transcript.orEmpty()
                    if (t.isBlank()) throw ApiException("الفويس فاضي أو غير واضح")
                    val reply = TextAgent.ask(app, api, agentPrompt(), t)
                    update(id) { it.copy(reply = reply) }
                }
                update(id) { it.copy(status = "speaking", error = null) }
                val vId = voiceId ?: throw ApiException("اختر صوت الرد من إعدادات الفقاعة")
                val out = File(File(app.cacheDir, "wa").apply { mkdirs() }, "reply_${System.currentTimeMillis()}.mp3")
                api.textToSpeech(vId, get(id)?.reply.orEmpty(), "eleven_v4_turbo", 0.5f, 0.75f, 0f, 1f, out)
                update(id) { it.copy(replyFile = out, status = "ready") }
            } catch (e: ApiException) {
                update(id) { it.copy(status = "error", error = e.message) }
            } catch (e: Exception) {
                update(id) { it.copy(status = "error", error = e.message ?: "خطأ غير متوقع") }
            }
        }
    }

    private fun agentPrompt(): String = buildString {
        append("أنت ترد نيابةً عن صاحب الحساب على رسائل واتساب الصوتية التي تصله من العملاء والناس.\n")
        append("أسلوب الرد: ").append(replyStyle.ifBlank { "ودود ومختصر باللهجة السعودية" }).append(".\n")
        if (businessInfo.isNotBlank()) append("معلومات النشاط التي تعتمد عليها في الإجابة:\n").append(businessInfo).append("\n")
        append("قواعد مهمة: الرد سيتحول إلى رسالة صوتية، فاكتب جملاً قصيرة طبيعية (من جملة إلى ثلاث جمل)، ")
        append("بدون إيموجي أو رموز أو روابط أو تنسيق. إذا لم تعرف المعلومة قل إنك ستتأكد وترجع له. ")
        append("لا تخترع أسعاراً أو وعوداً غير موجودة في المعلومات.")
    }

    // ---------------- WhatsApp folder ----------------

    private val VOICE_DIRS = listOf(
        listOf("WhatsApp Business", "Media", "WhatsApp Business Voice Notes"),
        listOf("Media", "WhatsApp Business Voice Notes"),
        listOf("WhatsApp Business Voice Notes"),
        listOf("WhatsApp", "Media", "WhatsApp Voice Notes"),
        listOf("Media", "WhatsApp Voice Notes"),
        listOf("WhatsApp Voice Notes"),
    )

    private fun voiceDir(): DocumentFile? {
        val uri = folderUri ?: return null
        val root = DocumentFile.fromTreeUri(app, Uri.parse(uri)) ?: return null
        if (root.name?.contains("Voice Notes") == true) return root
        for (path in VOICE_DIRS) {
            var d: DocumentFile? = root
            for (part in path) d = d?.findFile(part)
            if (d != null && d.isDirectory) return d
        }
        return null
    }

    /** Polls for up to ~45 s for a voice note newer than the notification. */
    private suspend fun findVoiceFile(notifTime: Long): File? = withContext(Dispatchers.IO) {
        if (folderUri == null) throw ApiException("حدد مجلد واتساب من إعدادات الفقاعة أولاً")
        val deadline = System.currentTimeMillis() + 45_000
        var result: File? = null
        var keepGoing = true
        while (keepGoing) {
            val dir = voiceDir() ?: throw ApiException("المجلد المختار لا يحتوي فويسات واتساب. اختر مجلد Android/media/$watchPackage")
            val weeks = dir.listFiles().filter { it.isDirectory }.sortedByDescending { it.name ?: "" }.take(2)
            val candidates = (weeks.flatMap { it.listFiles().toList() } + dir.listFiles().filter { it.isFile })
                .filter { f ->
                    val n = f.name ?: ""
                    f.isFile && (n.endsWith(".opus") || n.endsWith(".ogg") || n.endsWith(".m4a")) && f.length() > 0
                }
                .sortedByDescending { it.lastModified() }
            val pick = if (notifTime == 0L) candidates.firstOrNull()
            else candidates.firstOrNull { it.lastModified() >= notifTime - 120_000 }
            if (pick != null) {
                val out = File(File(app.cacheDir, "wa").apply { mkdirs() }, "in_${System.currentTimeMillis()}.ogg")
                app.contentResolver.openInputStream(pick.uri)?.use { i -> out.outputStream().use { i.copyTo(it) } }
                if (out.length() > 0) { result = out; keepGoing = false }
            }
            if (keepGoing) {
                if (notifTime == 0L || System.currentTimeMillis() > deadline) keepGoing = false
                else delay(4000)
            }
        }
        result
    }

    fun initialFolderUri(pkg: String): Uri =
        DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Android/media/$pkg")

    // ---------------- send ----------------

    fun sendIntent(item: WaItem): Intent? {
        val f = item.replyFile ?: return null
        val uri = FileProvider.getUriForFile(app, app.packageName + ".files", f)
        val i = Intent(Intent.ACTION_SEND)
            .setType("audio/mpeg")
            .setPackage(item.pkg)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!item.jid.isNullOrBlank()) i.putExtra("jid", item.jid)
        return i
    }
}
