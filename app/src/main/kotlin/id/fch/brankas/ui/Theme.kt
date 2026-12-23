package id.fch.brankas.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import id.fch.brankas.R
import id.fch.brankas.core.DocumentKind

@Immutable
class Palette(
    val ground: Color, val tray: Color, val core: Color, val ink: Color, val muted: Color,
    val accent: Color, val onAccent: Color, val danger: Color, val hairline: Color, val dark: Boolean,
)

private val Light = Palette(
    ground = Color(0xFFE4E9ED), tray = Color(0x0F16202B), core = Color(0xFFFBFCFD), ink = Color(0xFF16202B),
    muted = Color(0xFF566371), accent = Color(0xFF0B6157), onAccent = Color(0xFFFFFFFF),
    danger = Color(0xFFA8322A), hairline = Color(0x1416202B), dark = false,
)
private val Dark = Palette(
    ground = Color(0xFF121A21), tray = Color(0x0FFFFFFF), core = Color(0xFF222E38), ink = Color(0xFFE8EDF1),
    muted = Color(0xFF9FADB9), accent = Color(0xFF6CCBBB), onAccent = Color(0xFF0D211E),
    danger = Color(0xFFF29A91), hairline = Color(0x1AFFFFFF), dark = true,
)

val LocalPalette = staticCompositionLocalOf { Light }
val palette: Palette @Composable get() = LocalPalette.current

@Composable
fun BrankasTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalPalette provides if (dark) Dark else Light, content = content)

/** The colour of a card. Each account, and each kind of document, has its own. */
@Immutable
class Tone(val back: Color, val ink: Color)

private val white = Color(0xFFFFFFFF)
private val night = Color(0xFF16202B)
private val blue = Tone(Color(0xFF22638C), white)
private val green = Tone(Color(0xFF0B6157), white)
private val yellow = Tone(Color(0xFFE8B83C), night)
private val plum = Tone(Color(0xFF6B3A5B), white)
private val pink = Tone(Color(0xFFE3A3AC), night)
private val slate = Tone(Color(0xFF3C4B59), white)
private val sky = Tone(Color(0xFFA9CDE2), night)

private val accountTones = listOf(blue, yellow, green, pink, plum, sky)

fun accountTone(index: Int): Tone = if (index < 0) slate else accountTones[index % accountTones.size]

/** Close to the real thing: a KTP is light blue, an NPWP card yellow, a passport green. */
fun documentTone(kind: DocumentKind?): Tone = when (kind) {
    DocumentKind.KTP -> sky
    DocumentKind.KK -> blue
    DocumentKind.NPWP -> yellow
    DocumentKind.SIM -> pink
    DocumentKind.PASPOR, DocumentKind.BPJS -> green
    DocumentKind.REKENING, DocumentKind.AKTA -> plum
    else -> slate
}

val cardTone = slate

@OptIn(ExperimentalTextApi::class)
private fun face(file: Int, weight: Int) =
    Font(file, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))

/** Plus Jakarta Sans, drawn for the city of Jakarta. */
private val jakarta = FontFamily(listOf(400, 500, 600, 700).map { face(R.font.jakarta, it) })

/** Only for secrets, where 0 and O or l and 1 must not be confused. */
private val mono = FontFamily(face(R.font.mono, 400), face(R.font.mono, 500))

object Type {
    val display = TextStyle(fontFamily = jakarta, fontWeight = FontWeight.Bold, fontSize = 36.sp, lineHeight = 40.sp, letterSpacing = (-0.03).em)
    val title = TextStyle(fontFamily = jakarta, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.02).em)
    val strong = TextStyle(fontFamily = jakarta, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp, letterSpacing = (-0.005).em)
    val body = TextStyle(fontFamily = jakarta, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp)
    val small = TextStyle(fontFamily = jakarta, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp)
    val secret = TextStyle(fontFamily = mono, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 24.sp)
    val secretLarge = TextStyle(fontFamily = mono, fontWeight = FontWeight.Medium, fontSize = 24.sp, lineHeight = 34.sp)
}
