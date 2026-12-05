package com.sawti.studio.ui

import android.annotation.SuppressLint
import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val Bg = Color(0xFF0F0C24)
val CardBg = Color(0xFF1B1738)
val CardBg2 = Color(0xFF221D45)
val CardTop = Color(0xFF221C48)
val GoldLight = Color(0xFFFFE07A)
val GoldDeep = Color(0xFFF5B42A)
val Border = Color(0xFF342D63)
val Purple = Color(0xFF8B7BFF)
val Gold = Color(0xFFFFCF3F)
val OnGold = Color(0xFF1A1530)
val TextMain = Color(0xFFF3F0FF)
val TextDim = Color(0xFFA9A3D1)
val Danger = Color(0xFFFF5A6E)
val Success = Color(0xFF4ADE9A)

/**
 * Fonts are loaded from res/font if present (the CI workflow downloads Reem Kufi and
 * IBM Plex Sans Arabic from the Google Fonts repo). If the files are missing the app
 * falls back to the system font instead of failing to build.
 */
object AppFonts {
    var heading: FontFamily = FontFamily.Default
        private set
    var body: FontFamily = FontFamily.Default
        private set

    @OptIn(ExperimentalTextApi::class)
    @SuppressLint("DiscouragedApi")
    fun init(context: Context) {
        val res = context.resources
        val pkg = context.packageName
        fun id(name: String) = res.getIdentifier(name, "font", pkg)

        val reem = id("reem_kufi")
        if (reem != 0) {
            heading = try {
                FontFamily(
                    Font(reem, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
                    Font(reem, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
                )
            } catch (_: Throwable) {
                FontFamily.Default
            }
        }

        val fonts = listOf(
            "ibm_plex_arabic_regular" to FontWeight.Normal,
            "ibm_plex_arabic_medium" to FontWeight.Medium,
            "ibm_plex_arabic_semibold" to FontWeight.SemiBold,
            "ibm_plex_arabic_bold" to FontWeight.Bold,
        ).mapNotNull { (n, w) -> id(n).takeIf { it != 0 }?.let { Font(it, w) } }
        if (fonts.isNotEmpty()) body = FontFamily(fonts)
    }
}

@Composable
fun SawtiTheme(content: @Composable () -> Unit) {
    val body = AppFonts.body
    val base = Typography()
    val typography = Typography(
        bodyLarge = base.bodyLarge.copy(fontFamily = body),
        bodyMedium = base.bodyMedium.copy(fontFamily = body),
        bodySmall = base.bodySmall.copy(fontFamily = body),
        labelLarge = base.labelLarge.copy(fontFamily = body, fontWeight = FontWeight.SemiBold),
        labelMedium = base.labelMedium.copy(fontFamily = body),
        labelSmall = base.labelSmall.copy(fontFamily = body),
        titleLarge = TextStyle(fontFamily = AppFonts.heading, fontWeight = FontWeight.Bold, fontSize = 22.sp),
        titleMedium = TextStyle(fontFamily = AppFonts.heading, fontWeight = FontWeight.Medium, fontSize = 17.sp),
        titleSmall = base.titleSmall.copy(fontFamily = body, fontWeight = FontWeight.SemiBold),
    )
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Gold,
            onPrimary = OnGold,
            secondary = Purple,
            onSecondary = Color.White,
            background = Bg,
            onBackground = TextMain,
            surface = CardBg,
            onSurface = TextMain,
            surfaceVariant = CardBg2,
            onSurfaceVariant = TextDim,
            outline = Border,
            error = Danger,
        ),
        typography = typography,
        content = content,
    )
}
