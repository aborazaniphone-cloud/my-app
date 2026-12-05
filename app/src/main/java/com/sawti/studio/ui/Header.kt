package com.sawti.studio.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sawti.studio.audio.AudioController
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun Header(
    creditsKnown: Boolean,
    limit: Long,
    used: Long,
    error: String?,
    onCreditsInfo: () -> Unit,
    onSettings: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFF2A2366), Color(0xFF17134A))))
                .border(1.dp, Gold.copy(alpha = 0.5f), RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(26.dp)) {
                val hs = listOf(0.35f, 0.7f, 1f, 0.6f, 0.85f, 0.4f)
                val gap = size.width / hs.size
                hs.forEachIndexed { i, h ->
                    val x = gap * i + gap / 2f
                    val len = size.height * h
                    drawLine(Gold, Offset(x, (size.height - len) / 2f), Offset(x, (size.height + len) / 2f),
                        strokeWidth = gap * 0.55f, cap = StrokeCap.Round)
                }
            }
        }
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text(
                buildAnnotatedString {
                    append("صوت")
                    withStyle(SpanStyle(color = Gold)) { append("ي") }
                },
                fontFamily = AppFonts.heading,
                fontWeight = FontWeight.Bold,
                fontSize = 30.sp,
                color = TextMain,
            )
            Text(
                "استوديو الصوت بالذكاء الاصطناعي",
                color = TextDim,
                fontSize = 13.sp,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Column(
            Modifier
                .width(132.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(CardBg)
                .border(1.dp, Border, RoundedCornerShape(14.dp))
                .clickable(onClick = onCreditsInfo)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("الرصيد المتبقي", color = TextDim, fontSize = 11.sp)
            if (creditsKnown && limit > 0) {
                val remaining = (limit - used).coerceAtLeast(0)
                val nf = NumberFormat.getIntegerInstance(Locale.US)
                Text(
                    "${nf.format(remaining)} حرف",
                    color = Gold,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                )
                LinearProgressIndicator(
                    progress = { remaining.toFloat() / limit.toFloat() },
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)),
                    color = Gold,
                    trackColor = Border,
                    drawStopIndicator = {},
                )
            } else {
                Text(error ?: "…", color = if (error != null) Danger else TextDim, fontSize = 11.sp, lineHeight = 14.sp)
            }
        }
        IconButton(onClick = onSettings) {
            Icon(Icons.Rounded.Settings, contentDescription = "الإعدادات", tint = TextDim)
        }
    }
}

/** 48 rounded bars; idles softly, reacts to Visualizer levels while something plays. */
@Composable
fun WaveCard(isPlaying: Boolean, levels: FloatArray?) {
    val transition = rememberInfiniteTransition(label = "wave")
    val t by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(4000, easing = LinearEasing), RepeatMode.Restart),
        label = "t",
    )
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(CardBg)
            .border(1.dp, Border, RoundedCornerShape(20.dp))
            .padding(horizontal = 14.dp, vertical = 14.dp),
    ) {
        Canvas(Modifier.fillMaxWidth().height(84.dp).padding(top = 18.dp)) {
            val n = AudioController.BARS
            val gap = size.width / n
            val stroke = gap * 0.55f
            val mid = size.height / 2f
            for (i in 0 until n) {
                val idle = 0.10f + 0.14f * ((sin(t + i * 0.32f) + 1f) / 2f)
                val amp = when {
                    !isPlaying -> idle
                    levels != null -> (0.06f + levels[i] * 0.94f)
                    else -> 0.2f + 0.7f * abs(sin(t * 3f + i * 0.45f) * cos(t * 1.7f + i * 0.21f))
                }.coerceIn(0.05f, 1f)
                val h = amp * (size.height - stroke)
                val x = gap * i + gap / 2f
                val c = lerp(Purple, Gold, (i / (n - 1f)).let { 1f - abs(it * 2f - 1f) })
                drawLine(
                    color = c,
                    start = Offset(x, mid - h / 2f),
                    end = Offset(x, mid + h / 2f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
            }
        }
        Row(
            Modifier
                .align(Alignment.TopStart)
                .clip(RoundedCornerShape(50))
                .background(if (isPlaying) Gold.copy(alpha = 0.18f) else Purple.copy(alpha = 0.15f))
                .padding(horizontal = 10.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(7.dp).clip(RoundedCornerShape(50))
                    .background(if (isPlaying) Gold else Success)
            )
            Text(
                if (isPlaying) "  ▶ يشتغل" else "  جاهز",
                color = if (isPlaying) Gold else TextMain,
                fontSize = 12.sp,
            )
        }
    }
}
