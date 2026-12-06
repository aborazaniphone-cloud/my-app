package com.sawti.studio.ui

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.SettingsVoice
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.ui.focus.onFocusChanged
import com.sawti.studio.data.V3_TAGS
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sawti.studio.MainViewModel
import com.sawti.studio.data.TTS_MODELS
import com.sawti.studio.data.Tool
import com.sawti.studio.data.Voice

private val TTS_PRESETS = listOf(
    "ترحيب" to "أهلاً وسهلاً بكم في استوديو صوتي، يسعدنا أن نكون معكم اليوم ونحوّل كلماتكم إلى أصوات نابضة بالحياة.",
    "إعلان" to "لا تفوّتوا عروضنا الحصرية هذا الأسبوع! خصومات تصل إلى خمسين بالمئة على جميع المنتجات، والعرض ساري حتى نهاية الشهر.",
    "خدمة عملاء" to "شكراً لاتصالك بخدمة العملاء. جميع موظفينا مشغولون حالياً، يُرجى البقاء على الخط وسيتم الرد عليك في أقرب وقت ممكن.",
    "English" to "Welcome to Sawti, your AI voice studio. Let's bring your words to life with natural, expressive speech.",
)

private val SFX_PRESETS = listOf(
    "تصفيق جمهور" to "Large audience applauding and cheering enthusiastically in a concert hall",
    "رياح صحراء" to "Strong desert wind blowing over sand dunes, sand whooshing",
    "صب قهوة" to "Pouring hot Arabic coffee from a brass dallah into a small cup",
    "تنبيه تطبيق" to "Short clean modern mobile app notification chime",
    "أمواج البحر" to "Gentle ocean waves rolling and crashing on a sandy beach",
)

private val MUSIC_PRESETS = listOf(
    "إيقاع خليجي" to "Upbeat Khaleeji Gulf Arabic rhythm with oud, darbuka, hand claps and festive energy",
    "ملحمية" to "Epic cinematic orchestral music with powerful drums, brass and a rising choir",
    "هادئة للتركيز" to "Calm ambient lo-fi music for focus and studying, soft piano and warm pads",
    "عرض تقديمي" to "Inspiring modern corporate background music for a presentation, light, positive and steady",
)

private val avatarColors = listOf(
    Color(0xFF8B7BFF), Color(0xFFFFCF3F), Color(0xFF4ADE9A), Color(0xFFFF8A65),
    Color(0xFF4FC3F7), Color(0xFFF06292), Color(0xFFBA68C8), Color(0xFFAED581),
)

private fun genderLabel(g: String?) = when (g?.lowercase()) {
    "male" -> "رجالي"
    "female" -> "نسائي"
    "neutral", "non-binary" -> "محايد"
    else -> "—"
}

private fun fmt2(v: Float) = "%.2f".format(java.util.Locale.US, v)

// ======================= Tab 1: TTS =======================

@Composable
fun TtsTab(
    vm: MainViewModel,
    playingKey: String?,
    onRecord: (Int) -> Unit,
    onUpload: (Int) -> Unit,
) {
    TabIntro(Icons.Rounded.RecordVoiceOver, "نص ← صوت", "حوّل أي نص أو حوار إلى صوت طبيعي")
    Segmented(listOf("نص واحد", "حوار بين صوتين"), if (vm.ttsMode == "dialogue") 1 else 0) {
        vm.ttsMode = if (it == 1) "dialogue" else "single"
    }
    Spacer(Modifier.height(12.dp))

    if (vm.ttsMode == "single") {
        VoicePickerCard(vm, playingKey, onRecord, onUpload)
        Spacer(Modifier.height(12.dp))
        SectionCard {
            SectionTitle("النص")
            PresetRow(TTS_PRESETS) { vm.ttsText = it }
            PromptBox(vm.ttsText, { vm.ttsText = it }, "اكتب الرسالة التي تريد تحويلها إلى صوت…")
            EmotionTags(vm)
            ModelPicker(vm.ttsModel, onPick = vm::selectModel)

            LabeledSlider("الثبات (stability)", vm.stability, 0f..1f, fmt2(vm.stability),
                hint = if (vm.ttsModel == "eleven_v3") "في v3 تُقرّب القيمة إلى 0 أو 0.5 أو 1" else null) { vm.stability = it }
            LabeledSlider("التشابه (similarity)", vm.similarity, 0f..1f, fmt2(vm.similarity)) { vm.similarity = it }
            LabeledSlider("التعبير (style)", vm.style, 0f..1f, fmt2(vm.style)) { vm.style = it }
            LabeledSlider("السرعة (speed)", vm.speed, 0.7f..1.2f, "×" + fmt2(vm.speed)) { vm.speed = it }

            GoldButton("أرسل واسمع", "جاري التحويل…", busy = vm.busyTool == Tool.TTS,
                enabled = vm.busyTool == null, onClick = vm::generateTts)
        }
    } else {
        DialogueCard(vm)
    }
}

@Composable
private fun VoicePickerCard(
    vm: MainViewModel,
    playingKey: String?,
    onRecord: (Int) -> Unit,
    onUpload: (Int) -> Unit,
) {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("اختر الصوت", Modifier.weight(1f))
            if (vm.voicesLoading) CircularProgressIndicator(Modifier.size(18.dp), color = Purple, strokeWidth = 2.dp)
            SmallOutlineButton(
                if (vm.cloneOpen) "إغلاق" else "استنسخ صوتك",
                icon = { Icon(if (vm.cloneOpen) Icons.Rounded.Close else Icons.Rounded.Add, null, tint = Gold, modifier = Modifier.size(16.dp)) },
                color = Gold,
            ) { vm.cloneOpen = !vm.cloneOpen }
        }
        if (vm.cloneOpen) CloneSection(vm, playingKey, onRecord, onUpload)

        if (vm.voicesFallback) {
            Text(
                (vm.voicesNote ?: "تعذّر جلب أصواتك.") + "\nنعرض الآن أصوات ElevenLabs الأساسية بدون معاينة.",
                color = Danger.copy(alpha = 0.9f), fontSize = 12.sp, lineHeight = 17.sp,
            )
        }
        val filtered = vm.voices.filter {
            val byGender = when (vm.genderFilter) {
                "male" -> it.gender.equals("male", true)
                "female" -> it.gender.equals("female", true)
                "mine" -> it.cloned
                else -> true
            }
            byGender && (vm.collectionFilter == null || it.id in vm.collectionVoiceIds)
        }
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Pill("الكل", vm.genderFilter == "all", Gold) { vm.genderFilter = "all" }
            Pill("رجالي", vm.genderFilter == "male", Gold) { vm.genderFilter = "male" }
            Pill("نسائي", vm.genderFilter == "female", Gold) { vm.genderFilter = "female" }
            if (vm.voices.any { it.cloned }) Pill("⭐ أصواتي", vm.genderFilter == "mine", Gold) { vm.genderFilter = "mine" }
            Text("${filtered.size} صوت ⇠⇢", color = TextDim, fontSize = 11.sp)
        }
        if (vm.collections.isNotEmpty()) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("📁", fontSize = 14.sp)
                vm.collections.forEach { (id, title) ->
                    Pill(title, vm.collectionFilter == id, Purple) {
                        vm.selectCollection(if (vm.collectionFilter == id) null else id)
                    }
                }
            }
        }
        val selectedId = vm.selectedVoice?.id
        val rowState = rememberLazyListState()
        LaunchedEffect(vm.voices, vm.genderFilter) {
            val idx = filtered.indexOfFirst { it.id == selectedId }
            if (idx > 0) rowState.scrollToItem(idx)
        }
        LazyRow(
            state = rowState,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(horizontal = 2.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            items(filtered, key = { it.id }) { v ->
                VoiceCard(
                    voice = v,
                    selected = v.id == selectedId,
                    previewPlaying = playingKey == "prev_${v.id}",
                    modifier = Modifier.width(150.dp),
                    onSelect = { vm.selectVoice(v.id) },
                    onPreview = { v.previewUrl?.let { vm.audio.toggle("prev_${v.id}", it) } },
                )
            }
        }
        vm.selectedVoice?.let {
            Text("المختار: ${it.name}", color = Gold, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun CloneSection(
    vm: MainViewModel,
    playingKey: String?,
    onRecord: (Int) -> Unit,
    onUpload: (Int) -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Gold.copy(alpha = 0.06f))
            .border(1.dp, Gold.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("استنسخ صوتك", color = Gold, fontWeight = FontWeight.Bold, fontFamily = AppFonts.heading, fontSize = 16.sp)
        Text(
            "سجّل دقيقة إلى دقيقتين بصوتك الطبيعي في مكان هادئ (اقرأ أي نص بنبرة عادية)، أو ارفع تسجيلاً نظيفاً.",
            color = TextDim, fontSize = 12.sp, lineHeight = 17.sp,
        )
        OutlinedTextField(
            value = vm.cloneName,
            onValueChange = { if (it.length <= 40) vm.cloneName = it },
            label = { Text("اسم الصوت") },
            singleLine = true,
            colors = fieldColors(),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        )
        AudioInputCard(vm, MainViewModel.CLONE_TAB, playingKey, onRecord, onUpload, title = "عينة الصوت", framed = false)
        SwitchRow("إزالة ضوضاء الخلفية", vm.cloneRemoveNoise) { vm.cloneRemoveNoise = it }
        Row(
            Modifier.fillMaxWidth().clickable { vm.cloneConsent = !vm.cloneConsent },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = vm.cloneConsent,
                onCheckedChange = { vm.cloneConsent = it },
                colors = CheckboxDefaults.colors(checkedColor = Gold, checkmarkColor = OnGold, uncheckedColor = TextDim),
            )
            Text("أؤكد أن هذا صوتي أو لدي إذن صاحبه", color = TextMain, fontSize = 13.sp)
        }
        GoldButton("أنشئ الصوت", "جاري الاستنساخ…", busy = vm.busyTool == Tool.CLONE,
            enabled = vm.busyTool == null && vm.inputs[MainViewModel.CLONE_TAB] != null &&
                vm.cloneName.isNotBlank() && vm.cloneConsent,
            onClick = vm::cloneVoice)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmotionTags(vm: MainViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("وسوم المشاعر (نموذج v3) — اضغط لإضافتها للنص", color = TextDim, fontSize = 12.sp)
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            V3_TAGS.forEach { (label, tag) -> Pill(label, false, Gold) { vm.insertTag(tag) } }
        }
    }
}

private val SpeakerA = Color(0xFF8B7BFF)
private val SpeakerB = Color(0xFFFFCF3F)

@Composable
private fun DialogueCard(vm: MainViewModel) {
    SectionCard {
        SectionTitle("المتحدثون")
        SpeakerPicker(vm, 0)
        SpeakerPicker(vm, 1)
    }
    Spacer(Modifier.height(12.dp))
    SectionCard {
        SectionTitle("اكتب لي الحوار")
        OutlinedTextField(
            value = vm.dialogueTopic, onValueChange = { vm.dialogueTopic = it },
            label = { Text("موضوع الحوار (مثلاً: زبون يسأل عن عود كلمنتان وأسعاره)") },
            minLines = 2, maxLines = 4, colors = fieldColors(), shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        )
        LabeledSlider("عدد الأسطر", vm.dialogueCount, 2f..30f, "${vm.dialogueCount.toInt()}", steps = 27) { vm.dialogueCount = it.toInt().toFloat() }
        Text("يكتبه بالذكاء الاصطناعي باللهجة المختارة تحت، ويستبدل الأسطر الحالية (تقدر تتراجع). تكلفته بسيطة جداً.", color = TextDim, fontSize = 11.sp, lineHeight = 16.sp)
        SmallOutlineButton("✍️ اكتب لي الحوار", color = Gold, enabled = vm.busyTool == null) { vm.writeDialogue() }
    }
    Spacer(Modifier.height(12.dp))
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("نص الحوار", Modifier.weight(1f))
            Text("${vm.dialogueLines.size} سطر", color = TextDim, fontSize = 12.sp)
        }
        vm.dialogueLines.forEach { line ->
            val c = if (line.speaker == 0) SpeakerA else SpeakerB
            val name = vm.speakerVoice(line.speaker)?.name ?: if (line.speaker == 0) "أ" else "ب"
            Row(verticalAlignment = Alignment.Top) {
                Box(
                    Modifier
                        .padding(top = 8.dp)
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(c.copy(alpha = 0.2f))
                        .border(1.5.dp, c, CircleShape)
                        .clickable { vm.toggleSpeaker(line.id) },
                    contentAlignment = Alignment.Center,
                ) { Text(name.take(1).uppercase(), color = c, fontWeight = FontWeight.Bold) }
                OutlinedTextField(
                    value = line.text,
                    onValueChange = { vm.updateLine(line.id, it) },
                    placeholder = { Text("ماذا يقول $name؟", color = TextDim.copy(alpha = 0.6f)) },
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 8.dp)
                        .onFocusChanged { if (it.isFocused) vm.focusedLine = line.id },
                    shape = RoundedCornerShape(14.dp),
                    colors = fieldColors(),
                    maxLines = 6,
                )
                IconButton(onClick = { vm.removeLine(line.id) }, enabled = vm.dialogueLines.size > 1) {
                    Icon(Icons.Rounded.Close, contentDescription = "حذف السطر", tint = TextDim)
                }
            }
        }
        Text("اضغط على دائرة المتحدث لتبديله.", color = TextDim, fontSize = 11.sp)
        SmallOutlineButton(
            "إضافة سطر",
            icon = { Icon(Icons.Rounded.Add, null, tint = Purple, modifier = Modifier.size(16.dp)) },
        ) { vm.addDialogueLine() }
        EmotionTags(vm)
    }
    Spacer(Modifier.height(12.dp))
    SectionCard {
        SectionTitle("اللهجة")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            com.sawti.studio.data.DIALECTS.forEach { d ->
                Pill(d.label, vm.dialect == d.key, Gold) { vm.dialect = d.key }
            }
        }
        val d = com.sawti.studio.data.DIALECTS.first { it.key == vm.dialect }
        Text(d.hint, color = TextDim, fontSize = 12.sp)
        if (d.key != "natural") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                SmallOutlineButton(
                    if (vm.dialectApplied == d.key) "✓ حُوِّل — حوّل مرة ثانية" else "حوّل النص إلى ${d.label}",
                    color = Gold, enabled = vm.busyTool == null,
                ) { vm.rewriteDialect() }
                if (vm.dialectUndo != null) SmallOutlineButton("تراجع", color = TextDim, enabled = vm.busyTool == null) { vm.undoDialect() }
            }
            Text("يُعاد صياغة الحوار بالذكاء الاصطناعي وتراجعه قبل التوليد. النطق يتأثر أيضاً بالصوت نفسه: صوت مستنسخ من صاحب اللهجة يعطي أفضل نتيجة.",
                color = TextDim, fontSize = 11.sp, lineHeight = 16.sp)
        }
    }
    Spacer(Modifier.height(12.dp))
    SectionCard {
        SectionTitle("النموذج والجودة")
        Segmented(listOf("Eleven v4 ⭐", "Eleven v3"), if (vm.dialogueModel == "eleven_v3") 1 else 0) {
            vm.dialogueModel = if (it == 1) "eleven_v3" else "eleven_v4"
        }
        if (vm.dialogueModel == "eleven_v3") {
            Text("الثبات", color = TextMain, fontSize = 13.sp)
            Segmented(listOf("إبداعي", "طبيعي", "ثابت"), when { vm.dlgStability < 0.25f -> 0; vm.dlgStability > 0.75f -> 2; else -> 1 }) {
                vm.dlgStability = it * 0.5f
            }
            Text("v3: انفعال ومشاعر أكثر، بدون شريط تشابه.", color = TextDim, fontSize = 12.sp)
        } else {
            LabeledSlider("الثبات", vm.dlgStability, 0f..1f, fmt2(vm.dlgStability), hint = "أقل = تعبير أكثر · أعلى = أداء أثبت") { vm.dlgStability = it }
            LabeledSlider("التشابه مع الصوت الأصلي", vm.dlgSimilarity, 0f..1f, fmt2(vm.dlgSimilarity), hint = "1.0 = أقرب ما يكون لصوت الشخصين") { vm.dlgSimilarity = it }
            Text("v4: أعلى جودة وأدق في تقليد الأصوات.", color = TextDim, fontSize = 12.sp)
        }
        Text("الصوت يُطلب بأعلى جودة يسمح بها اشتراكك (192kbps).", color = TextDim, fontSize = 11.sp)
        GoldButton(
            if (vm.dialect != "natural" && vm.dialectApplied != vm.dialect) "حوّل للهجة ثم راجع" else "أنشئ الحوار",
            "جاري العمل…", busy = vm.busyTool == Tool.DIALOGUE,
            enabled = vm.busyTool == null, onClick = vm::generateDialogue,
        )
    }
}

@Composable
private fun SpeakerPicker(vm: MainViewModel, which: Int) {
    var open by remember { mutableStateOf(false) }
    val c = if (which == 0) SpeakerA else SpeakerB
    val v = vm.speakerVoice(which)
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Bg)
                .border(1.dp, c.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
                .clickable { open = true }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(32.dp).clip(CircleShape).background(c.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center,
            ) { Text(if (which == 0) "أ" else "ب", color = c, fontWeight = FontWeight.Bold) }
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(if (which == 0) "المتحدث أ" else "المتحدث ب", color = TextDim, fontSize = 11.sp)
                Text(v?.name ?: "اختر صوتاً", color = TextMain, fontWeight = FontWeight.Bold)
            }
            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, tint = TextDim)
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            containerColor = CardBg2,
            modifier = Modifier.heightIn(max = 360.dp),
        ) {
            vm.voices.forEach { voice ->
                DropdownMenuItem(
                    text = {
                        Text(
                            (if (voice.cloned) "⭐ " else "") + voice.name + "  ·  " + genderLabel(voice.gender),
                            color = if (voice.id == v?.id) Gold else TextMain,
                        )
                    },
                    onClick = { vm.setSpeaker(which, voice.id); open = false },
                )
            }
        }
    }
}

@Composable
private fun VoiceCard(
    voice: Voice,
    selected: Boolean,
    previewPlaying: Boolean,
    modifier: Modifier,
    onSelect: () -> Unit,
    onPreview: () -> Unit,
) {
    val color = avatarColors[Math.floorMod(voice.id.hashCode(), avatarColors.size)]
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) Gold.copy(alpha = 0.08f) else CardBg2)
            .border(if (selected) 2.dp else 1.dp, if (selected) Gold else Border, RoundedCornerShape(16.dp))
            .clickable(onClick = onSelect)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(36.dp).clip(CircleShape)
                    .background(Brush.linearGradient(listOf(color.copy(alpha = 0.45f), color.copy(alpha = 0.12f))))
                    .border(1.dp, color, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(voice.name.take(1).uppercase(), color = color, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
            Column(Modifier.padding(start = 8.dp).weight(1f)) {
                Text(voice.name, color = TextMain, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (voice.cloned) "⭐ صوتك" else genderLabel(voice.gender),
                    color = if (voice.cloned) Gold else TextDim, fontSize = 11.sp,
                )
            }
        }
        Text(
            voice.description.ifBlank { "صوت من ElevenLabs" },
            color = TextDim, fontSize = 11.sp, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis,
        )
        val canPreview = voice.previewUrl != null
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(if (previewPlaying) Gold.copy(alpha = 0.2f) else Purple.copy(alpha = if (canPreview) 0.15f else 0.05f))
                .clickable(enabled = canPreview, onClick = onPreview)
                .padding(vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                when {
                    !canPreview -> "لا توجد معاينة"
                    previewPlaying -> "■ إيقاف"
                    else -> "▶ معاينة"
                },
                color = if (previewPlaying) Gold else if (canPreview) TextMain else TextDim,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun ModelPicker(current: String, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column {
        Text("النموذج", color = TextDim, fontSize = 12.sp)
        Spacer(Modifier.height(4.dp))
        Box {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Bg)
                    .border(1.dp, Border, RoundedCornerShape(12.dp))
                    .clickable { open = true }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    TTS_MODELS.firstOrNull { it.first == current }?.second ?: current,
                    color = TextMain, fontSize = 14.sp, modifier = Modifier.weight(1f),
                )
                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null, tint = TextDim)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = CardBg2) {
                TTS_MODELS.forEach { (id, label) ->
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(label, color = if (id == current) Gold else TextMain, fontSize = 14.sp)
                                Text(id, color = TextDim, fontSize = 11.sp)
                            }
                        },
                        onClick = { onPick(id); open = false },
                    )
                }
            }
        }
    }
}

// ======================= Tab 2: SFX =======================

@Composable
fun SfxTab(vm: MainViewModel) {
    TabIntro(Icons.Rounded.GraphicEq, "مؤثرات صوتية", "صف أي صوت ويصنعه لك الذكاء الاصطناعي")
    SectionCard {
        SectionTitle("صف المؤثر الصوتي")
        PresetRow(SFX_PRESETS) { vm.sfxText = it }
        PromptBox(vm.sfxText, { vm.sfxText = it }, "مثال: باب خشبي قديم يُفتح ببطء مع صرير…", maxChars = 450, minLines = 3)
        LabeledSlider("المدة", vm.sfxSeconds, 1f..22f, "${vm.sfxSeconds.toInt()} ث", steps = 20) {
            vm.sfxSeconds = it.toInt().toFloat()
        }
        LabeledSlider("الالتزام بالوصف", vm.sfxInfluence, 0f..1f, fmt2(vm.sfxInfluence),
            hint = "قيمة أعلى = التزام أدق بالوصف، وأقل = حرية إبداعية أكثر") { vm.sfxInfluence = it }
        GoldButton("اصنع المؤثر", "جاري الصنع…", busy = vm.busyTool == Tool.SFX,
            enabled = vm.busyTool == null, onClick = vm::generateSfx)
    }
}

// ======================= Tab 3: Music =======================

@Composable
fun MusicTab(vm: MainViewModel) {
    TabIntro(Icons.Rounded.MusicNote, "موسيقى", "ألّف مقطوعة كاملة من وصف بسيط")
    SectionCard {
        SectionTitle("صف الموسيقى")
        PresetRow(MUSIC_PRESETS) { vm.musicText = it }
        PromptBox(vm.musicText, { vm.musicText = it }, "مثال: موسيقى عربية حماسية بالعود والإيقاع…", maxChars = 2000, minLines = 3)
        LabeledSlider("المدة", vm.musicSeconds, 10f..120f, "${vm.musicSeconds.toInt()} ث", steps = 21) {
            vm.musicSeconds = it.toInt().toFloat()
        }
        Text("ملاحظة: توليد الموسيقى يحتاج خطة مدفوعة في ElevenLabs.", color = TextDim, fontSize = 12.sp)
        GoldButton("ألّف الموسيقى", "جاري التأليف…", busy = vm.busyTool == Tool.MUSIC,
            enabled = vm.busyTool == null, onClick = vm::generateMusic)
    }
}

// ======================= Shared audio input =======================

@Composable
private fun MaybeCard(framed: Boolean, content: @Composable ColumnScope.() -> Unit) {
    if (framed) SectionCard(content = content)
    else Column(verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}

@Composable
fun AudioInputCard(
    vm: MainViewModel,
    tab: Int,
    playingKey: String?,
    onRecord: (Int) -> Unit,
    onUpload: (Int) -> Unit,
    title: String = "الملف الصوتي",
    framed: Boolean = true,
) {
    val recordingHere = vm.recordingTab == tab
    val input = vm.inputs[tab]
    MaybeCard(framed) {
        SectionTitle(title)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = { if (recordingHere) vm.stopRecording() else onRecord(tab) },
                modifier = Modifier.weight(1f).heightIn(min = 50.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (recordingHere) Danger else Purple,
                    contentColor = Color.White,
                ),
            ) {
                Icon(if (recordingHere) Icons.Rounded.Stop else Icons.Rounded.Mic, contentDescription = null)
                Spacer(Modifier.size(6.dp))
                Text(
                    if (recordingHere) "إيقاف  ${MainViewModel.formatSeconds(vm.recordSeconds)}" else "سجّل",
                    fontWeight = FontWeight.Bold,
                )
            }
            Button(
                onClick = { onUpload(tab) },
                enabled = !recordingHere,
                modifier = Modifier.weight(1f).heightIn(min = 50.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CardBg2, contentColor = TextMain),
            ) {
                Icon(Icons.Rounded.UploadFile, contentDescription = null)
                Spacer(Modifier.size(6.dp))
                Text("ارفع ملف", fontWeight = FontWeight.Bold)
            }
        }
        if (input != null && !recordingHere) {
            val key = "input_$tab"
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Bg)
                    .border(1.dp, Border, RoundedCornerShape(12.dp))
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { vm.audio.toggle(key, input.file.absolutePath) }) {
                    Icon(
                        if (playingKey == key) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                        contentDescription = "تشغيل", tint = Gold,
                    )
                }
                Text(input.label, color = TextMain, fontSize = 13.sp, modifier = Modifier.weight(1f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = { vm.clearInput(tab) }) {
                    Icon(Icons.Rounded.Delete, contentDescription = "حذف", tint = TextDim)
                }
            }
        } else if (!recordingHere) {
            Text("سجّل بصوتك أو ارفع ملفاً (mp3, m4a, wav…)", color = TextDim, fontSize = 12.sp)
        }
    }
}

// ======================= Tab 4: Speech-to-speech =======================

@Composable
fun StsTab(vm: MainViewModel, playingKey: String?, onRecord: (Int) -> Unit, onUpload: (Int) -> Unit) {
    TabIntro(Icons.Rounded.SettingsVoice, "مغيّر الصوت", "سجّل بصوتك واسمعه بصوت آخر بنفس الأداء")
    AudioInputCard(vm, Tool.STS.tab, playingKey, onRecord, onUpload)
    Spacer(Modifier.height(12.dp))
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null, tint = Gold)
            Column(Modifier.padding(start = 10.dp).weight(1f)) {
                Text("الصوت المختار", color = TextDim, fontSize = 12.sp)
                Text(vm.selectedVoice?.name ?: "لم يُختر صوت", color = TextMain, fontWeight = FontWeight.Bold)
            }
            SmallOutlineButton("تغيير") { vm.tab = 0 }
        }
        GoldButton("حوّل صوتي", "جاري التحويل…", busy = vm.busyTool == Tool.STS,
            enabled = vm.busyTool == null && vm.inputs[Tool.STS.tab] != null, onClick = vm::convertVoice)
    }
}

// ======================= Tab 5: Speech-to-text =======================

@Composable
fun SttTab(vm: MainViewModel, playingKey: String?, onRecord: (Int) -> Unit, onUpload: (Int) -> Unit) {
    val clipboard = LocalClipboardManager.current
    TabIntro(Icons.Rounded.Subtitles, "صوت ← نص", "فرّغ أي تسجيل إلى نص مكتوب")
    AudioInputCard(vm, Tool.STT.tab, playingKey, onRecord, onUpload)
    Spacer(Modifier.height(12.dp))
    SectionCard {
        SwitchRow("فصل المتكلمين (للاجتماعات والمقابلات)", vm.sttDiarize) { vm.sttDiarize = it }
        GoldButton("حوّل إلى نص", "جاري التفريغ…", busy = vm.busyTool == Tool.STT,
            enabled = vm.busyTool == null && vm.inputs[Tool.STT.tab] != null, onClick = vm::transcribe)
        if (vm.sttText.isNotBlank()) {
            Text("اللغة: ${vm.sttLanguage}", color = Purple, fontSize = 13.sp)
            SelectionContainer {
                Text(
                    vm.sttText,
                    color = TextMain,
                    fontSize = 15.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Bg)
                        .padding(12.dp),
                )
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SmallOutlineButton(
                    "نسخ النص",
                    icon = { Icon(Icons.Rounded.ContentCopy, null, tint = Purple, modifier = Modifier.size(16.dp)) },
                ) {
                    clipboard.setText(AnnotatedString(vm.sttText))
                    vm.toast("تم نسخ النص")
                }
                if (vm.sttWords.isNotEmpty()) {
                    SmallOutlineButton("ملف ترجمة SRT", color = Success) { vm.srtFromStt() }
                }
                SmallOutlineButton(
                    "حوّله لصوت",
                    icon = { Icon(Icons.Rounded.RecordVoiceOver, null, tint = Gold, modifier = Modifier.size(16.dp)) },
                    color = Gold,
                ) { vm.sendSttToTts() }
            }
        }
    }
}

// ======================= Tab 6: Isolation =======================

@Composable
fun IsoTab(vm: MainViewModel, playingKey: String?, onRecord: (Int) -> Unit, onUpload: (Int) -> Unit) {
    TabIntro(Icons.Rounded.AutoFixHigh, "عزل الضوضاء", "نقِّ صوتك من الضجيج والموسيقى الخلفية")
    AudioInputCard(vm, Tool.ISO.tab, playingKey, onRecord, onUpload)
    Spacer(Modifier.height(12.dp))
    SectionCard {
        Text("يزيل الضوضاء والموسيقى الخلفية ويُبقي الصوت البشري نقياً.", color = TextDim, fontSize = 13.sp)
        GoldButton("نقِّ الصوت", "جاري التنقية…", busy = vm.busyTool == Tool.ISO,
            enabled = vm.busyTool == null && vm.inputs[Tool.ISO.tab] != null, onClick = vm::isolate)
    }
}
