package com.sawti.studio.wa

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.content.FileProvider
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
import kotlinx.coroutines.sync.withLock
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
    val log: List<String> = emptyList(),
    /** Length shown in the notification, e.g. "(0:05)" -> 5. */
    val expectedSecs: Int? = null,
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
        installCrashLogger()
        loadKb()
        loadItems()
        scope.launch {
            _items.collect { list ->
                val snapshot = list
                kotlinx.coroutines.delay(300)
                if (_items.value === snapshot) withContext(Dispatchers.IO) { saveItems(snapshot) }
            }
        }
    }

    // ---------------- persistence (survives the phone killing the app) ----------------
    private val itemsFile get() = File(app.filesDir, "wa_items.json")

    private fun saveItems(list: List<WaItem>) {
        try {
            val arr = org.json.JSONArray()
            list.take(30).forEach { it ->
                arr.put(org.json.JSONObject().apply {
                    put("id", it.id); put("pkg", it.pkg); put("sender", it.sender)
                    put("jid", it.jid ?: ""); put("time", it.time); put("status", it.status)
                    put("error", it.error ?: ""); put("voice", it.voiceFile?.absolutePath ?: "")
                    put("transcript", it.transcript); put("reply", it.reply)
                    put("replyFile", it.replyFile?.absolutePath ?: ""); put("sent", it.sent)
                    put("log", org.json.JSONArray(it.log.takeLast(40)))
                    put("secs", it.expectedSecs ?: -1)
                })
            }
            val tmp = File(itemsFile.path + ".tmp")
            tmp.writeText(arr.toString())
            tmp.renameTo(itemsFile)
        } catch (_: Exception) { }
    }

    private fun loadItems() {
        try {
            if (!itemsFile.exists()) return
            val arr = org.json.JSONArray(itemsFile.readText())
            val busy = setOf("waiting_file", "transcribing", "thinking", "speaking")
            val out = ArrayList<WaItem>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                fun f(k: String) = o.optString(k).takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.exists() }
                val logs = o.optJSONArray("log")
                var item = WaItem(
                    id = o.getLong("id"), pkg = o.optString("pkg", PKG_BUSINESS), sender = o.optString("sender"),
                    jid = o.optString("jid").ifBlank { null }, time = o.optLong("time"),
                    status = o.optString("status", "error"), error = o.optString("error").ifBlank { null },
                    voiceFile = f("voice"), transcript = o.optString("transcript"), reply = o.optString("reply"),
                    replyFile = f("replyFile"), sent = o.optBoolean("sent"),
                    log = if (logs == null) emptyList() else List(logs.length()) { logs.optString(it) },
                    expectedSecs = o.optInt("secs", -1).takeIf { it >= 0 },
                )
                if (item.status in busy) item = item.copy(status = "error", error = "انقطع التجهيز لأن الجوال أغلق التطبيق — اضغط «رد مختلف»")
                if (item.status == "ready" && item.reply.isNotBlank() && item.replyFile == null && replyMode != "text")
                    item = item.copy(error = "ملف الرد الصوتي انحذف — اضغط «رد مختلف»")
                out += item
            }
            _items.value = out
        } catch (_: Exception) { }
    }

    // ---------------- notification listener health ----------------
    @Volatile var listenerConnected = false
    private var lastRebindAt = 0L
    private var rebindTries = 0

    /** Called every few seconds by the bubble: if Android dropped the listener, ask it to bind again. */
    fun ensureListener() {
        if (!::app.isInitialized || listenerConnected) { rebindTries = 0; return }
        val now = System.currentTimeMillis()
        if (now - lastRebindAt < 20_000) return
        lastRebindAt = now
        val cn = android.content.ComponentName(app, WaNotificationListener::class.java)
        val granted = (android.provider.Settings.Secure.getString(app.contentResolver, "enabled_notification_listeners") ?: "")
            .split(':').any { it.equals(cn.flattenToString(), ignoreCase = true) }
        if (!granted) return
        rebindTries++
        try {
            if (rebindTries % 3 == 0) {
                // Stronger nudge: toggle the component so the system rebinds it.
                val pm = app.packageManager
                pm.setComponentEnabledSetting(cn, android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED, android.content.pm.PackageManager.DONT_KILL_APP)
                pm.setComponentEnabledSetting(cn, android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED, android.content.pm.PackageManager.DONT_KILL_APP)
            }
            android.service.notification.NotificationListenerService.requestRebind(cn)
        } catch (_: Exception) { }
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
        set(v) { prefs.edit().putString("wa_folder_${watchPackage}", v).apply(); cachedVoiceDir = null }
    /** "voice", "text" or "both". */
    var replyMode: String
        get() = prefs.getString("wa_mode", "voice")!!
        set(v) { prefs.edit().putString("wa_mode", v).apply() }
    var autoSend: Boolean
        get() = prefs.getBoolean("wa_autosend", false)
        set(v) { prefs.edit().putBoolean("wa_autosend", v).apply() }

    /** Voice notes shorter than this (seconds) are ignored. 0 = answer everything. */
    var minSecs: Int
        get() = prefs.getInt("wa_min_secs", 2)
        set(v) { prefs.edit().putInt("wa_min_secs", v).apply() }

    /** "all", "only" (just the listed numbers) or "except" (everyone but the listed numbers). */
    var replyScope: String
        get() = prefs.getString("wa_scope", "all")!!
        set(v) { prefs.edit().putString("wa_scope", v).apply() }

    /** Listed numbers for the scope, as digits ("9665…"), with a display name. */
    fun scopeList(): List<Pair<String, String>> = try {
        val a = org.json.JSONArray(prefs.getString("wa_scope_list", "[]"))
        val lids = knownChats().map { it.second }.filter { it.endsWith("@lid") }.map { it.substringBefore('@') }.toSet()
        (0 until a.length()).map {
            a.getJSONObject(it).let { o ->
                val n = o.getString("n")
                // Older entries saved a hidden id as if it were a phone number: fix the label.
                (if (n in lids) "lid:$n" else n) to o.optString("name")
            }
        }
    } catch (_: Exception) { emptyList() }

    private fun saveScopeList(list: List<Pair<String, String>>) {
        val a = org.json.JSONArray()
        list.forEach { (n, name) -> a.put(org.json.JSONObject().put("n", n).put("name", name)) }
        prefs.edit().putString("wa_scope_list", a.toString()).apply()
    }

    fun addToScope(number: String, name: String) {
        val n = (if (number.startsWith("lid:")) number else normalizeNumber(number)) ?: return
        saveScopeList(scopeList().filterNot { it.first == n } + (n to name))
    }

    fun removeFromScope(number: String) = saveScopeList(scopeList().filterNot { it.first == number })

    /**
     * Number typed by hand: must carry the country code (+62…, 0062…, 62…),
     * except Saudi mobiles written locally (05…). Returns digits or null.
     */
    fun manualNumber(raw: String): String? {
        val t = raw.trim().replace(" ", "").replace("-", "")
        val d = t.filter { it.isDigit() }
        return when {
            t.startsWith("+") -> d.takeIf { it.length >= 8 }
            d.startsWith("00") -> d.drop(2).takeIf { it.length >= 8 }
            d.startsWith("05") && d.length == 10 -> "966" + d.drop(1)
            d.startsWith("0") -> null          // local format of another country: ambiguous
            else -> d.takeIf { it.length >= 10 }
        }
    }

    /** 05xxxxxxxx / +966… / 00966… / jid -> 9665xxxxxxxx. */
    fun normalizeNumber(raw: String): String? {
        var d = raw.substringBefore('@').filter { it.isDigit() }
        if (d.startsWith("00")) d = d.drop(2)
        if (d.startsWith("05") && d.length == 10) d = "966" + d.drop(1)
        if (d.startsWith("5") && d.length == 9) d = "966$d"
        return d.takeIf { it.length >= 8 }
    }

    /** People who messaged before (learnt from notifications): name to number. */
    fun knownContacts(): List<Pair<String, String>> =
        knownChats().mapNotNull { (name, jid) -> idKey(jid)?.let { name to it } }

    /** Every person (not group) seen in notifications: name to raw jid. */
    fun knownChats(): List<Pair<String, String>> =
        prefs.all.entries.filter { it.key.startsWith("wa_jid_") && (it.value as? String)?.contains("@") == true && !isGroup(it.value as String) }
            .map { e -> e.key.removePrefix("wa_jid_") to (e.value as String) }
            .sortedBy { it.first }

    fun isGroup(jid: String?) = jid?.endsWith("@g.us") == true

    /** Phone digits for normal chats, "lid:<digits>" for WhatsApp's hidden ids (never treated as a phone). */
    fun idKey(jid: String?): String? = when {
        jid == null -> null
        jid.endsWith("@lid") -> "lid:" + jid.substringBefore('@').filter { it.isDigit() }
        else -> normalizeNumber(jid)
    }

    /** Whether we should answer this chat at all (groups never). */
    private fun allowed(jid: String?, name: String?): Pair<Boolean, String> {
        if (isGroup(jid) || isGroup(jidFor(name))) return false to "قروب — يتم تجاهله"
        val n = idKey(jid) ?: idKey(jidFor(name))
        val cleanName = name?.substringBefore(" (")?.trim()?.removePrefix("~")?.trim()
        val listed = scopeList().any { (num, nm) ->
            (n != null && num == n) || (!cleanName.isNullOrBlank() && nm.isNotBlank() && nm.trim() == cleanName)
        }
        return when (replyScope) {
            "only" -> if (listed) true to "" else false to "ليس ضمن الأرقام المحددة"
            "except" -> if (listed) false to "رقم مستثنى" else true to ""
            else -> true to ""
        }
    }

    /** WhatsApp's own "Reply" action from the notification, per item (used to send text). */
    private val replyActions = HashMap<Long, android.app.Notification.Action>()
    private val readActions = HashMap<Long, android.app.Notification.Action>()

    /** Voice-note files already taken by an item (document ids), so nothing is answered twice. */
    private val claimed = java.util.Collections.synchronizedSet(HashSet<String>())

    // ---------------- contacts: name -> jid (learnt from notifications) ----------------
    fun rememberContact(name: String, jid: String?) {
        if (!::app.isInitialized || jid.isNullOrBlank() || name.isBlank()) return
        val key = "wa_jid_" + name.trim()
        if (prefs.getString(key, null) != jid) prefs.edit().putString(key, jid).apply()
    }

    private fun jidFor(name: String?): String? =
        name?.let { prefs.getString("wa_jid_" + it.trim(), null) }

    val voiceId: String? get() = prefs.getString("wa_voice", null) ?: prefs.getString("voice_id", null)
    fun setVoice(id: String) { prefs.edit().putString("wa_voice", id).apply() }

    // Voice settings for the spoken reply.
    var ttsModel: String
        get() = prefs.getString("wa_model", "eleven_v4_turbo")!!
        set(v) { prefs.edit().putString("wa_model", v).apply() }
    var ttsStability: Float
        get() = prefs.getFloat("wa_stab", 0.5f)
        set(v) { prefs.edit().putFloat("wa_stab", v).apply() }
    var ttsSimilarity: Float
        get() = prefs.getFloat("wa_sim", 0.75f)
        set(v) { prefs.edit().putFloat("wa_sim", v).apply() }
    var ttsStyle: Float
        get() = prefs.getFloat("wa_style", 0f)
        set(v) { prefs.edit().putFloat("wa_style", v).apply() }
    var ttsSpeed: Float
        get() = prefs.getFloat("wa_speed", 1f)
        set(v) { prefs.edit().putFloat("wa_speed", v).apply() }
    var dialect: String
        get() = prefs.getString("wa_dialect", "natural")!!
        set(v) { prefs.edit().putString("wa_dialect", v).apply() }

    private suspend fun speak(voice: String, text: String, out: File, format: String) =
        api.textToSpeech(voice, text, ttsModel, ttsStability, ttsSimilarity, ttsStyle, ttsSpeed, out, outputFormat = format)

    /** Reads a short sample with the current voice settings; returns the file to play. */
    suspend fun testVoice(sample: String): File {
        val vId = voiceId ?: throw ApiException("اختر صوت الرد أولاً")
        val f = File(File(app.cacheDir, "wa").apply { mkdirs() }, "test_${System.currentTimeMillis()}.mp3")
        speak(vId, sample, f, "mp3_44100_128")
        return f
    }

    fun pendingCount(): Int = _items.value.count { !it.sent && it.status != "dismissed" && it.status != "ignored" }

    /** "Add to my list and answer": for an ignored card. */
    fun allowAndAnswer(id: Long) {
        val item = get(id) ?: return
        val n = idKey(item.jid)
        val name = item.sender.substringBefore(" (").trim()
        if (replyScope == "except") {
            scopeList().filter { (num, nm) -> num == n || nm == name }.forEach { removeFromScope(it.first) }
        } else if (replyScope == "only") {
            saveScopeList(scopeList().filterNot { it.first == n } + ((n ?: "-") to name))
        }
        update(id) { it.copy(status = "waiting_file", error = null) }
        log(id, "أُضيف للقائمة («$name») — جاري الرد")
        process(id, "file")
    }

    /** For a card whose chat is unknown: pick the person to answer. */
    fun setRecipient(id: Long, name: String, jid: String) {
        update(id) { it.copy(sender = name, jid = jid, error = null) }
        log(id, "تم اختيار المحادثة: $name ($jid)")
        if (autoSend && get(id)?.status == "ready") autoSendItem(id)
    }

    // ---------------- intake ----------------

    /** Called by the notification listener for each WhatsApp voice-note notification. */
    fun onVoiceNotification(
        pkg: String, key: String, sender: String, jid: String?, postTime: Long,
        replyAction: android.app.Notification.Action? = null,
        readAction: android.app.Notification.Action? = null,
        expectedSecs: Int? = null,
    ) {
        if (!::app.isInitialized || !enabled) return
        if (pkg != watchPackage) return
        val dedupe = "$key|$postTime"
        if (!seen.add(dedupe)) return
        val (ok, why) = allowed(jid, sender)
        if (!ok && isGroup(jid)) return
        val short = expectedSecs != null && minSecs > 0 && expectedSecs < minSecs
        if (!ok || short) {
            val reason = if (!ok) why else "أقصر من $minSecs ث"
            val ignored = WaItem(
                System.nanoTime(), pkg, sender, jid, postTime, "ignored",
                error = "تم تجاهله: $reason",
                expectedSecs = expectedSecs,
                log = listOf(
                    "${clock.format(java.util.Date())}  وصل إشعار فويس من «$sender»",
                    "المعرّف في الإشعار: ${jid ?: "لا يوجد"}",
                    "المعرّف: ${idKey(jid) ?: "—"}${if (jid?.endsWith("@lid") == true) " (معرّف داخلي من واتساب وليس رقم الجوال)" else ""}",
                    "قائمتك: ${scopeList().joinToString("، ") { (n, nm) -> if (nm.isBlank()) n else "$nm $n" }.ifBlank { "فارغة" }}",
                ),
            )
            if (replyAction != null) replyActions[ignored.id] = replyAction
            if (readAction != null) readActions[ignored.id] = readAction
            _items.value = listOf(ignored) + _items.value.take(29)
            return
        }
        val item = WaItem(
            System.nanoTime(), pkg, sender, jid, postTime, "waiting_file",
            expectedSecs = expectedSecs,
            log = listOf(
                "${clock.format(java.util.Date())}  وصل إشعار فويس من «$sender»",
                "رقم المحادثة: ${jid ?: "غير موجود في الإشعار"} · زر الرد في الإشعار: ${if (replyAction != null) "موجود" else "غير موجود"}",
            ),
        )
        if (replyAction != null) replyActions[item.id] = replyAction
        if (readAction != null) readActions[item.id] = readAction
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

    private val clock = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)

    /** Step-by-step trace shown in the panel ("التفاصيل"). */
    fun log(id: Long, msg: String) = update(id) { it.copy(log = it.log + "${clock.format(java.util.Date())}  $msg") }

    // ---------------- crash capture ----------------
    private fun installCrashLogger() {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val sw = java.io.StringWriter()
                e.printStackTrace(java.io.PrintWriter(sw))
                File(app.filesDir, "last_crash.txt").writeText(
                    java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date()) +
                        "\n" + sw.toString().take(4000)
                )
            } catch (_: Throwable) { }
            prev?.uncaughtException(t, e)
        }
    }

    fun lastCrash(): String? = try {
        File(app.filesDir, "last_crash.txt").takeIf { it.exists() }?.readText()
    } catch (_: Exception) { null }

    fun clearCrash() { File(app.filesDir, "last_crash.txt").delete() }

    fun dismiss(id: Long) {
        replyActions.remove(id)
        readActions.remove(id)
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
                    val f = findVoiceFile(item.time, item.expectedSecs) ?: run {
                        update(id) { it.copy(status = "no_file", error = "لم أجد الفويس في مجلد واتساب. افتح المحادثة ليتنزل، ثم اضغط «أعد المحاولة».") }
                        return@launch
                    }
                    update(id) { it.copy(voiceFile = f) }
                    log(id, "وجدت ملف الفويس (${f.length() / 1024} KB، ${audioSecs(f)?.let { "%.1f ث".format(java.util.Locale.US, it) } ?: "مدة غير معروفة"}${item.expectedSecs?.let { " · المتوقع $it ث" } ?: ""})")
                    item = get(id) ?: return@launch
                }
                if (fromStep == "file" || fromStep == "stt") {
                    update(id) { it.copy(status = "transcribing", error = null) }
                    val vf = item.voiceFile ?: return@launch
                    val text = api.speechToText(AudioInput(vf, vf.name, "audio/ogg")).first
                    update(id) { it.copy(transcript = text) }
                    log(id, "التفريغ: $text")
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
                    log(id, "الرد المكتوب جاهز")
                }
                if (replyMode == "text") {
                    update(id) { it.copy(status = "ready", error = null) }
                    log(id, "نوع الرد: نص · الإرسال التلقائي: ${if (autoSend) "مفعّل" else "مطفأ (اضغط أرسل)"}")
                    if (autoSend) autoSendItem(id)
                    return@launch
                }
                update(id) { it.copy(status = "speaking", error = null) }
                val vId = voiceId ?: throw ApiException("اختر صوت الرد من إعدادات الفقاعة")
                val waDir = File(app.cacheDir, "wa").apply { mkdirs() }
                val stamp = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date())
                var out = File(waDir, "PTT-$stamp-SW${System.currentTimeMillis() % 100000}.opus")
                try {
                    // Same format WhatsApp uses for its own voice notes (Ogg/Opus).
                    speak(vId, get(id)?.reply.orEmpty(), out, "opus_48000_64")
                    log(id, "الرد بصيغة الفويس (opus)")
                } catch (e: ApiException) {
                    out.delete()
                    out = File(waDir, "reply_${System.currentTimeMillis()}.mp3")
                    log(id, "صيغة opus غير متاحة (${e.message}) — استخدمت mp3")
                    speak(vId, get(id)?.reply.orEmpty(), out, "mp3_44100_128")
                }
                update(id) { it.copy(replyFile = out, status = "ready") }
                log(id, "الرد الصوتي جاهز · نوع الرد: $replyMode · الإرسال التلقائي: ${if (autoSend) "مفعّل" else "مطفأ (اضغط أرسل)"}")
                if (autoSend) autoSendItem(id)
            } catch (e: ApiException) {
                update(id) { it.copy(status = "error", error = e.message) }
                log(id, "خطأ: ${e.message}")
            } catch (e: Exception) {
                update(id) { it.copy(status = "error", error = e.message ?: "خطأ غير متوقع") }
                log(id, "خطأ: ${e.javaClass.simpleName} ${e.message ?: ""}")
            }
        }
    }

    private fun agentPrompt(): String = buildString {
        append("أنت ترد نيابةً عن صاحب الحساب على رسائل واتساب الصوتية التي تصله من العملاء والناس.\n")
        append("أسلوب الرد: ").append(replyStyle.ifBlank { "ودود ومختصر باللهجة السعودية" }).append(".\n")
        com.sawti.studio.data.DIALECTS.firstOrNull { it.key == dialect && it.key != "natural" }?.let {
            append("اللهجة: اكتب كل ردودك بلهجة ").append(it.label).append(". ").append(it.guide).append("\n")
        }
        if (businessInfo.isNotBlank()) append("معلومات النشاط التي تعتمد عليها في الإجابة:\n").append(businessInfo).append("\n")
        if (kbDocs.value.isNotEmpty()) {
            append("لديك قاعدة معرفة مرفقة (ملفات وروابط ونصوص عن النشاط والمنتجات). ابحث فيها أولاً واعتمد عليها في كل معلومة. ")
            append("إذا لم تجد الجواب فيها ولا في معلومات النشاط فلا تخمّن: قل باختصار إنك ستتأكد وترجع له.\n")
        }
        append("قواعد مهمة: الرد سيتحول إلى رسالة صوتية، فاكتب جملاً قصيرة طبيعية (من جملة إلى ثلاث جمل)، ")
        append("بدون إيموجي أو رموز أو روابط أو تنسيق. إذا لم تعرف المعلومة قل إنك ستتأكد وترجع له. ")
        append("لا تخترع أسعاراً أو وعوداً غير موجودة في المعلومات.")
    }

    // ---------------- knowledge base ----------------

    private val _kbDocs = MutableStateFlow<List<ElevenApi.KbDoc>>(emptyList())
    val kbDocs: StateFlow<List<ElevenApi.KbDoc>> = _kbDocs.asStateFlow()
    private val _kbBusy = MutableStateFlow<String?>(null)
    val kbBusy: StateFlow<String?> = _kbBusy.asStateFlow()

    private fun loadKb() {
        _kbDocs.value = try {
            val a = org.json.JSONArray(prefs.getString("wa_kb", "[]"))
            (0 until a.length()).map { a.getJSONObject(it).let { o -> ElevenApi.KbDoc(o.getString("id"), o.getString("name"), o.getString("type")) } }
        } catch (_: Exception) { emptyList() }
    }

    private fun saveKb(list: List<ElevenApi.KbDoc>) {
        val a = org.json.JSONArray()
        list.forEach { a.put(org.json.JSONObject().put("id", it.id).put("name", it.name).put("type", it.type)) }
        prefs.edit().putString("wa_kb", a.toString()).apply()
        _kbDocs.value = list
    }

    /** Pushes the current prompt + knowledge to the WhatsApp agent right away (if it exists). */
    private suspend fun syncAgent() {
        val id = prefs.getString("wa_agent_id", null) ?: return
        val kb = _kbDocs.value
        val prompt = agentPrompt()
        api.updateTextAgent(id, prompt, kb)
        prefs.edit().putString("wa_agent_sig", (prompt + "|" + kb.joinToString(",") { it.id }).hashCode().toString()).apply()
    }

    fun kbRun(label: String, onError: (String) -> Unit, block: suspend () -> Unit) {
        if (_kbBusy.value != null) return
        _kbBusy.value = label
        scope.launch {
            try { block(); syncAgent() }
            catch (e: ApiException) { onError(e.message ?: "حدث خطأ") }
            catch (e: Exception) { onError(e.message ?: "حدث خطأ") }
            finally { _kbBusy.value = null }
        }
    }

    fun kbAddFile(uri: Uri, onError: (String) -> Unit) = kbRun("جاري رفع الملف…", onError) {
        val (file, name, mime) = withContext(Dispatchers.IO) {
            val cr = app.contentResolver
            var name = "ملف"
            cr.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) name = c.getString(0) ?: name
            }
            val mime = cr.getType(uri) ?: "application/octet-stream"
            val f = File(app.cacheDir, "kb_" + System.currentTimeMillis() + "_" + name.replace(Regex("[^A-Za-z0-9._-]"), "_"))
            cr.openInputStream(uri)?.use { i -> f.outputStream().use { i.copyTo(it) } }
            Triple(f, name, mime)
        }
        val doc = try { api.kbAddFile(file, mime, name) } finally { file.delete() }
        saveKb(_kbDocs.value + doc)
    }

    fun kbAddUrl(url: String, onError: (String) -> Unit) = kbRun("جاري قراءة الرابط…", onError) {
        val u = url.trim().let { if (it.startsWith("http")) it else "https://$it" }
        val doc = api.kbAddUrl(u, Uri.parse(u).host ?: u)
        saveKb(_kbDocs.value + doc)
    }

    fun kbAddText(name: String, text: String, onError: (String) -> Unit) = kbRun("جاري الحفظ…", onError) {
        val doc = api.kbAddText(text.trim(), name.trim().ifBlank { "نص " + (_kbDocs.value.size + 1) })
        saveKb(_kbDocs.value + doc)
    }

    fun kbRemove(id: String, onError: (String) -> Unit) = kbRun("جاري الحذف…", onError) {
        saveKb(_kbDocs.value.filterNot { it.id == id })
        syncAgent()          // detach first, then delete the document
        api.kbDelete(id)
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

    /** One row of a SAF directory listing (a single query returns all of these at once). */
    private data class Doc(val id: String, val name: String, val isDir: Boolean, val modified: Long, val size: Long)

    private val PROJ = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        DocumentsContract.Document.COLUMN_SIZE,
    )

    private fun children(tree: Uri, docId: String): List<Doc> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
        val out = ArrayList<Doc>()
        app.contentResolver.query(uri, PROJ, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                out.add(
                    Doc(
                        c.getString(0),
                        c.getString(1) ?: "",
                        c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR,
                        if (c.isNull(3)) 0L else c.getLong(3),
                        if (c.isNull(4)) 0L else c.getLong(4),
                    )
                )
            }
        }
        return out
    }

    /** Cached document id of the voice-notes directory, per tree. */
    private var cachedVoiceDir: Pair<String, String>? = null

    private fun voiceDirId(tree: Uri): String? {
        cachedVoiceDir?.let { (t, id) -> if (t == tree.toString()) return id }
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        if (rootId.substringAfterLast('/').contains("Voice Notes")) return rootId.also { cachedVoiceDir = tree.toString() to it }
        for (path in VOICE_DIRS) {
            var id: String? = rootId
            for (part in path) {
                id = id?.let { cur -> children(tree, cur).firstOrNull { it.isDir && it.name == part }?.id }
                if (id == null) break
            }
            if (id != null) { cachedVoiceDir = tree.toString() to id; return id }
        }
        return null
    }

    /** Voice-note duration in seconds, or null if the system can't read it. */
    private fun audioSecs(f: File): Double? = try {
        val r = android.media.MediaMetadataRetriever()
        try {
            r.setDataSource(f.absolutePath)
            r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let { it / 1000.0 }
        } finally { r.release() }
    } catch (_: Exception) { null }

    /** Only one item picks a file at a time, so two people never get the same voice note. */
    private val pickLock = kotlinx.coroutines.sync.Mutex()

    /**
     * Finds the voice note that belongs to a notification: the unclaimed file closest in time
     * to the notification whose length matches the length WhatsApp showed. Polls up to ~45 s.
     */
    private suspend fun findVoiceFile(notifTime: Long, expectedSecs: Int?): File? = withContext(Dispatchers.IO) {
        val treeStr = folderUri ?: throw ApiException("حدد مجلد واتساب من إعدادات الفقاعة أولاً")
        val tree = Uri.parse(treeStr)
        val dirId = voiceDirId(tree)
            ?: throw ApiException("المجلد المختار لا يحتوي فويسات واتساب. اختر مجلد Android/media/$watchPackage")
        val deadline = System.currentTimeMillis() + 45_000
        var result: File? = null
        var searching = true
        while (searching) {
            val found = pickLock.withLock {
                val top = children(tree, dirId)
                val weeks = top.filter { it.isDir && it.name.firstOrNull()?.isDigit() == true }
                    .sortedByDescending { it.name }.take(2)
                val files = weeks.flatMap { children(tree, it.id) } + top.filter { !it.isDir }
                val audio = files.filter { d ->
                    !d.isDir && d.size > 0 && d.id !in claimed &&
                        (d.name.endsWith(".opus") || d.name.endsWith(".ogg") || d.name.endsWith(".m4a"))
                }
                val candidates = if (notifTime == 0L) audio.sortedByDescending { it.modified }.take(1)
                else audio.filter { it.modified in (notifTime - 90_000)..(notifTime + 60_000) }
                    .sortedBy { kotlin.math.abs(it.modified - notifTime) }
                var picked: File? = null
                for (c in candidates) {
                    val out = File(File(app.cacheDir, "wa").apply { mkdirs() }, "in_${System.nanoTime()}.ogg")
                    try {
                        app.contentResolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, c.id))
                            ?.use { i -> out.outputStream().use { i.copyTo(it) } }
                    } catch (_: Exception) { }
                    if (out.length() == 0L) { out.delete(); continue }
                    val secs = if (expectedSecs != null) audioSecs(out) else null
                    if (expectedSecs != null && secs != null && kotlin.math.abs(secs - expectedSecs) > 1.6) {
                        out.delete()   // different length: belongs to someone else
                        continue
                    }
                    claimed.add(c.id)
                    picked = out
                    break
                }
                picked
            }
            if (found != null) { result = found; searching = false }
            else if (notifTime == 0L || System.currentTimeMillis() > deadline) searching = false
            else delay(3000)
        }
        result
    }

    // ---------------- folder watcher (chat open = no notification) ----------------

    private var watchSince = 0L

    /** Called every few seconds by the bubble service. */
    suspend fun pollFolder() = withContext(Dispatchers.IO) {
        if (!::app.isInitialized || !enabled) return@withContext
        val treeStr = folderUri ?: return@withContext
        val now = System.currentTimeMillis()
        if (watchSince == 0L) { watchSince = now; return@withContext }
        val chat = WaAutoSendService.openChat()
        if (chat == null || WaAutoSendService.currentPkg != watchPackage) {
            // Not inside a WhatsApp conversation: notifications handle it.
            watchSince = now - 10_000
            return@withContext
        }
        val tree = Uri.parse(treeStr)
        val dirId = try { voiceDirId(tree) } catch (_: Exception) { null } ?: return@withContext
        val week = children(tree, dirId).filter { it.isDir && it.name.firstOrNull()?.isDigit() == true }
            .maxByOrNull { it.name } ?: return@withContext
        val newFiles = children(tree, week.id).filter { d ->
            !d.isDir && d.size > 0 && d.id !in claimed && d.modified > watchSince &&
                (d.name.endsWith(".opus") || d.name.endsWith(".ogg"))
        }.sortedBy { it.modified }
        for (d in newFiles) {
            if (now - d.modified < 3000) continue // still being written; next round
            claimed.add(d.id)
            watchSince = maxOf(watchSince, d.modified)
            // Your own voice note (you were recording) -> skip.
            if (kotlin.math.abs(d.modified - WaAutoSendService.recordingAt) < 90_000 && WaAutoSendService.recordingAt > 0) continue
            val out = File(File(app.cacheDir, "wa").apply { mkdirs() }, "in_${System.currentTimeMillis()}.ogg")
            val ok = try {
                app.contentResolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, d.id))
                    ?.use { i -> out.outputStream().use { i.copyTo(it) } }
                out.length() > 0
            } catch (_: Exception) { false }
            if (!ok) continue
            if (!allowed(jidFor(chat), chat).first) { out.delete(); continue }
            val secs = audioSecs(out)
            if (secs != null && minSecs > 0 && secs < minSecs) { out.delete(); continue }
            withContext(Dispatchers.Main) {
                val item = WaItem(
                    System.nanoTime(), watchPackage, chat, jidFor(chat), d.modified, "transcribing",
                    voiceFile = out,
                    log = listOf(
                        "${clock.format(java.util.Date())}  فويس جديد والمحادثة مفتوحة («$chat»)",
                        "رقم المحادثة: ${jidFor(chat) ?: "غير معروف — سأحتاج إشعاراً سابقاً من هذا الشخص"}",
                    ),
                )
                _items.value = listOf(item) + _items.value.take(29)
                process(item.id, "stt")
            }
        }
    }

    fun initialFolderUri(pkg: String): Uri =
        DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Android/media/$pkg")

    // ---------------- send ----------------

    // ---------------- sending (manual + automatic) ----------------

    fun canSendTextDirectly(id: Long) = replyActions.containsKey(id)

    /** Sends [text] through WhatsApp's notification "Reply" action, without opening WhatsApp. */
    fun sendTextViaNotification(id: Long, text: String): Boolean {
        val action = replyActions[id] ?: return false
        val inputs = action.remoteInputs ?: return false
        return try {
            val intent = Intent()
            val results = android.os.Bundle()
            inputs.forEach { results.putCharSequence(it.resultKey, text) }
            android.app.RemoteInput.addResultsToIntent(inputs, intent, results)
            action.actionIntent.send(app, 0, intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    /** Text reply that opens WhatsApp (fallback when there is no notification action). */
    fun textIntent(item: WaItem): Intent {
        val i = Intent(Intent.ACTION_SEND).setType("text/plain").setPackage(item.pkg)
            .putExtra(Intent.EXTRA_TEXT, item.reply)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!item.jid.isNullOrBlank()) i.putExtra("jid", item.jid)
        return i
    }

    private val sendLock = kotlinx.coroutines.sync.Mutex()

    fun screenUsable(): Boolean {
        val pm = app.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        val km = app.getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
        return pm.isInteractive && !km.isKeyguardLocked
    }

    private fun autoSendItem(id: Long) {
        scope.launch {
            sendLock.lock()
            try {
                val item = get(id) ?: return@launch
                if (item.sent || item.status != "ready") return@launch
                if (isGroup(item.jid)) { log(id, "قروب — لن يُرسل شيء"); return@launch }
                if (item.jid.isNullOrBlank() && !canSendTextDirectly(id)) {
                    log(id, "لا أعرف رقم المحادثة — لن أرسل تلقائياً حتى لا يذهب لشخص خطأ. اضغط «أرسل» يدوياً.")
                    update(id) { it.copy(error = "رقم المحادثة غير معروف — أرسله يدوياً") }
                    return@launch
                }
                val mode = replyMode
                var textOk = mode == "voice"
                log(id, "بدء الإرسال التلقائي ($mode)")
                if (mode == "text" || mode == "both") {
                    textOk = sendTextViaNotification(id, item.reply)
                    log(id, if (textOk) "أُرسل النص عبر زر الرد في الإشعار" else "تعذّر إرسال النص عبر الإشعار")
                    if (!textOk && WaAutoSendService.isEnabled(app) && screenUsable() && !item.jid.isNullOrBlank()) {
                        log(id, "أرسل النص من داخل المحادثة…")
                        val d = WaAutoSendService.arm(playAfter = mode == "text")
                        try { app.startActivity(textIntent(item)) } catch (_: Exception) { }
                        textOk = kotlinx.coroutines.withTimeoutOrNull(13_000) { d.await() } ?: false
                        log(id, if (textOk) "أُرسل النص ✓" else "لم يُعثر على زر الإرسال للنص")
                        if (mode == "both") kotlinx.coroutines.delay(1500)
                    }
                    if (!textOk && mode == "text") {
                        update(id) { it.copy(error = "تعذّر الإرسال التلقائي للنص، أرسله يدوياً") }
                        return@launch
                    }
                }
                if (mode == "text") {
                    update(id) { it.copy(sent = true, status = "sent_auto", error = null) }
                    markRead(id)
                    markPlayed(id)
                    return@launch
                }

                // Voice part needs the screen unlocked and the accessibility helper.
                log(id, "خدمة الإرسال التلقائي: ${if (WaAutoSendService.isEnabled(app)) "مفعّلة" else "غير مفعّلة"} · متصلة: ${WaAutoSendService.instance != null}")
                if (!WaAutoSendService.isEnabled(app)) {
                    update(id) { it.copy(error = "فعّل «الإرسال التلقائي» من إمكانية الوصول ليُرسل الصوت تلقائياً") }
                    return@launch
                }
                if (!screenUsable()) {
                    log(id, "الجوال مقفول — بانتظار فتحه")
                    update(id) { it.copy(status = "queued") }
                    return@launch
                }
                if (item.jid.isNullOrBlank()) {
                    log(id, "لا أعرف رقم المحادثة — الصوت يحتاج إرسالاً يدوياً")
                    update(id) { it.copy(error = "رقم المحادثة غير معروف — أرسل الصوت يدوياً") }
                    return@launch
                }
                val intent = try {
                    sendIntent(get(id) ?: return@launch)
                } catch (e: Exception) {
                    log(id, "تعذّر تجهيز الملف للإرسال: ${e.message}")
                    update(id) { it.copy(error = "تعذّر تجهيز الملف للإرسال") }
                    null
                } ?: return@launch
                val done = WaAutoSendService.arm(playAfter = true)
                log(id, "فتح واتساب على ${if (get(id)?.jid != null) "المحادثة مباشرة" else "قائمة المحادثات (لا يوجد رقم)"}…")
                try { app.startActivity(intent) } catch (e: Exception) {
                    log(id, "فشل فتح واتساب: ${e.message}")
                    WaAutoSendService.disarm()
                    update(id) { it.copy(error = "تعذّر فتح واتساب: ${e.message}") }
                    return@launch
                }
                val ok = kotlinx.coroutines.withTimeoutOrNull(13_000) { done.await() } ?: false
                log(id, if (ok) "تم الضغط على زر الإرسال ✓" else "لم يُعثر على زر الإرسال خلال 13 ثانية (${WaAutoSendService.lastSeen})")
                if (ok) {
                    update(id) { it.copy(sent = true, status = "sent_auto", error = null) }
                    markRead(id)
                    markPlayed(id)
                }
                else {
                    WaAutoSendService.disarm()
                    update(id) { it.copy(status = "ready", error = "لم أجد زر الإرسال في واتساب، اضغط «أرسل» يدوياً") }
                }
                kotlinx.coroutines.delay(1500)
            } finally {
                sendLock.unlock()
            }
        }
    }

    /** Waits for the play pass that runs inside the same chat right after sending (no reopening by number). */
    private suspend fun markPlayed(id: Long) {
        val pass = WaAutoSendService.playResult()
        if (pass == null) {
            log(id, "تشغيل الفويس يحتاج فتح المحادثة — يتم فقط مع الرد الصوتي أو النص المرسل من داخل المحادثة")
            return
        }
        val played = kotlinx.coroutines.withTimeoutOrNull(9_000) { pass.await() } ?: 0
        log(id, if (played > 0) "تم تشغيل $played فويس داخل واتساب (المايك صار أزرق)" else "لم أجد فويسات للعميل لتشغيلها في المحادثة")
    }

    private fun markRead(id: Long) {
        val a = readActions[id] ?: return
        try {
            a.actionIntent.send()
            log(id, "تم تمييز المحادثة كمقروءة")
        } catch (_: Exception) { }
    }

    fun hasQueued(): Boolean = ::app.isInitialized && _items.value.any { it.status == "queued" && !it.sent }

    /**
     * Manual "send voice" from the panel. Returns an error message to show, or null when WhatsApp was opened.
     * When the accessibility helper is on and the chat is known, it also taps OK/Send by itself.
     */
    fun manualSend(id: Long, ctx: Context): String? {
        val item = get(id) ?: return "الرسالة لم تعد موجودة"
        val f = item.replyFile
        if (f == null || !f.exists()) return "ملف الرد الصوتي غير موجود — اضغط «رد مختلف» ليُجهَّز من جديد"
        val intent = try { sendIntent(item) } catch (e: Exception) { return "تعذّر تجهيز الملف للإرسال: ${e.message}" }
            ?: return "تعذّر تجهيز الملف للإرسال"
        val canTap = !item.jid.isNullOrBlank() && WaAutoSendService.isEnabled(app) && WaAutoSendService.instance != null
        val done = if (canTap) WaAutoSendService.arm(playAfter = true) else null
        try {
            ctx.startActivity(intent)
        } catch (e: android.content.ActivityNotFoundException) {
            WaAutoSendService.disarm()
            return "واتساب ${if (item.pkg == PKG_BUSINESS) "الأعمال" else ""} غير مثبّت على الجوال"
        } catch (e: Exception) {
            WaAutoSendService.disarm()
            return "تعذّر فتح واتساب: ${e.message}"
        }
        log(id, "إرسال يدوي — فُتح واتساب${if (canTap) " وسأضغط إرسال تلقائياً" else ""}")
        if (done == null) {
            update(id) { it.copy(sent = true, status = if (it.status == "queued") "ready" else it.status, error = null) }
            return null
        }
        scope.launch {
            val ok = kotlinx.coroutines.withTimeoutOrNull(13_000) { done.await() } ?: false
            log(id, if (ok) "تم الضغط على زر الإرسال ✓" else "لم يُعثر على زر الإرسال (${WaAutoSendService.lastSeen}) — اضغطه بنفسك")
            if (ok) {
                update(id) { it.copy(sent = true, status = "sent_auto", error = null) }
                markRead(id)
                markPlayed(id)
            } else {
                WaAutoSendService.disarm()
                update(id) { it.copy(status = if (it.status == "queued") "ready" else it.status) }
            }
        }
        return null
    }

    /** Called when the phone is unlocked: sends voice replies that were waiting. */
    fun flushQueued() {
        if (!::app.isInitialized || !autoSend) return
        _items.value.filter { it.status == "queued" && !it.sent }.reversed().forEach {
            update(it.id) { x -> x.copy(status = "ready") }
            autoSendItem(it.id)
        }
    }

    fun sendIntent(item: WaItem): Intent? {
        val f = item.replyFile ?: return null
        val uri = FileProvider.getUriForFile(app, app.packageName + ".files", f)
        val i = Intent(Intent.ACTION_SEND)
            .setType(if (f.extension == "opus" || f.extension == "ogg") "audio/ogg" else "audio/mpeg")
            .setPackage(item.pkg)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!item.jid.isNullOrBlank()) i.putExtra("jid", item.jid)
        return i
    }
}
