package com.sawti.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.SettingsVoice
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.remember
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Spellcheck
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material.icons.rounded.Translate
import com.sawti.studio.data.fileKind
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sawti.studio.data.ResultItem
import com.sawti.studio.data.Tool
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ResultsHeader(count: Int, onClear: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SectionTitle("النتائج")
        Text("  ($count)", color = TextDim, fontSize = 13.sp, modifier = Modifier.weight(1f))
        if (count > 0) {
            SmallOutlineButton(
                "مسح الكل",
                icon = { Icon(Icons.Rounded.DeleteSweep, null, tint = Danger, modifier = Modifier.size(16.dp)) },
                color = Danger,
                onClick = onClear,
            )
        }
    }
    if (count == 0) {
        Text(
            "لا توجد نتائج بعد. كل ما تصنعه سيظهر هنا.",
            color = TextDim, fontSize = 13.sp,
            modifier = Modifier.padding(vertical = 12.dp),
        )
    }
}

private fun toolColor(t: Tool) = when (t) {
    Tool.TTS -> Gold
    Tool.SFX -> Purple
    Tool.MUSIC -> androidx.compose.ui.graphics.Color(0xFFF06292)
    Tool.STS -> androidx.compose.ui.graphics.Color(0xFF4FC3F7)
    Tool.STT -> Success
    Tool.ISO -> androidx.compose.ui.graphics.Color(0xFFFF8A65)
    Tool.DIALOGUE -> androidx.compose.ui.graphics.Color(0xFFBA68C8)
    Tool.CLONE, Tool.DESIGN -> Gold
    Tool.DUB -> androidx.compose.ui.graphics.Color(0xFF4FC3F7)
    Tool.SRT -> Success
    Tool.DICT -> Purple
    Tool.IMAGE, Tool.VIDEO -> androidx.compose.ui.graphics.Color(0xFFF06292)
    Tool.AGENT, Tool.WA -> Success
}

private fun toolIcon(t: Tool): ImageVector = when (t) {
    Tool.TTS, Tool.CLONE -> Icons.Rounded.RecordVoiceOver
    Tool.SFX -> Icons.Rounded.GraphicEq
    Tool.MUSIC -> Icons.Rounded.MusicNote
    Tool.STS -> Icons.Rounded.SettingsVoice
    Tool.STT -> Icons.Rounded.Subtitles
    Tool.ISO -> Icons.Rounded.AutoFixHigh
    Tool.DIALOGUE -> Icons.Rounded.Forum
    Tool.DESIGN -> Icons.Rounded.AutoAwesome
    Tool.DUB -> Icons.Rounded.Translate
    Tool.SRT -> Icons.Rounded.ClosedCaption
    Tool.DICT -> Icons.Rounded.Spellcheck
    Tool.IMAGE -> Icons.Rounded.Image
    Tool.VIDEO -> Icons.Rounded.Movie
    Tool.AGENT, Tool.WA -> Icons.Rounded.SupportAgent
}

private fun decodeThumb(f: java.io.File): androidx.compose.ui.graphics.ImageBitmap? = try {
    val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeFile(f.absolutePath, o)
    var sample = 1
    while (o.outWidth / sample > 1400) sample *= 2
    android.graphics.BitmapFactory.decodeFile(f.absolutePath, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
        ?.asImageBitmap()
} catch (_: Throwable) { null }

private fun fmtMs(ms: Int): String {
    val s = ms / 1000
    return "%d:%02d".format(Locale.US, s / 60, s % 60)
}

@Composable
fun ResultCard(
    item: ResultItem,
    isPlaying: Boolean,
    progress: Float,
    durationMs: Int,
    onToggle: () -> Unit,
    onSeek: (Float) -> Unit,
    onDownload: () -> Unit,
    onReuse: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    onOpen: () -> Unit = {},
    onSrt: () -> Unit = {},
) {
    val c = toolColor(item.tool)
    val time = SimpleDateFormat("hh:mm a", Locale("ar")).format(Date(item.time))
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Brush.verticalGradient(listOf(CardTop, CardBg)))
            .border(1.dp, if (isPlaying) Gold.copy(alpha = 0.7f) else Border, RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(c.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) { Icon(toolIcon(item.tool), contentDescription = null, tint = c, modifier = Modifier.size(18.dp)) }
            Text(item.tool.label, color = c, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            if (item.voiceName != null) Text(item.voiceName, color = TextMain, fontSize = 13.sp)
            Text(time, color = TextDim, fontSize = 12.sp, modifier = Modifier.weight(1f))
            Box(
                Modifier.size(30.dp).clip(CircleShape).clickable(onClick = onDelete),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Close, contentDescription = "حذف", tint = TextDim, modifier = Modifier.size(18.dp)) }
        }
        Text(item.text, color = TextMain.copy(alpha = 0.9f), fontSize = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)

        val kind = fileKind(item.file)
        if (kind == "image" && item.file != null) {
            val bmp = remember(item.file) { decodeThumb(item.file) }
            if (bmp != null) {
                Image(
                    bmp, contentDescription = item.text,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp)
                        .clip(RoundedCornerShape(14.dp)).clickable(onClick = onOpen),
                )
            }
        }
        if (kind == "video") {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Bg)
                    .clickable(onClick = onOpen).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.PlayArrow, null, tint = Gold)
                Text("  افتح الفيديو", color = TextMain, fontWeight = FontWeight.Bold)
            }
        }
        if (kind == "audio" && item.file != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Bg)
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(38.dp).clip(CircleShape).background(Gold).clickable(onClick = onToggle),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (isPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "إيقاف" else "تشغيل",
                        tint = OnGold,
                    )
                }
                Slider(
                    value = if (isPlaying) progress else 0f,
                    onValueChange = { if (isPlaying) onSeek(it) },
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    colors = SliderDefaults.colors(
                        thumbColor = Gold, activeTrackColor = Gold, inactiveTrackColor = Border,
                    ),
                )
                Text(
                    if (isPlaying && durationMs > 0) fmtMs((progress * durationMs).toInt()) + " / " + fmtMs(durationMs) else "",
                    color = TextDim, fontSize = 11.sp,
                )
            }
        }

        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SmallOutlineButton(
                "مشاركة",
                icon = { Icon(Icons.Rounded.Share, null, tint = Success, modifier = Modifier.size(16.dp)) },
                color = Success,
                onClick = onShare,
            )
            if (item.file != null) {
                SmallOutlineButton(
                    "تنزيل",
                    icon = { Icon(Icons.Rounded.Download, null, tint = Gold, modifier = Modifier.size(16.dp)) },
                    color = Gold,
                    onClick = onDownload,
                )
            }
            if (fileKind(item.file) == "audio" && item.tool in setOf(Tool.TTS, Tool.DIALOGUE) && item.text.isNotBlank()) {
                SmallOutlineButton(
                    "SRT",
                    icon = { Icon(Icons.Rounded.ClosedCaption, null, tint = Purple, modifier = Modifier.size(16.dp)) },
                    onClick = onSrt,
                )
            }
            if (kind == "text" || kind == "video") {
                SmallOutlineButton(
                    "فتح",
                    icon = { Icon(Icons.Rounded.OpenInNew, null, tint = Purple, modifier = Modifier.size(16.dp)) },
                    onClick = onOpen,
                )
            }
            if (item.reusable) {
                SmallOutlineButton(
                    "استخدم النص",
                    icon = { Icon(Icons.Rounded.Replay, null, tint = Purple, modifier = Modifier.size(16.dp)) },
                    onClick = onReuse,
                )
            }
        }
    }
}
