package com.nudge.reminders.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val SagePrimary = Color(0xFF4F7362)
val SageContainer = Color(0xFFDCE8E0)
val OnSageContainer = Color(0xFF172C22)

val StoneBackground = Color(0xFFF6F4EF)
val StoneSurface = Color(0xFFFFFFFF)
val StoneSurfaceVariant = Color(0xFFECE8E0)
val StoneInk = Color(0xFF1F2320)
val StoneMuted = Color(0xFF666E68)

val FollowUpAmber = Color(0xFFB56E1A)
val FollowUpAmberBg = Color(0xFFFAEDD7)

val UrgentCoral = Color(0xFFB34436)
val UrgentCoralBg = Color(0xFFFCE3DF)

private val LightColors = lightColorScheme(
    primary = SagePrimary,
    onPrimary = Color.White,
    primaryContainer = SageContainer,
    onPrimaryContainer = OnSageContainer,
    secondary = FollowUpAmber,
    onSecondary = Color.White,
    secondaryContainer = FollowUpAmberBg,
    onSecondaryContainer = Color(0xFF4D2B05),
    error = UrgentCoral,
    onError = Color.White,
    errorContainer = UrgentCoralBg,
    onErrorContainer = Color(0xFF4E1610),
    background = StoneBackground,
    onBackground = StoneInk,
    surface = StoneSurface,
    onSurface = StoneInk,
    surfaceVariant = StoneSurfaceVariant,
    onSurfaceVariant = StoneMuted,
    outline = Color(0xFFD5D0C7)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF9AC0AC),
    onPrimary = Color(0xFF162D22),
    primaryContainer = Color(0xFF2B4639),
    onPrimaryContainer = Color(0xFFD8E9DF),
    secondary = Color(0xFFE9B97C),
    onSecondary = Color(0xFF462705),
    secondaryContainer = Color(0xFF5A3B12),
    onSecondaryContainer = Color(0xFFFAE6C8),
    error = Color(0xFFF1A397),
    onError = Color(0xFF541710),
    errorContainer = Color(0xFF6A231B),
    onErrorContainer = Color(0xFFFFDAD4),
    background = Color(0xFF151816),
    onBackground = Color(0xFFE8EAE6),
    surface = Color(0xFF1D221F),
    onSurface = Color(0xFFE8EAE6),
    surfaceVariant = Color(0xFF2A302C),
    onSurfaceVariant = Color(0xFFABB4AD),
    outline = Color(0xFF3E4741)
)

private val NudgeTypography = Typography(
    headlineMedium = TextStyle(
        fontSize = 28.sp,
        lineHeight = 34.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.5).sp
    ),
    titleLarge = TextStyle(
        fontSize = 20.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.SemiBold
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Medium
    ),
    bodyLarge = TextStyle(
        fontSize = 15.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Normal
    ),
    bodyMedium = TextStyle(
        fontSize = 13.sp,
        lineHeight = 19.sp,
        fontWeight = FontWeight.Normal
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium
    )
)

@Composable
fun NudgeTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = NudgeTypography,
        content = content
    )
}
