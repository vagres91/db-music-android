package com.alchemia.dbmusic.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.alchemia.dbmusic.R

/** Dark / light values are the desktop ones (styles.css). */
object T {
    var dark by mutableStateOf(true)
    private fun d(dark: Long, light: Long) = Color(if (T.dark) dark else light)
    val bg get() = d(0xFF0A0B0F, 0xFFF4F5F9)
    val panel get() = d(0xFF14161E, 0xFFFFFFFF)
    val panel2 get() = d(0xFF1A1D27, 0xFFECEEF5)
    val line get() = d(0xFF232734, 0xFFE0E3EE)
    val line2 get() = d(0xFF2E3342, 0xFFCFD4E3)
    val text get() = d(0xFFECEDF2, 0xFF14161E)
    val muted get() = d(0xFF8A8FA0, 0xFF596077)
    val dim get() = d(0xFF5D6273, 0xFF8B91A5)
    /** Foreground on the full player: white in dark mode, ink in light mode. */
    val fg get() = d(0xFFFFFFFF, 0xFF14161E)
    val fgInv get() = d(0xFF0A0B0F, 0xFFFFFFFF)
    val accent = Color(0xFFFF5B37)
    val green = Color(0xFF22C58B)
    val red = Color(0xFFE5484D)
    /** The five DotBase "worlds" — used for artwork placeholders. */
    val worlds = listOf(Color(0xFFFF5B37), Color(0xFF8B4AF0), Color(0xFF2F93D6), Color(0xFF19C0E6), Color(0xFF5D67EE))

    fun stableHash(s: String): Int {
        var h = 7
        for (c in s) h = (h * 31 + c.code) and 0x7fffffff
        return h
    }
}

val DM = FontFamily(
    Font(R.font.dmsans_regular, FontWeight.Normal),
    Font(R.font.dmsans_medium, FontWeight.Medium),
    Font(R.font.dmsans_semibold, FontWeight.SemiBold),
    Font(R.font.dmsans_bold, FontWeight.Bold),
    Font(R.font.dmsans_extrabold, FontWeight.ExtraBold),
)

val W4 = FontWeight.Normal
val W5 = FontWeight.Medium
val W6 = FontWeight.SemiBold
val W7 = FontWeight.Bold
val W8 = FontWeight.ExtraBold

/** DM Sans, the desktop DotBase font. */
fun dm(size: Float, weight: FontWeight = W4, tracking: Float = 0f, mono: Boolean = false) = TextStyle(
    fontFamily = DM, fontSize = size.sp, fontWeight = weight, letterSpacing = tracking.sp,
    fontFeatureSettings = if (mono) "tnum" else null,
    platformStyle = PlatformTextStyle(includeFontPadding = false),
)

fun Color.mix(other: Color, amount: Float): Color = Color(
    red + (other.red - red) * amount, green + (other.green - green) * amount, blue + (other.blue - blue) * amount, 1f,
)
