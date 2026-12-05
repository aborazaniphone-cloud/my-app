package com.sawti.studio.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.SettingsVoice
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import com.sawti.studio.data.Tool
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sawti.studio.MainViewModel
import com.sawti.studio.data.ResultItem
import kotlinx.coroutines.launch

private data class TabSpec(val label: String, val icon: ImageVector)

private val TABS = listOf(
    TabSpec("نص←صوت", Icons.Rounded.RecordVoiceOver),
    TabSpec("مؤثرات", Icons.Rounded.GraphicEq),
    TabSpec("موسيقى", Icons.Rounded.MusicNote),
    TabSpec("مغيّر", Icons.Rounded.SettingsVoice),
    TabSpec("صوت←نص", Icons.Rounded.Subtitles),
    TabSpec("عزل", Icons.Rounded.AutoFixHigh),
    TabSpec("المزيد", Icons.Rounded.Apps),
)

@Composable
fun MainScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val playingKey by vm.audio.playing.collectAsStateWithLifecycle()
    val progress by vm.audio.progress.collectAsStateWithLifecycle()
    val durationMs by vm.audio.durationMs.collectAsStateWithLifecycle()
    val levels by vm.audio.levels.collectAsStateWithLifecycle()

    var showSettings by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        vm.messages.collect {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(it)
        }
    }

    // ----- permissions & pickers -----
    var pendingRecordTab by remember { mutableStateOf<Int?>(null) }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val t = pendingRecordTab
        pendingRecordTab = null
        if (granted && t == AGENT_KEY) vm.startAgent()
        else if (granted && t != null) vm.startRecording(t)
        else if (!granted) vm.toast("يلزم السماح بالمايكروفون للتسجيل")
    }
    val onRecord: (Int) -> Unit = { t ->
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) { if (t == AGENT_KEY) vm.startAgent() else vm.startRecording(t) }
        else {
            pendingRecordTab = t
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    var pendingUploadTab by remember { mutableStateOf<Int?>(null) }
    val mediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.useUpload(MainViewModel.DUB_TAB, uri)
    }
    val onPickMedia: () -> Unit = { mediaPicker.launch(arrayOf("video/*", "audio/*")) }

    // ----- in-app update -----
    var pendingApk by remember { mutableStateOf<java.io.File?>(null) }
    val installPermission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val apk = pendingApk
        if (apk != null && (Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls())) {
            try { context.startActivity(vm.installIntent(apk)) } catch (_: Exception) { vm.toast("تعذّر فتح المثبّت") }
        } else if (apk != null) vm.toast("اسمح لصوتي بتثبيت التطبيقات ثم اضغط تحديث مرة ثانية")
    }
    val startUpdate: () -> Unit = {
        vm.downloadUpdate { apk ->
            pendingApk = apk
            if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
                vm.toast("اسمح لصوتي بتثبيت التحديثات")
                installPermission.launch(
                    android.content.Intent(
                        android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        android.net.Uri.parse("package:" + context.packageName),
                    )
                )
            } else {
                try { context.startActivity(vm.installIntent(apk)) } catch (_: Exception) { vm.toast("تعذّر فتح المثبّت") }
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val t = pendingUploadTab
        pendingUploadTab = null
        if (uri != null && t != null) vm.useUpload(t, uri)
    }
    val onUpload: (Int) -> Unit = { t ->
        pendingUploadTab = t
        picker.launch("audio/*")
    }

    var pendingDownload by remember { mutableStateOf<ResultItem?>(null) }
    val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val item = pendingDownload
        pendingDownload = null
        if (granted && item != null) vm.saveToDownloads(item)
        else if (!granted) vm.toast("يلزم السماح بالتخزين لحفظ الملف")
    }
    val onDownload: (ResultItem) -> Unit = { item ->
        if (Build.VERSION.SDK_INT < 29 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            pendingDownload = item
            storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else vm.saveToDownloads(item)
    }

    Scaffold(
        containerColor = Bg,
        snackbarHost = {
            SnackbarHost(snackbar) { data ->
                Snackbar(data, containerColor = CardBg2, contentColor = TextMain)
            }
        },
        bottomBar = {
            NavigationBar(containerColor = CardBg, tonalElevation = 0.dp) {
                TABS.forEachIndexed { i, t ->
                    NavigationBarItem(
                        selected = vm.tab == i,
                        onClick = {
                            vm.tab = i
                            scope.launch { listState.animateScrollToItem(0) }
                        },
                        icon = { Icon(t.icon, contentDescription = t.label) },
                        label = { Text(t.label, fontSize = 10.sp, maxLines = 1, textAlign = TextAlign.Center, fontWeight = if (vm.tab == i) FontWeight.Bold else FontWeight.Normal) },
                        alwaysShowLabel = true,
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = OnGold,
                            selectedTextColor = Gold,
                            indicatorColor = Gold,
                            unselectedIconColor = TextDim,
                            unselectedTextColor = TextDim,
                        ),
                    )
                }
            }
        },
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .drawBehind {
                    val r = size.width * 0.95f
                    drawCircle(
                        Brush.radialGradient(
                            listOf(Purple.copy(alpha = 0.22f), Color.Transparent),
                            center = Offset(size.width * 0.9f, 0f), radius = r,
                        ),
                        radius = r, center = Offset(size.width * 0.9f, 0f),
                    )
                    drawCircle(
                        Brush.radialGradient(
                            listOf(Gold.copy(alpha = 0.07f), Color.Transparent),
                            center = Offset(0f, size.height * 0.35f), radius = r * 0.8f,
                        ),
                        radius = r * 0.8f, center = Offset(0f, size.height * 0.35f),
                    )
                },
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        ) {
            item(key = "header") {
                Header(
                    vm.creditsKnown, vm.creditLimit, vm.creditUsed, vm.creditsError,
                    onCreditsInfo = {
                        if (vm.creditsError != null) vm.toast(
                            "لإظهار الرصيد: ElevenLabs ← API Keys ← عدّل المفتاح وفعّل User: Read (وVoices: Read للأصوات)"
                        ) else vm.refreshCredits()
                    },
                ) { showSettings = true }
                Spacer(Modifier.height(14.dp))
            }
            vm.updateInfo?.let { info ->
                item(key = "update") {
                    UpdateBanner(info.versionName, info.notes, vm.updateProgress, startUpdate)
                    Spacer(Modifier.height(14.dp))
                }
            }
            item(key = "wave") {
                WaveCard(isPlaying = playingKey != null, levels = levels)
                Spacer(Modifier.height(14.dp))
            }
            item(key = "tab") {
                AnimatedContent(
                    targetState = vm.tab,
                    transitionSpec = { fadeIn(tween(240)) togetherWith fadeOut(tween(120)) },
                    label = "tab",
                ) { tab ->
                    Column(Modifier.fillMaxWidth()) {
                        when (tab) {
                            0 -> TtsTab(vm, playingKey, onRecord, onUpload)
                            1 -> SfxTab(vm)
                            2 -> MusicTab(vm)
                            3 -> StsTab(vm, playingKey, onRecord, onUpload)
                            4 -> SttTab(vm, playingKey, onRecord, onUpload)
                            5 -> IsoTab(vm, playingKey, onRecord, onUpload)
                            else -> MoreTab(vm, playingKey, onRecord, onPickMedia)
                        }
                        Spacer(Modifier.height(18.dp))
                    }
                }
            }
            item(key = "results_header") {
                Column(Modifier.fillMaxWidth()) {
                    ResultsHeader(vm.results.size, vm::clearResults)
                    Spacer(Modifier.height(8.dp))
                }
            }
            items(vm.results, key = { it.id }) { item ->
                val key = vm.resultKey(item)
                val playingThis = playingKey == key
                Column(Modifier.fillMaxWidth()) {
                    ResultCard(
                        item = item,
                        isPlaying = playingThis,
                        progress = if (playingThis) progress else 0f,
                        durationMs = if (playingThis) durationMs else 0,
                        onToggle = { item.file?.let { vm.audio.toggle(key, it.absolutePath) } },
                        onSeek = vm.audio::seekTo,
                        onDownload = { onDownload(item) },
                        onReuse = {
                            vm.reuse(item)
                            scope.launch { listState.animateScrollToItem(2) }
                        },
                        onShare = {
                            try { context.startActivity(vm.shareIntent(item)) }
                            catch (_: Exception) { vm.toast("تعذّرت المشاركة") }
                        },
                        onDelete = { vm.deleteResult(item) },
                        onOpen = {
                            item.file?.let { f ->
                                try {
                                    val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".files", f)
                                    context.startActivity(
                                        android.content.Intent(android.content.Intent.ACTION_VIEW)
                                            .setDataAndType(uri, com.sawti.studio.data.mimeOf(f).let { m -> if (m == "application/x-subrip") "text/plain" else m })
                                            .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    )
                                } catch (_: Exception) { vm.toast("لا يوجد تطبيق لفتح هذا الملف") }
                            }
                        },
                        onSrt = { vm.srtForResult(item) },
                    )
                    Spacer(Modifier.height(10.dp))
                }
            }
        }
    }

    if (showSettings) SettingsDialog(vm) { showSettings = false }

    vm.sharedAudio?.let { shared ->
        SharedAudioDialog(
            fileName = shared.label,
            playing = playingKey == "shared",
            onPlay = { vm.audio.toggle("shared", shared.file.absolutePath) },
            onPick = { tool ->
                if (playingKey == "shared") vm.audio.stop()
                vm.applyShared(tool)
                scope.launch { listState.animateScrollToItem(2) }
            },
            onDismiss = {
                if (playingKey == "shared") vm.audio.stop()
                vm.dismissShared()
            },
        )
    }
}

@Composable
private fun SharedAudioDialog(
    fileName: String,
    playing: Boolean,
    onPlay: () -> Unit,
    onPick: (Tool) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        title = { Text("وش تبغى تسوي بالمقطع؟", fontFamily = AppFonts.heading, color = TextMain) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Bg)
                        .border(1.dp, Border, RoundedCornerShape(12.dp))
                        .clickable(onClick = onPlay)
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        if (playing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                        contentDescription = null, tint = Gold,
                    )
                    Text(
                        fileName, color = TextMain, fontSize = 13.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp),
                    )
                }
                ShareOption(Icons.Rounded.RecordVoiceOver, "استنسخ الصوت", "اصنع صوتاً جديداً من هذا المقطع", Gold) { onPick(Tool.CLONE) }
                ShareOption(Icons.Rounded.Subtitles, "فرّغه إلى نص", "حوّل الكلام إلى نص مكتوب", Success) { onPick(Tool.STT) }
                ShareOption(Icons.Rounded.AutoFixHigh, "نقِّه من الضوضاء", "أزل الضجيج والموسيقى الخلفية", Color(0xFFFF8A65)) { onPick(Tool.ISO) }
                ShareOption(Icons.Rounded.SettingsVoice, "حوّله لصوت آخر", "نفس الكلام بصوت مختلف", Color(0xFF4FC3F7)) { onPick(Tool.STS) }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء", color = TextDim) } },
    )
}

@Composable
private fun ShareOption(icon: ImageVector, title: String, subtitle: String, color: Color, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(color.copy(alpha = 0.08f))
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(color.copy(alpha = 0.2f)),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, contentDescription = null, tint = color) }
        Column(Modifier.padding(start = 12.dp)) {
            Text(title, color = TextMain, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(subtitle, color = TextDim, fontSize = 12.sp)
        }
    }
}

@Composable
private fun SettingsDialog(vm: MainViewModel, onDismiss: () -> Unit) {
    var key by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        title = { Text("الإعدادات", fontFamily = AppFonts.heading, color = TextMain) },
        text = {
            Column {
                Text("مفتاح ElevenLabs الحالي:", color = TextDim, fontSize = 13.sp)
                Text(
                    vm.currentKeyMasked + if (vm.isCustomKey) "  (مخصّص)" else "  (افتراضي)",
                    color = Gold, fontSize = 13.sp,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it.trim() },
                    label = { Text("مفتاح جديد (sk_…)") },
                    singleLine = true,
                    visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton(onClick = { visible = !visible }) {
                            Icon(
                                if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = null, tint = TextDim,
                            )
                        }
                    },
                    colors = fieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                Text("يُحفظ المفتاح مشفّراً على جهازك فقط.", color = TextDim, fontSize = 11.sp)
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("الإصدار ${com.sawti.studio.BuildConfig.VERSION_NAME}", color = TextDim, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { vm.checkUpdate(manual = true) }, enabled = !vm.updateChecking) {
                        Text(if (vm.updateChecking) "جاري التحقق…" else "تحقق من التحديث", color = Gold)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { vm.saveKey(key); onDismiss() }, enabled = key.isNotBlank()) {
                Text("حفظ", color = if (key.isNotBlank()) Gold else TextDim)
            }
        },
        dismissButton = {
            Column {
                if (vm.isCustomKey) {
                    TextButton(onClick = { vm.resetKey(); onDismiss() }) {
                        Text("استعادة الافتراضي", color = Purple)
                    }
                }
                TextButton(onClick = onDismiss) { Text("إلغاء", color = TextDim) }
            }
        },
    )
}


@Composable
private fun UpdateBanner(version: String, notes: String, progress: Float?, onUpdate: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Brush.horizontalGradient(listOf(Gold.copy(alpha = 0.22f), Purple.copy(alpha = 0.18f))))
            .border(1.dp, Gold.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.SystemUpdate, contentDescription = null, tint = Gold)
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text("تحديث جديد متوفر", color = TextMain, fontWeight = FontWeight.Bold, fontFamily = AppFonts.heading)
                Text("الإصدار $version" + if (notes.isNotBlank()) " — $notes" else "", color = TextDim, fontSize = 12.sp, maxLines = 2)
            }
        }
        if (progress != null) {
            androidx.compose.material3.LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)),
                color = Gold, trackColor = Border, drawStopIndicator = {},
            )
            Text("جاري التنزيل… ${(progress * 100).toInt()}%", color = TextDim, fontSize = 12.sp)
        } else {
            GoldButton("حدّث الآن", "…", busy = false, onClick = onUpdate)
        }
    }
}
