package space.sgu.next.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import space.sgu.next.R

object NamiColors {
    val Ink = Color(0xFF141413)
    val Bg = Color(0xFFFAF9F7)
    val SurfaceMuted = Color(0xFFF3F2EE)
    val Card = Color(0xFFFFFFFF)
    val Line = Color(0xFFE6E5E0)
    val Sub = Color(0xFF8A8984)
    val Pill = Color(0xFFF0EFEA)
    val Accent = Color(0xFFD97757)
    val AccentSoft = Color(0xFFF7E3DA)
    val Danger = Color(0xFFC0392B)
}

private val NamiLightScheme = lightColorScheme(
    primary = NamiColors.Ink,
    onPrimary = Color.White,
    primaryContainer = NamiColors.Pill,
    onPrimaryContainer = NamiColors.Ink,
    secondary = NamiColors.Accent,
    onSecondary = Color.White,
    secondaryContainer = NamiColors.AccentSoft,
    onSecondaryContainer = Color(0xFF5A2414),
    tertiary = NamiColors.Accent,
    background = NamiColors.Bg,
    onBackground = NamiColors.Ink,
    surface = NamiColors.Bg,
    onSurface = NamiColors.Ink,
    surfaceVariant = NamiColors.Pill,
    onSurfaceVariant = NamiColors.Sub,
    surfaceContainerLowest = NamiColors.Card,
    surfaceContainerLow = NamiColors.Card,
    surfaceContainer = NamiColors.Bg,
    surfaceContainerHigh = NamiColors.SurfaceMuted,
    surfaceContainerHighest = Color(0xFFECEBE6),
    outline = Color(0xFFD9D8D2),
    outlineVariant = NamiColors.Line,
    error = NamiColors.Danger,
)

val PretendardFont = FontFamily(
    Font(R.font.pretendardgov_regular, FontWeight.Normal),
    Font(R.font.pretendardgov_medium, FontWeight.Medium),
    Font(R.font.pretendardgov_semibold, FontWeight.SemiBold),
    Font(R.font.pretendardgov_bold, FontWeight.Bold),
    Font(R.font.pretendardgov_extrabold, FontWeight.ExtraBold),
)

private fun TextStyle.withPretendard(): TextStyle = copy(fontFamily = PretendardFont)

private val NamiTypography = Typography().run {
    copy(
        displayLarge = displayLarge.withPretendard(),
        displayMedium = displayMedium.withPretendard(),
        displaySmall = displaySmall.withPretendard(),
        headlineLarge = headlineLarge.withPretendard(),
        headlineMedium = headlineMedium.withPretendard().copy(fontWeight = FontWeight.Bold),
        headlineSmall = headlineSmall.withPretendard().copy(fontWeight = FontWeight.Bold),
        titleLarge = titleLarge.withPretendard().copy(fontWeight = FontWeight.Bold, fontSize = 20.sp),
        titleMedium = titleMedium.withPretendard().copy(fontWeight = FontWeight.SemiBold, fontSize = 17.sp),
        titleSmall = titleSmall.withPretendard().copy(fontWeight = FontWeight.SemiBold),
        bodyLarge = bodyLarge.withPretendard().copy(fontSize = 16.sp, lineHeight = 24.sp),
        bodyMedium = bodyMedium.withPretendard().copy(fontSize = 14.sp, lineHeight = 21.sp),
        bodySmall = bodySmall.withPretendard().copy(fontSize = 12.sp, lineHeight = 17.sp),
        labelLarge = labelLarge.withPretendard().copy(fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
        labelMedium = labelMedium.withPretendard(),
        labelSmall = labelSmall.withPretendard(),
    )
}

@Composable
fun NamiTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = NamiLightScheme,
        typography = NamiTypography,
        content = content,
    )
}
