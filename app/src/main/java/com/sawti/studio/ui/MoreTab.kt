package com.sawti.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Spellcheck
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sawti.studio.MainViewModel
import com.sawti.studio.data.DESIGN_PRESETS
import com.sawti.studio.data.DUB_LANGUAGES
import com.sawti.studio.data.Tool

private data class MoreItem(val tool: Tool, val icon: ImageVector, val title: String, val subtitle: String, val color: Color)

private val MORE_ITEMS = listOf(
    MoreItem(Tool.WA, Icons.Rounded.Chat, "ردود واتساب الصوتية", "فقاعة تسمع الفويس وترد بصوت", Color(0xFF25D366)),
    MoreItem(Tool.AGENT, Icons.Rounded.SupportAgent, "المساعد الصوتي", "كلّمه ويرد عليك بالصوت مباشرة", Color(0xFF4ADE9A)),
    MoreItem(Tool.DESIGN, Icons.Rounded.AutoAwesome, "تصميم صوت", "اصنع صوتاً جديداً من وصف", Color(0xFFFFCF3F)),
    MoreItem(Tool.DUB, Icons.Rounded.Translate, "الدبلجة", "ترجم فيديو أو صوت بنفس صوت المتكلم", Color(0xFF4FC3F7)),
    MoreItem(Tool.IMAGE, Icons.Rounded.Image, "صور وفيديو", "ارسم صورة أو اصنع فيديو بالوصف", Color(0xFFF06292)),
    MoreItem(Tool.DICT, Icons.Rounded.Spellcheck, "قاموس النطق", "علّم التطبيق نطق كلماتك صح", Color(0xFF8B7BFF)),
)

@Composable
fun MoreTab(vm: MainViewModel, playingKey: String?, onRecord: (Int) -> Unit, onPickMedia: () -> Unit) {
    val current = vm.moreTool
    if (current == null) {
        TabIntro(Icons.Rounded.AutoAwesome, "المزيد", "أدوات إضافية من ElevenLabs")
        MORE_ITEMS.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 10.dp)) {
                row.forEach { item ->
                    Column(
                        Modifier
                            .weight(1f)
                            .heightIn(min = 130.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(Brush.verticalGradient(listOf(item.color.copy(alpha = 0.16f), CardBg)))
                            .border(1.dp, item.color.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
                            .clickable { vm.moreTool = item.tool }
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            Modifier.size(42.dp).clip(RoundedCornerShape(13.dp)).background(item.color.copy(alpha = 0.22f)),
                            contentAlignment = Alignment.Center,
                        ) { Icon(item.icon, contentDescription = null, tint = item.color) }
                        Text(item.title, color = TextMain, fontWeight = FontWeight.Bold, fontFamily = AppFonts.heading, fontSize = 16.sp)
                        Text(item.subtitle, color = TextDim, fontSize = 12.sp, lineHeight = 16.sp)
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        Text(
            "💡 الترجمة SRT: من تبويب «صوت ← نص» بعد التفريغ، أو بزر «SRT» في أي نتيجة صوتية.",
            color = TextDim, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp),
        )
        return
    }

    val item = MORE_ITEMS.firstOrNull { it.tool == current || (current == Tool.VIDEO && it.tool == Tool.IMAGE) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 4.dp)) {
        IconButton(onClick = { vm.moreTool = null }) {
            Icon(Icons.Rounded.ArrowForward, contentDescription = "رجوع", tint = TextMain)
        }
        if (item != null) TabIntro(item.icon, item.title, item.subtitle)
    }
    when (current) {
        Tool.AGENT -> AgentTool(vm, onRecord)
        Tool.DESIGN -> DesignTool(vm, playingKey)
        Tool.DUB -> DubTool(vm, playingKey, onPickMedia)
        Tool.IMAGE, Tool.VIDEO -> MediaTool(vm)
        Tool.DICT -> DictTool(vm)
        Tool.WA -> WaSetupTool(vm)
        else -> {}
    }
}

// ---------------------------------------------------------------- agent

@Composable
private fun AgentTool(vm: MainViewModel, onRecord: (Int) -> Unit) {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null, tint = Gold)
            Column(Modifier.padding(start = 10.dp).weight(1f)) {
                Text("صوت المساعد", color = TextDim, fontSize = 12.sp)
                Text(vm.selectedVoice?.name ?: "لم يُختر صوت", color = TextMain, fontWeight = FontWeight.Bold)
            }
            SmallOutlineButton("تغيير") { vm.tab = 0; vm.moreTool = Tool.AGENT }
        }
        if (!vm.agentActive) {
            OutlinedTextField(
                value = vm.agentPrompt, onValueChange = { vm.agentPrompt = it },
                label = { Text("شخصية المساعد وتعليماته") },
                minLines = 3, maxLines = 6, colors = fieldColors(), shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = vm.agentFirst, onValueChange = { vm.agentFirst = it },
                label = { Text("أول جملة يقولها") },
                singleLine = true, colors = fieldColors(), shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    Spacer(Modifier.height(12.dp))
    SectionCard {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            val ring = if (vm.agentSpeaking) Gold else if (vm.agentActive) Success else Purple
            Box(
                Modifier
                    .size(120.dp)
                    .clip(CircleShape)
                    .background(Brush.radialGradient(listOf(ring.copy(alpha = 0.45f), ring.copy(alpha = 0.08f))))
                    .border(3.dp, ring, CircleShape)
                    .clickable {
                        if (vm.agentActive) vm.stopAgent() else onRecord(AGENT_KEY)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (vm.agentActive) Icons.Rounded.CallEnd else Icons.Rounded.Mic,
                    contentDescription = null,
                    tint = if (vm.agentActive) Danger else Color.White,
                    modifier = Modifier.size(46.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                when {
                    vm.agentActive && vm.agentSpeaking -> "🔊 المساعد يتكلم…"
                    vm.agentActive -> vm.agentStatus.ifBlank { "متصل" }
                    vm.agentStatus.isNotBlank() -> vm.agentStatus
                    else -> "اضغط الدائرة لبدء المحادثة"
                },
                color = TextMain, fontSize = 14.sp,
            )
            if (vm.agentActive) {
                Spacer(Modifier.height(8.dp))
                SmallOutlineButton(
                    if (vm.agentMuted) "تشغيل المايك" else "كتم المايك",
                    icon = { Icon(if (vm.agentMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic, null, tint = Purple, modifier = Modifier.size(16.dp)) },
                ) { vm.toggleAgentMute() }
            }
        }
        if (vm.agentMessages.isNotEmpty()) {
            vm.agentMessages.takeLast(20).forEach { (role, text) ->
                val me = role == "user"
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (me) Arrangement.Start else Arrangement.End) {
                    Text(
                        text,
                        color = TextMain, fontSize = 14.sp,
                        modifier = Modifier
                            .widthIn(max = 280.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (me) Purple.copy(alpha = 0.25f) else Gold.copy(alpha = 0.14f))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
        }
        Text(
            "المحادثة تستهلك رصيداً بحسب مدتها. يستخدم المساعد نموذج v4 Turbo والعربية.",
            color = TextDim, fontSize = 11.sp,
        )
    }
}

const val AGENT_KEY = 99

// ---------------------------------------------------------------- voice design

@Composable
private fun DesignTool(vm: MainViewModel, playingKey: String?) {
    SectionCard {
        SectionTitle("صف الصوت")
        PresetRow(DESIGN_PRESETS) { vm.designDescription = it }
        PromptBox(vm.designDescription, { vm.designDescription = it }, "مثال: رجل خليجي في الخمسين، صوت عميق وهادئ…", maxChars = 1000, minLines = 3)
        Text("نص التجربة (100 حرف على الأقل، أو اتركه فارغاً)", color = TextDim, fontSize = 12.sp)
        PromptBox(vm.designText, { vm.designText = it }, "النص الذي سيقرأه الصوت…", maxChars = 1000, minLines = 2)
        Segmented(listOf("v3 (تعبيري)", "Multilingual v2"), if (vm.designModel == "eleven_ttv_v3") 0 else 1) {
            vm.designModel = if (it == 0) "eleven_ttv_v3" else "eleven_multilingual_ttv_v2"
        }
        SwitchRow("حسّن الوصف تلقائياً بالذكاء الاصطناعي", vm.designEnhance) { vm.designEnhance = it }
        GoldButton("صمّم الصوت", "جاري التصميم…", busy = vm.busyTool == Tool.DESIGN && vm.designPreviews.isEmpty(),
            enabled = vm.busyTool == null, onClick = vm::designVoice)
    }
    if (vm.designPreviews.isNotEmpty()) {
        Spacer(Modifier.height(12.dp))
        SectionCard {
            SectionTitle("اختر العيّنة الأفضل")
            vm.designPreviews.forEachIndexed { i, (id, file) ->
                val picked = vm.designPick == id
                val key = "design_$id"
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (picked) Gold.copy(alpha = 0.1f) else Bg)
                        .border(if (picked) 2.dp else 1.dp, if (picked) Gold else Border, RoundedCornerShape(14.dp))
                        .clickable { vm.designPick = id }
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).background(Gold).clickable {
                            vm.designPick = id
                            vm.audio.toggle(key, file.absolutePath)
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(if (playingKey == key) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, null, tint = OnGold)
                    }
                    Text("العيّنة ${i + 1}", color = TextMain, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 12.dp).weight(1f))
                    if (picked) Text("✓ مختارة", color = Gold, fontSize = 13.sp)
                }
            }
            OutlinedTextField(
                value = vm.designName, onValueChange = { if (it.length <= 40) vm.designName = it },
                label = { Text("اسم الصوت") }, singleLine = true, colors = fieldColors(),
                shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth(),
            )
            GoldButton("احفظ الصوت في أصواتي", "جاري الحفظ…", busy = vm.busyTool == Tool.DESIGN,
                enabled = vm.busyTool == null && vm.designPick != null && vm.designName.isNotBlank(), onClick = vm::saveDesign)
        }
    }
}

// ---------------------------------------------------------------- dubbing

@Composable
private fun DubTool(vm: MainViewModel, playingKey: String?, onPickMedia: () -> Unit) {
    val input = vm.inputs[MainViewModel.DUB_TAB]
    SectionCard {
        SectionTitle("الملف")
        Button(
            onClick = onPickMedia,
            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = CardBg2, contentColor = TextMain),
        ) {
            Icon(Icons.Rounded.UploadFile, contentDescription = null)
            Spacer(Modifier.size(6.dp))
            Text(if (input == null) "اختر فيديو أو صوت" else "تغيير الملف", fontWeight = FontWeight.Bold)
        }
        if (input != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Movie, null, tint = Gold)
                Text(input.label, color = TextMain, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 8.dp).weight(1f))
                IconButton(onClick = { vm.clearInput(MainViewModel.DUB_TAB) }) { Icon(Icons.Rounded.Close, null, tint = TextDim) }
            }
        }
        LanguagePicker("الترجمة إلى", vm.dubTarget, DUB_LANGUAGES) { vm.dubTarget = it }
        LanguagePicker("لغة الملف الأصلية", vm.dubSource, listOf("" to "اكتشاف تلقائي") + DUB_LANGUAGES) { vm.dubSource = it }
        GoldButton("دبلج الآن", "جاري الدبلجة…", busy = vm.busyTool == Tool.DUB,
            enabled = vm.busyTool == null && input != null, onClick = vm::dub)
        vm.dubStatus?.let { if (vm.busyTool == Tool.DUB) Text(it, color = Purple, fontSize = 13.sp) }
        Text("يرجع لك الصوت المدبلج بجودة عالية (FLAC) في النتائج. الدبلجة تستهلك رصيداً بحسب المدة.", color = TextDim, fontSize = 11.sp)
    }
}

@Composable
private fun LanguagePicker(label: String, value: String, options: List<Pair<String, String>>, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column {
        Text(label, color = TextDim, fontSize = 12.sp)
        Spacer(Modifier.height(4.dp))
        Box {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Bg)
                    .border(1.dp, Border, RoundedCornerShape(12.dp)).clickable { open = true }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(options.firstOrNull { it.first == value }?.second ?: value, color = TextMain, modifier = Modifier.weight(1f))
                Icon(Icons.Rounded.KeyboardArrowDown, null, tint = TextDim)
            }
            DropdownMenu(open, { open = false }, containerColor = CardBg2, modifier = Modifier.heightIn(max = 360.dp)) {
                options.forEach { (code, name) ->
                    DropdownMenuItem(
                        text = { Text(name, color = if (code == value) Gold else TextMain) },
                        onClick = { onPick(code); open = false },
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------- image & video

private val IMAGE_MODELS = listOf(
    "gemini-3.1-flash-image" to "Gemini Flash — سريع",
    "gemini-3-pro-image" to "Gemini Pro — جودة عالية",
    "gpt-image-2" to "GPT Image 2",
    "bytedance-seedream-5-lite" to "Seedream 5 Lite",
)
private val VIDEO_MODELS = listOf(
    "bytedance-seedance-v2-fast" to "Seedance 2 Fast — سريع",
    "bytedance-seedance-v2" to "Seedance 2 — جودة أعلى",
    "veo-3.1-fast-generate-001" to "Veo 3.1 Fast",
)

@Composable
private fun MediaTool(vm: MainViewModel) {
    val video = vm.mediaKind == "video"
    SectionCard {
        Segmented(listOf("🖼️ صورة", "🎬 فيديو"), if (video) 1 else 0) { vm.mediaKind = if (it == 1) "video" else "image" }
        PromptBox(vm.mediaPrompt, { vm.mediaPrompt = it },
            if (video) "مثال: فنجان قهوة عربية يتصاعد منه البخار، لقطة سينمائية بطيئة" else "مثال: دلة قهوة ذهبية على رمال الصحراء وقت الغروب، تصوير احترافي",
            maxChars = 2000, minLines = 3)
        LanguagePicker("النموذج", if (video) vm.mediaVideoModel else vm.mediaImageModel, if (video) VIDEO_MODELS else IMAGE_MODELS) {
            if (video) vm.mediaVideoModel = it else vm.mediaImageModel = it
        }
        Text("المقاس", color = TextDim, fontSize = 12.sp)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("1:1" to "مربع 1:1", "9:16" to "ستوري 9:16", "16:9" to "عريض 16:9").forEach { (r, l) ->
                Pill(l, vm.mediaAspect == r, Gold) { vm.mediaAspect = r }
            }
        }
        GoldButton(if (video) "اصنع الفيديو" else "ارسم الصورة", if (video) "جاري صنع الفيديو…" else "جاري الرسم…",
            busy = vm.busyTool == Tool.IMAGE || vm.busyTool == Tool.VIDEO,
            enabled = vm.busyTool == null, onClick = vm::generateMedia)
        if (vm.busyTool == Tool.IMAGE || vm.busyTool == Tool.VIDEO) vm.mediaStatus?.let { Text(it, color = Purple, fontSize = 13.sp) }
        Text("ملاحظة: الصور والفيديو تحتاج خطة Pro أو أعلى في ElevenLabs. النتيجة تظهر في النتائج بالأسفل.", color = TextDim, fontSize = 11.sp)
    }
}

// ---------------------------------------------------------------- pronunciation

@Composable
private fun DictTool(vm: MainViewModel) {
    SectionCard {
        SwitchRow("تفعيل القاموس في تحويل النص", vm.dictEnabled) { vm.changeDictEnabled(it) }
        Text("اكتب الكلمة كما تكتبها عادةً، ثم اكتب طريقة نطقها كما تُسمع (مثلاً بالتشكيل أو بحروف مختلفة).", color = TextDim, fontSize = 12.sp, lineHeight = 17.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = vm.dictWord, onValueChange = { vm.dictWord = it }, label = { Text("الكلمة") },
                singleLine = true, colors = fieldColors(), shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = vm.dictAlias, onValueChange = { vm.dictAlias = it }, label = { Text("تُنطق") },
                singleLine = true, colors = fieldColors(), shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f),
            )
        }
        GoldButton("أضف القاعدة", "جاري الحفظ…", busy = vm.busyTool == Tool.DICT,
            enabled = vm.busyTool == null && vm.dictWord.isNotBlank() && vm.dictAlias.isNotBlank(), onClick = vm::addDictRule)
    }
    Spacer(Modifier.height(12.dp))
    SectionCard {
        SectionTitle("القواعد (${vm.dictRules.size})")
        if (vm.dictRules.isEmpty()) Text("لا توجد قواعد بعد. مثال: «SAWTI» تُنطق «صوتي».", color = TextDim, fontSize = 13.sp)
        vm.dictRules.forEach { (w, a) ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Bg).padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(w, color = TextMain, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("←  $a", color = Gold, modifier = Modifier.weight(1f))
                IconButton(onClick = { vm.removeDictRule(w) }, enabled = vm.busyTool == null) {
                    Icon(Icons.Rounded.Close, contentDescription = "حذف", tint = TextDim)
                }
            }
        }
        if (vm.busyTool == Tool.DICT) CircularProgressIndicator(Modifier.size(18.dp), color = Purple, strokeWidth = 2.dp)
    }
}
