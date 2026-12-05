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
        if (granted && t != null) vm.startRecording(t)
        else if (!granted) vm.toast("يلزم السماح بالمايكروفون للتسجيل")
    }
    val onRecord: (Int) -> Unit = { t ->
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        ) vm.startRecording(t)
        else {
            pendingRecordTab = t
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    var pendingUploadTab by remember { mutableStateOf<Int?>(null) }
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
                            else -> IsoTab(vm, playingKey, onRecord, onUpload)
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
                    )
                    Spacer(Modifier.height(10.dp))
                }
            }
        }
    }

    if (showSettings) SettingsDialog(vm) { showSettings = false }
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
