package com.sawti.studio.wa

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sawti.studio.audio.AudioController
import com.sawti.studio.ui.AppFonts
import com.sawti.studio.ui.Bg
import com.sawti.studio.ui.Border
import com.sawti.studio.ui.CardBg
import com.sawti.studio.ui.Danger
import com.sawti.studio.ui.Gold
import com.sawti.studio.ui.GoldButton
import com.sawti.studio.ui.OnGold
import com.sawti.studio.ui.Purple
import com.sawti.studio.ui.SawtiTheme
import com.sawti.studio.ui.SmallOutlineButton
import com.sawti.studio.ui.Success
import com.sawti.studio.ui.TextDim
import com.sawti.studio.ui.TextMain
import com.sawti.studio.ui.fieldColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The panel opened from the floating bubble: listen, review, edit and send replies. */
class BubbleActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WaInbox.init(applicationContext)
        AppFonts.init(applicationContext)
        setContent {
            SawtiTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Panel(onClose = { finish() })
                }
            }
        }
    }
}

private fun statusLabel(s: String): Pair<String, Color> = when (s) {
    "waiting_file" -> "جاري جلب الفويس…" to Purple
    "transcribing" -> "جاري سماع الفويس…" to Purple
    "transcribed" -> "تم التفريغ" to Purple
    "thinking" -> "جاري كتابة الرد…" to Purple
    "speaking" -> "جاري تحويل الرد لصوت…" to Purple
    "ready" -> "الرد جاهز ✓" to Success
    "edited" -> "تم تعديل الرد" to Gold
    "no_file", "error" -> "يحتاج تدخل" to Danger
    "queued" -> "بانتظار فتح الجوال للإرسال" to Purple
    "sent_auto" -> "أُرسل تلقائياً ✓" to Success
    "ignored" -> "تم تجاهله" to TextDim
    else -> s to TextDim
}

@Composable
private fun Panel(onClose: () -> Unit) {
    val context = LocalContext.current
    val items by WaInbox.items.collectAsState()
    val audio = remember { AudioController(context) }
    val playing by audio.playing.collectAsState()
    DisposableEffect(Unit) { onDispose { audio.release() } }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(onClick = onClose),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.86f)
                .clip(RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                .background(Bg)
                .border(1.dp, Border, RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("ردود واتساب الصوتية", color = TextMain, fontFamily = AppFonts.heading, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    Text(if (WaInbox.watchPackage == WaInbox.PKG_BUSINESS) "واتساب الأعمال" else "واتساب", color = TextDim, fontSize = 12.sp)
                }
                SmallOutlineButton("آخر فويس", color = Gold) { WaInbox.takeLatestManually() }
                IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, null, tint = TextDim) }
            }
            Spacer(Modifier.height(10.dp))
            var crash by remember { mutableStateOf(WaInbox.lastCrash()) }
            crash?.let { c ->
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Danger.copy(alpha = 0.12f)).padding(10.dp),
                ) {
                    Text("آخر إغلاق مفاجئ للتطبيق (صوّرها وأرسلها):", color = Danger, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text(c.take(700), color = TextDim, fontSize = 10.sp, lineHeight = 14.sp)
                    SmallOutlineButton("مسح", color = TextDim) { WaInbox.clearCrash(); crash = null }
                }
                Spacer(Modifier.height(10.dp))
            }
            if (items.isEmpty()) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Text(
                        "لا توجد فويسات بعد.\nأي فويس يوصلك على واتساب يظهر هنا مع رد جاهز.",
                        color = TextDim, fontSize = 14.sp, lineHeight = 22.sp,
                    )
                }
            } else {
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(items, key = { it.id }) { item ->
                        ItemCard(
                            item, playing, audio,
                            onSend = {
                                (try { WaInbox.sendIntent(item) } catch (_: Exception) { null })?.let {
                                    audio.stop()
                                    try {
                                        context.startActivity(it)
                                        WaInbox.markSent(item.id)
                                        onClose()
                                    } catch (_: Exception) { }
                                }
                            },
                            onSendText = {
                                if (WaInbox.sendTextViaNotification(item.id, item.reply)) {
                                    if (WaInbox.replyMode == "text") WaInbox.markSent(item.id)
                                    android.widget.Toast.makeText(context, "أُرسل النص ✓", android.widget.Toast.LENGTH_SHORT).show()
                                } else {
                                    try {
                                        context.startActivity(WaInbox.textIntent(item))
                                        if (WaInbox.replyMode == "text") WaInbox.markSent(item.id)
                                        onClose()
                                    } catch (_: Exception) { }
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ItemCard(item: WaItem, playing: String?, audio: AudioController, onSend: () -> Unit, onSendText: () -> Unit) {
    val (label, color) = statusLabel(item.status)
    val busy = item.status in setOf("waiting_file", "transcribing", "thinking", "speaking")
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(CardBg)
            .border(1.dp, if (item.status == "ready") Success.copy(alpha = 0.6f) else Border, RoundedCornerShape(20.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(item.sender, color = TextMain, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                if (item.time > 0) Text(SimpleDateFormat("hh:mm a", Locale("ar")).format(Date(item.time)), color = TextDim, fontSize = 11.sp)
            }
            if (busy) CircularProgressIndicator(Modifier.size(16.dp), color = Purple, strokeWidth = 2.dp)
            Text("  $label", color = color, fontSize = 12.sp)
            if (item.sent) Text("  · أُرسل", color = Success, fontSize = 12.sp)
        }

        item.voiceFile?.let { f ->
            PlayRow("الفويس الأصلي", "in_${item.id}", playing, Purple) { audio.toggle("in_${item.id}", f.absolutePath) }
        }
        if (item.transcript.isNotBlank()) {
            Text(
                "«${item.transcript}»", color = TextMain.copy(alpha = 0.9f), fontSize = 14.sp, lineHeight = 21.sp,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Bg).padding(10.dp),
            )
        }
        item.error?.let { Text(it, color = if (item.status == "ignored") TextDim else Danger, fontSize = 13.sp) }
        if (item.status == "ignored") {
            SmallOutlineButton(
                if (WaInbox.replyScope == "all") "ردّ عليه على أي حال" else "أضفه للقائمة وردّ عليه",
                color = Gold,
            ) { WaInbox.allowAndAnswer(item.id) }
        }
        if (item.jid == null && item.status != "ignored" && !item.sent) {
            var pick by remember(item.id) { mutableStateOf(false) }
            val chats = remember(item.id) { WaInbox.knownChats() }
            Box {
                SmallOutlineButton("اختر المحادثة لإرسال الرد", color = Gold) { pick = true }
                androidx.compose.material3.DropdownMenu(pick, { pick = false }, containerColor = CardBg) {
                    if (chats.isEmpty()) androidx.compose.material3.DropdownMenuItem(
                        text = { Text("لا توجد محادثات محفوظة بعد", color = TextDim) }, onClick = { pick = false },
                    )
                    chats.forEach { (name, jid) ->
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text(name, color = TextMain) },
                            onClick = { WaInbox.setRecipient(item.id, name, jid); pick = false },
                        )
                    }
                }
            }
        }
        var showLog by remember(item.id) { mutableStateOf(false) }
        Text(
            if (showLog) "▾ إخفاء التفاصيل" else "▸ التفاصيل (${item.log.size})",
            color = TextDim, fontSize = 12.sp,
            modifier = Modifier.clickable { showLog = !showLog },
        )
        if (showLog) {
            Text(
                item.log.joinToString("\n"),
                color = TextDim, fontSize = 11.sp, lineHeight = 16.sp,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Bg).padding(8.dp),
            )
        }

        if (item.reply.isNotBlank() || item.status == "edited") {
            Text("الرد:", color = TextDim, fontSize = 12.sp)
            OutlinedTextField(
                value = item.reply,
                onValueChange = { WaInbox.editReply(item.id, it) },
                modifier = Modifier.fillMaxWidth(),
                colors = fieldColors(),
                shape = RoundedCornerShape(14.dp),
                maxLines = 6,
                enabled = !busy,
            )
        }
        item.replyFile?.let { f ->
            PlayRow("اسمع الرد", "out_${item.id}", playing, Gold) { audio.toggle("out_${item.id}", f.absolutePath) }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            when {
                item.status == "waiting_file" ->
                    SmallOutlineButton("أعد المحاولة", color = Gold) { WaInbox.process(item.id, "file") }
                item.status == "no_file" || (item.status == "error" && item.voiceFile == null) ->
                    SmallOutlineButton("أعد المحاولة", color = Gold) { WaInbox.process(item.id, "file") }
                item.status == "error" && item.transcript.isBlank() ->
                    SmallOutlineButton("أعد المحاولة", color = Gold) { WaInbox.process(item.id, "stt") }
                item.status == "error" || item.status == "transcribed" ->
                    SmallOutlineButton(if (item.status == "transcribed") "جهّز الرد" else "أعد المحاولة", color = Gold) { WaInbox.process(item.id, "ai") }
            }
            if (item.status == "edited" && WaInbox.replyMode != "text") SmallOutlineButton("حوّل التعديل لصوت", color = Gold) { WaInbox.process(item.id, "tts") }
            if (!busy && item.transcript.isNotBlank() && item.status != "transcribed") {
                SmallOutlineButton("رد مختلف", color = Purple) { WaInbox.process(item.id, "ai") }
            }
            Spacer(Modifier.weight(1f))
            SmallOutlineButton("تجاهل", color = TextDim) { WaInbox.dismiss(item.id) }
        }
        val mode = WaInbox.replyMode
        val canText = item.reply.isNotBlank() && item.status in setOf("ready", "edited", "queued", "sent_auto")
        val canVoice = item.replyFile != null && item.status in setOf("ready", "queued", "sent_auto")
        if ((mode == "text" || mode == "both") && canText) {
            if (mode == "text") {
                GoldButton(if (item.sent) "أرسل النص مرة ثانية" else "أرسل الرد نصاً", "…", busy = false, onClick = onSendText)
            } else {
                SmallOutlineButton("أرسل النص", color = Success, onClick = onSendText)
            }
        }
        if (mode != "text" && canVoice) {
            GoldButton(if (item.sent) "أرسل الصوت مرة ثانية" else "أرسل الصوت في واتساب", "…", busy = false, onClick = onSend)
        }
    }
}

@Composable
private fun PlayRow(label: String, key: String, playing: String?, color: Color, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Bg).clickable(onClick = onClick).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(34.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
            Icon(if (playing == key) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, null, tint = OnGold)
        }
        Text("  $label", color = TextMain, fontSize = 14.sp)
    }
}
