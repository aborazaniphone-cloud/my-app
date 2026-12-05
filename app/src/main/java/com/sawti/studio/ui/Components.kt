package com.sawti.studio.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.verticalGradient(listOf(CardTop, CardBg)))
            .border(1.dp, Brush.verticalGradient(listOf(Border, Border.copy(alpha = 0.4f))), RoundedCornerShape(22.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, style = MaterialTheme.typography.titleMedium, color = TextMain)
}

@Composable
fun GoldButton(
    text: String,
    busyText: String,
    busy: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val active = enabled && !busy
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(
                if (active) Brush.horizontalGradient(listOf(GoldLight, Gold, GoldDeep))
                else SolidColor(Gold.copy(alpha = if (busy) 0.55f else 0.28f))
            )
            .clickable(enabled = active, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(18.dp), color = OnGold, strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
            }
            Text(
                if (busy) busyText else text,
                color = OnGold.copy(alpha = if (active || busy) 1f else 0.6f),
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                fontFamily = AppFonts.heading,
            )
        }
    }
}

/** Icon badge + title + one-line description at the top of each tab. */
@Composable
fun TabIntro(icon: ImageVector, title: String, subtitle: String) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Brush.linearGradient(listOf(Purple.copy(alpha = 0.45f), Gold.copy(alpha = 0.25f)))),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, contentDescription = null, tint = Gold) }
        Column(Modifier.padding(start = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = TextMain)
            Text(subtitle, color = TextDim, fontSize = 12.sp)
        }
    }
}

/** Two-option segmented control. */
@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Bg)
            .border(1.dp, Border, RoundedCornerShape(16.dp))
            .padding(4.dp),
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (on) Brush.horizontalGradient(listOf(Purple, Purple.copy(alpha = 0.7f))) else SolidColor(Color.Transparent))
                    .clickable { onSelect(i) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (on) Color.White else TextDim, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        }
    }
}

@Composable
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = TextMain, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = OnGold,
                checkedTrackColor = Gold,
                uncheckedThumbColor = TextDim,
                uncheckedTrackColor = Bg,
                uncheckedBorderColor = Border,
            ),
        )
    }
}

@Composable
fun Pill(
    text: String,
    selected: Boolean = false,
    color: Color = Purple,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) color.copy(alpha = 0.25f) else CardBg2)
            .border(1.dp, if (selected) color else Border, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(text, color = if (selected) TextMain else TextDim, fontSize = 13.sp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PresetRow(presets: List<Pair<String, String>>, onPick: (String) -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        presets.forEach { (label, value) -> Pill(label) { onPick(value) } }
    }
}

@Composable
fun PromptBox(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    maxChars: Int = 5000,
    minLines: Int = 4,
) {
    Column {
        OutlinedTextField(
            value = value,
            onValueChange = { if (it.length <= maxChars) onChange(it) },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(placeholder, color = TextDim.copy(alpha = 0.6f)) },
            minLines = minLines,
            maxLines = 10,
            shape = RoundedCornerShape(14.dp),
            textStyle = MaterialTheme.typography.bodyLarge,
            colors = fieldColors(),
            trailingIcon = if (value.isNotEmpty()) {
                {
                    IconButton(onClick = { onChange("") }) {
                        Icon(Icons.Rounded.Close, contentDescription = "مسح", tint = TextDim)
                    }
                }
            } else null,
        )
        Row(Modifier.fillMaxWidth().padding(top = 4.dp, start = 4.dp, end = 4.dp)) {
            Text(
                "${value.length} / $maxChars حرف",
                color = TextDim,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Purple,
    unfocusedBorderColor = Border,
    focusedTextColor = TextMain,
    unfocusedTextColor = TextMain,
    cursorColor = Gold,
    focusedContainerColor = Bg,
    unfocusedContainerColor = Bg,
    disabledTextColor = TextMain.copy(alpha = 0.75f),
    disabledContainerColor = Bg,
    disabledBorderColor = Border,
)

@Composable
fun LabeledSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    display: String,
    steps: Int = 0,
    hint: String? = null,
    onChange: (Float) -> Unit,
) {
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = TextMain, fontSize = 14.sp, modifier = Modifier.weight(1f))
            Text(display, color = Gold, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = Gold,
                activeTrackColor = Purple,
                inactiveTrackColor = Border,
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent,
            ),
        )
        if (hint != null) Text(hint, color = TextDim, fontSize = 11.sp)
    }
}

@Composable
fun SmallOutlineButton(
    text: String,
    icon: (@Composable () -> Unit)? = null,
    color: Color = Purple,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .border(BorderStroke(1.dp, if (enabled) color.copy(alpha = 0.7f) else Border), RoundedCornerShape(12.dp))
            .background(color.copy(alpha = if (enabled) 0.10f else 0.03f))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        icon?.invoke()
        Text(text, color = if (enabled) TextMain else TextDim, fontSize = 13.sp)
    }
}
