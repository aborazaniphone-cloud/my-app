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
}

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
) {
    val c = toolColor(item.tool)
    val time = SimpleDateFormat("hh:mm a", Locale("ar")).format(Date(item.time))
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CardBg)
            .border(1.dp, if (isPlaying) Gold.copy(alpha = 0.7f) else Border, RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.clip(RoundedCornerShape(50)).background(c.copy(alpha = 0.18f))
                    .padding(horizontal = 10.dp, vertical = 3.dp)
            ) { Text(item.tool.label, color = c, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
            if (item.voiceName != null) Text(item.voiceName, color = TextMain, fontSize = 13.sp)
            Text(time, color = TextDim, fontSize = 12.sp, modifier = Modifier.weight(1f))
        }
        Text(item.text, color = TextMain.copy(alpha = 0.9f), fontSize = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)

        if (item.file != null) {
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

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (item.file != null) {
                SmallOutlineButton(
                    "تنزيل",
                    icon = { Icon(Icons.Rounded.Download, null, tint = Gold, modifier = Modifier.size(16.dp)) },
                    color = Gold,
                    onClick = onDownload,
                )
            }
            if (item.reusable) {
                SmallOutlineButton(
                    "استخدم النص مرة ثانية",
                    icon = { Icon(Icons.Rounded.Replay, null, tint = Purple, modifier = Modifier.size(16.dp)) },
                    onClick = onReuse,
                )
            }
        }
    }
}
