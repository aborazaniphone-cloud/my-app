package com.sawti.studio.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.sawti.studio.MainViewModel
import kotlinx.coroutines.launch
import com.sawti.studio.wa.BubbleActivity
import com.sawti.studio.wa.BubbleService
import com.sawti.studio.wa.WaInbox

@Composable
fun WaSetupTool(vm: MainViewModel) {
    val context = LocalContext.current
    WaInbox.init(context)

    // Re-check permissions whenever we come back from Settings.
    var tick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }

    var pkg by remember { mutableStateOf(WaInbox.watchPackage) }
    var enabled by remember { mutableStateOf(WaInbox.enabled) }
    val hasListener = remember(tick) { NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName) }
    val hasOverlay = remember(tick) { Settings.canDrawOverlays(context) }
    val noBatteryLimit = remember(tick) {
        (context.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager)
            .isIgnoringBatteryOptimizations(context.packageName)
    }
    var folder by remember(tick, pkg) { mutableStateOf(WaInbox.folderUri) }
    val hasNotifPerm = remember(tick) {
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }

    val treePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) { }
            WaInbox.folderUri = uri.toString()
            folder = uri.toString()
            val name = uri.lastPathSegment.orEmpty()
            if (!name.contains("com.whatsapp")) vm.toast("تأكد أنك اخترت مجلد Android/media/$pkg")
        }
    }
    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }

    SectionCard {
        Text(
            "عندما يصلك فويس على واتساب: يسمعه التطبيق، ويفهمه، ويكتب رداً بالذكاء الاصطناعي، ويحوّله لصوت. تضغط الفقاعة، تراجع الرد، ثم «أرسل» فيفتح واتساب على نفس المحادثة.",
            color = TextDim, fontSize = 13.sp, lineHeight = 20.sp,
        )
        Segmented(listOf("واتساب الأعمال", "واتساب"), if (pkg == WaInbox.PKG_BUSINESS) 0 else 1) {
            pkg = if (it == 0) WaInbox.PKG_BUSINESS else WaInbox.PKG_WHATSAPP
            WaInbox.watchPackage = pkg
            folder = WaInbox.folderUri
        }
    }
    Spacer(Modifier.height(12.dp))
    SectionCard {
        SectionTitle("خطوات التفعيل")
        Step(
            1, "إذن قراءة الإشعارات", hasListener,
            "إذا ظهر لك «إعداد مقيّد»: افتح معلومات التطبيق ← ⋮ ← «السماح بالإعدادات المقيّدة» ثم ارجع.",
        ) {
            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        if (!hasListener) {
            SmallOutlineButton("فتح معلومات التطبيق", color = TextDim) {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName))
                )
            }
        }
        Step(2, "إذن الظهور فوق التطبيقات (للفقاعة)", hasOverlay, null) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + context.packageName))
            )
        }
        Step(
            3, "مجلد فويسات واتساب", folder != null,
            "اختر مجلد Android ← media ← $pkg ثم «استخدام هذا المجلد».",
        ) {
            treePicker.launch(WaInbox.initialFolderUri(pkg))
        }
        if (Build.VERSION.SDK_INT >= 33) {
            Step(4, "إذن الإشعارات (لإظهار حالة الفقاعة)", hasNotifPerm, null) {
                notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        Step(
            6, "البطارية «بدون قيود» (حتى لا يُغلق الجوال التطبيق)", noBatteryLimit,
            "إذا ما ظهرت نافذة: معلومات التطبيق ← البطارية ← بدون قيود. وفي بعض الجوالات فعّل أيضاً «التشغيل التلقائي» لصوتي.",
        ) {
            try {
                context.startActivity(
                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + context.packageName))
                )
            } catch (_: Exception) {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName))
                )
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    SectionCard {
        SectionTitle("كيف يرد؟")
        var info by remember { mutableStateOf(WaInbox.businessInfo) }
        var style by remember { mutableStateOf(WaInbox.replyStyle) }
        OutlinedTextField(
            value = info, onValueChange = { info = it; WaInbox.businessInfo = it },
            label = { Text("معلومات نشاطك (الأسعار، الدوام، الشحن، الموقع…)") },
            minLines = 4, maxLines = 10, colors = fieldColors(), shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = style, onValueChange = { style = it; WaInbox.replyStyle = it },
            label = { Text("أسلوب الرد") }, singleLine = true,
            colors = fieldColors(), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth(),
        )
        Text("نوع الرد", color = TextDim, fontSize = 12.sp)
        var mode by remember { mutableStateOf(WaInbox.replyMode) }
        Segmented(listOf("🔊 صوت", "💬 نص", "🔊+💬 الاثنين"), when (mode) { "text" -> 1; "both" -> 2; else -> 0 }) {
            mode = when (it) { 1 -> "text"; 2 -> "both"; else -> "voice" }
            WaInbox.replyMode = mode
        }
        if (mode != "text") {
            WaVoicePicker(vm)
            WaVoiceSettings(vm)
        }
        WaDialectPicker()
        var minSecs by remember { mutableStateOf(WaInbox.minSecs.toFloat()) }
        LabeledSlider(
            "تجاهل الفويس الأقصر من", minSecs, 0f..5f,
            if (minSecs < 0.5f) "بدون" else "${minSecs.toInt()} ث", steps = 4,
            hint = "حتى لا يرد على فويس أُرسل بالغلط",
        ) { minSecs = it.toInt().toFloat(); WaInbox.minSecs = it.toInt() }
        var auto by remember { mutableStateOf(WaInbox.autoPrepare) }
        SwitchRow("جهّز الرد تلقائياً عند وصول الفويس", auto) { auto = it; WaInbox.autoPrepare = it }
        Text("كل رد يستهلك رصيداً بسيطاً: تفريغ + كتابة الرد + تحويله لصوت.", color = TextDim, fontSize = 11.sp)
    }
    Spacer(Modifier.height(12.dp))
    KnowledgeBaseCard(vm)
    Spacer(Modifier.height(12.dp))
    SectionCard {
        SectionTitle("على من يرد؟")
        Text("القروبات يتم تجاهلها دائماً.", color = TextDim, fontSize = 12.sp)
        var scope by remember { mutableStateOf(WaInbox.replyScope) }
        Segmented(listOf("الكل", "أرقام معينة فقط", "الكل ما عدا"), when (scope) { "only" -> 1; "except" -> 2; else -> 0 }) {
            scope = when (it) { 1 -> "only"; 2 -> "except"; else -> "all" }
            WaInbox.replyScope = scope
        }
        if (scope != "all") {
            var list by remember { mutableStateOf(WaInbox.scopeList()) }
            Text(
                if (scope == "only") "يرد فقط على هذه الأرقام:" else "لا يرد على هذه الأرقام:",
                color = TextMain, fontSize = 13.sp,
            )
            if (list.isEmpty()) Text("لا توجد أرقام بعد.", color = TextDim, fontSize = 12.sp)
            list.forEach { (n, name) ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Bg).padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        if (name.isNotBlank()) Text(name, color = TextMain, fontSize = 14.sp)
                        when {
                            n.startsWith("lid:") -> Text("معرّف واتساب (رقمه مخفي)", color = TextDim, fontSize = 12.sp)
                            n.firstOrNull()?.isDigit() == true -> Text("+$n", color = TextDim, fontSize = 12.sp)
                        }
                    }
                    androidx.compose.material3.IconButton(onClick = { WaInbox.removeFromScope(n); list = WaInbox.scopeList() }) {
                        Icon(androidx.compose.material.icons.Icons.Rounded.Close, contentDescription = "حذف", tint = TextDim)
                    }
                }
            }
            // add from people who messaged before
            var open by remember { mutableStateOf(false) }
            val known = remember(tick, list) { WaInbox.knownContacts().filter { k -> list.none { it.first == k.second } } }
            Box {
                SmallOutlineButton("أضف من المحادثات السابقة (${known.size})", color = Gold) { open = true }
                DropdownMenu(open, { open = false }, containerColor = CardBg2, modifier = Modifier.heightIn(max = 360.dp)) {
                    if (known.isEmpty()) DropdownMenuItem(text = { Text("لا يوجد — تظهر هنا الأسماء بعد وصول رسائل منها", color = TextDim) }, onClick = { open = false })
                    known.forEach { (name, n) ->
                        DropdownMenuItem(
                            text = { Text(if (n.startsWith("lid:")) name else "$name  ·  +$n", color = TextMain) },
                            onClick = { WaInbox.addToScope(n, name); list = WaInbox.scopeList(); open = false },
                        )
                    }
                }
            }
            var manual by remember { mutableStateOf("") }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = manual, onValueChange = { manual = it },
                    label = { Text("أو اكتب الرقم مع رمز الدولة (+62…)") }, singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Phone),
                    colors = fieldColors(), shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.size(8.dp))
                SmallOutlineButton("أضف", color = Gold) {
                    val n = WaInbox.manualNumber(manual)
                    if (n == null) vm.toast("اكتب الرقم مع رمز الدولة، مثل +62812… أو +9665…")
                    else { WaInbox.addToScope("+$n", ""); list = WaInbox.scopeList(); manual = "" }
                }
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    SectionCard {
        SectionTitle("الرد التلقائي")
        var autoSend by remember { mutableStateOf(WaInbox.autoSend) }
        SwitchRow("يرسل الرد بنفسه بدون ما أضغط", autoSend) {
            autoSend = it
            WaInbox.autoSend = it
            if (it) WaInbox.autoPrepare = true
        }
        if (autoSend) {
            val a11y = remember(tick) { com.sawti.studio.wa.WaAutoSendService.isEnabled(context) }
            Text(
                "• الرد النصي يُرسل تلقائياً حتى والجوال مقفول.\n• الرد الصوتي يحتاج تفعيل «صوتي — الإرسال التلقائي» من إمكانية الوصول، ويُرسل والشاشة مفتوحة. لو كان الجوال مقفولاً يُرسل أول ما تفتحه.",
                color = TextDim, fontSize = 12.sp, lineHeight = 18.sp,
            )
            Step(5, "تفعيل الإرسال التلقائي (إمكانية الوصول)", a11y,
                "الإعدادات ← إمكانية الوصول ← التطبيقات المثبّتة ← صوتي — الإرسال التلقائي ← تشغيل. إذا كان مقفلاً: معلومات التطبيق ← ⋮ ← السماح بالإعدادات المقيّدة.") {
                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    SectionCard {
        val ready = hasListener && hasOverlay && folder != null
        if (!enabled) {
            GoldButton("شغّل الفقاعة", "…", busy = false, enabled = ready) {
                WaInbox.enabled = true
                enabled = true
                BubbleService.start(context)
                vm.toast("الفقاعة شغّالة ✓ — ستظهر فوق التطبيقات")
            }
            if (!ready) Text("أكمل الخطوات أعلاه أولاً.", color = TextDim, fontSize = 12.sp)
        } else {
            GoldButton("افتح لوحة الردود", "…", busy = false) {
                context.startActivity(Intent(context, BubbleActivity::class.java))
            }
            SmallOutlineButton("إيقاف الفقاعة", color = Danger) {
                WaInbox.enabled = false
                enabled = false
                BubbleService.stop(context)
            }
        }
    }
}

@Composable
private fun Step(n: Int, title: String, done: Boolean, hint: String?, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (done) Success.copy(alpha = 0.08f) else Bg)
            .border(1.dp, if (done) Success.copy(alpha = 0.5f) else Border, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(28.dp).clip(CircleShape).background(if (done) Success else Purple.copy(alpha = 0.3f)),
                contentAlignment = Alignment.Center,
            ) { Text(if (done) "✓" else n.toString(), color = if (done) OnGold else TextMain, fontWeight = FontWeight.Bold) }
            Text(title, color = TextMain, fontSize = 14.sp, modifier = Modifier.padding(start = 10.dp).weight(1f))
            Text(if (done) "تم" else "اضغط", color = if (done) Success else Gold, fontSize = 13.sp)
        }
        if (!done && hint != null) Text(hint, color = TextDim, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun WaVoicePicker(vm: MainViewModel) {
    var open by remember { mutableStateOf(false) }
    var current by remember { mutableStateOf(WaInbox.voiceId) }
    val v = vm.voices.firstOrNull { it.id == current }
    Column {
        Text("صوت الرد", color = TextDim, fontSize = 12.sp)
        Spacer(Modifier.height(4.dp))
        Box {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Bg)
                    .border(1.dp, Border, RoundedCornerShape(12.dp)).clickable { open = true }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    v?.let { (if (it.cloned) "⭐ " else "") + it.name } ?: "اختر صوتاً (ننصح بصوتك المستنسخ)",
                    color = TextMain, modifier = Modifier.weight(1f),
                )
                Icon(Icons.Rounded.KeyboardArrowDown, null, tint = TextDim)
            }
            DropdownMenu(open, { open = false }, containerColor = CardBg2, modifier = Modifier.heightIn(max = 360.dp)) {
                vm.voices.forEach { voice ->
                    DropdownMenuItem(
                        text = { Text((if (voice.cloned) "⭐ " else "") + voice.name, color = if (voice.id == current) Gold else TextMain) },
                        onClick = { WaInbox.setVoice(voice.id); current = voice.id; open = false },
                    )
                }
            }
        }
    }
}

@Suppress("unused")
private val waGreen = Color(0xFF25D366)


@Composable
private fun KnowledgeBaseCard(vm: MainViewModel) {
    val docs by WaInbox.kbDocs.collectAsState()
    val busy by WaInbox.kbBusy.collectAsState()
    val onError: (String) -> Unit = { vm.toast(it) }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) WaInbox.kbAddFile(uri, onError)
    }
    var mode by remember { mutableStateOf<String?>(null) }   // "url" | "text"
    var url by remember { mutableStateOf("") }
    var textName by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }

    SectionCard {
        SectionTitle("قاعدة المعرفة")
        Text(
            "ارفع ملفات (PDF، Word، نص) أو روابط أو نصوصاً عن نشاطك ومنتجاتك. المساعد يبحث فيها قبل كل رد، وإذا لم يجد الجواب يقول «أتأكد وأرجع لك» بدل ما يخمّن.",
            color = TextDim, fontSize = 12.sp, lineHeight = 18.sp,
        )
        if (docs.isEmpty()) Text("لا توجد ملفات بعد.", color = TextDim, fontSize = 13.sp)
        docs.forEach { d ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Bg).padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    when (d.type) { "url" -> "🔗"; "text" -> "📝"; else -> "📄" },
                    fontSize = 16.sp,
                )
                Text(d.name, color = TextMain, fontSize = 14.sp, maxLines = 1, modifier = Modifier.padding(start = 8.dp).weight(1f))
                androidx.compose.material3.IconButton(onClick = { WaInbox.kbRemove(d.id, onError) }, enabled = busy == null) {
                    Icon(Icons.Rounded.Close, contentDescription = "حذف", tint = TextDim)
                }
            }
        }
        if (busy != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.CircularProgressIndicator(Modifier.size(16.dp), color = Purple, strokeWidth = 2.dp)
                Text("  $busy", color = Purple, fontSize = 13.sp)
            }
        }
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SmallOutlineButton("📄 ارفع ملف", color = Gold, enabled = busy == null) { filePicker.launch(arrayOf("*/*")) }
            SmallOutlineButton("🔗 أضف رابط", color = Gold, enabled = busy == null) { mode = if (mode == "url") null else "url" }
            SmallOutlineButton("📝 ألصق نص", color = Gold, enabled = busy == null) { mode = if (mode == "text") null else "text" }
        }
        when (mode) {
            "url" -> {
                OutlinedTextField(
                    value = url, onValueChange = { url = it }, label = { Text("رابط صفحة (مثلاً صفحة منتجاتك)") },
                    singleLine = true, colors = fieldColors(), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth(),
                )
                GoldButton("أضف الرابط", "…", busy = false, enabled = url.isNotBlank() && busy == null) {
                    WaInbox.kbAddUrl(url, onError); url = ""; mode = null
                }
            }
            "text" -> {
                OutlinedTextField(
                    value = textName, onValueChange = { textName = it }, label = { Text("عنوان (مثلاً: أسعار العود)") },
                    singleLine = true, colors = fieldColors(), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = text, onValueChange = { text = it }, label = { Text("النص") },
                    minLines = 5, maxLines = 12, colors = fieldColors(), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth(),
                )
                GoldButton("احفظ النص", "…", busy = false, enabled = text.isNotBlank() && busy == null) {
                    WaInbox.kbAddText(textName, text, onError); text = ""; textName = ""; mode = null
                }
            }
        }
    }
    Spacer(Modifier.height(12.dp))
}


@Composable
private fun WaDialectPicker() {
    var d by remember { mutableStateOf(WaInbox.dialect) }
    Text("لهجة الرد", color = TextDim, fontSize = 12.sp)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        com.sawti.studio.data.DIALECTS.forEach { x ->
            Pill(x.label, d == x.key, Gold) { d = x.key; WaInbox.dialect = x.key }
        }
    }
    Text(
        if (d == "natural") "يرد حسب «أسلوب الرد» المكتوب فوق." else com.sawti.studio.data.DIALECTS.first { it.key == d }.hint,
        color = TextDim, fontSize = 11.sp,
    )
}

@Composable
private fun WaVoiceSettings(vm: MainViewModel) {
    var open by remember { mutableStateOf(false) }
    var model by remember { mutableStateOf(WaInbox.ttsModel) }
    var stab by remember { mutableStateOf(WaInbox.ttsStability) }
    var sim by remember { mutableStateOf(WaInbox.ttsSimilarity) }
    var style by remember { mutableStateOf(WaInbox.ttsStyle) }
    var speed by remember { mutableStateOf(WaInbox.ttsSpeed) }
    var testing by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val player = remember { arrayOfNulls<android.media.MediaPlayer>(1) }
    DisposableEffect(Unit) { onDispose { player[0]?.release() } }

    SmallOutlineButton(if (open) "▾ إعدادات الصوت" else "▸ إعدادات الصوت (النسخة، القوة، السرعة)", color = Purple) { open = !open }
    if (!open) return
    Text("النسخة", color = TextDim, fontSize = 12.sp)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            "eleven_v4" to "v4 ⭐ أعلى جودة",
            "eleven_v4_turbo" to "v4 Turbo سريع",
            "eleven_v3" to "v3 مشاعر",
            "eleven_multilingual_v2" to "Multilingual v2",
            "eleven_flash_v2_5" to "Flash الأسرع",
        ).forEach { (id, label) -> Pill(label, model == id, Gold) { model = id; WaInbox.ttsModel = id } }
    }
    if (model == "eleven_v3") {
        Text("الثبات", color = TextDim, fontSize = 12.sp)
        Segmented(listOf("إبداعي", "طبيعي", "ثابت"), when { stab < 0.25f -> 0; stab > 0.75f -> 2; else -> 1 }) {
            stab = it * 0.5f; WaInbox.ttsStability = stab
        }
    } else {
        LabeledSlider("الثبات", stab, 0f..1f, waFmt(stab), hint = "أقل = تعبير أكثر · أعلى = أداء أثبت") { stab = it; WaInbox.ttsStability = it }
    }
    LabeledSlider("التشابه مع الصوت", sim, 0f..1f, waFmt(sim), hint = "1.0 = أقرب شيء لصوتك المستنسخ") { sim = it; WaInbox.ttsSimilarity = it }
    LabeledSlider("المبالغة في الأسلوب", style, 0f..1f, waFmt(style), hint = "0 = هادئ · أعلى = حماس وتلوين (قد يقل الثبات)") { style = it; WaInbox.ttsStyle = it }
    LabeledSlider("السرعة", speed, 0.7f..1.2f, waFmt(speed), hint = "1.0 = عادي") { speed = it; WaInbox.ttsSpeed = it }
    GoldButton("🔊 جرّب الصوت", "جاري التجهيز…", busy = testing, enabled = !testing) {
        testing = true
        scope.launch {
            try {
                val f = WaInbox.testVoice("هلا والله، حياك الله. وصلني سؤالك وأبشر، أرد عليك بكل اللي تحتاجه.")
                player[0]?.release()
                player[0] = android.media.MediaPlayer().apply { setDataSource(f.absolutePath); prepare(); start() }
            } catch (e: Exception) {
                vm.toast(e.message ?: "تعذّر تجربة الصوت")
            } finally { testing = false }
        }
    }
}
private fun waFmt(v: Float) = "%.2f".format(java.util.Locale.US, v)
