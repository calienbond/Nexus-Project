package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.data.model.ModelRole

val NexusShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(22.dp)
)

@Immutable
data class RoleAccentPalette(
    val main: Color,
    val coder: Color,
    val reasoning: Color,
    val custom: Color,
    val codeBackground: Color,
    val codeBorder: Color
) {
    fun forRole(role: ModelRole): Color = when (role) {
        ModelRole.MAIN -> main
        ModelRole.CODER -> coder
        ModelRole.REASONING -> reasoning
        ModelRole.CUSTOM -> custom
    }

    fun forRoleKey(key: String): Color = forRole(ModelRole.fromKey(key))
}

val LocalRoleAccents = staticCompositionLocalOf {
    RoleAccentPalette(
        main = RoleMainAmber,
        coder = RoleCoderCyan,
        reasoning = RoleReasoningViolet,
        custom = RoleCustomEmerald,
        codeBackground = Color(0xFF070A0F),
        codeBorder = Color(0xFF1F2B40)
    )
}

private val ForgeDarkColorScheme = darkColorScheme(
    primary = RoleCoderCyan,
    onPrimary = Color(0xFF04131A),
    primaryContainer = Color(0xFF0D2B36),
    onPrimaryContainer = Color(0xFFBDF4FF),
    secondary = RoleMainAmber,
    onSecondary = Color(0xFF1F1200),
    secondaryContainer = Color(0xFF33240A),
    onSecondaryContainer = Color(0xFFFFDFAA),
    tertiary = RoleReasoningViolet,
    onTertiary = Color(0xFF1A0D33),
    tertiaryContainer = Color(0xFF281D42),
    onTertiaryContainer = Color(0xFFE5DBFF),
    background = ObsidianBg,
    onBackground = InkPrimaryDark,
    surface = ObsidianSurface,
    onSurface = InkPrimaryDark,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = InkSecondaryDark,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceHigh,
    surfaceContainerHigh = ObsidianSurfaceHighest,
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutlineSubtle,
    error = StatusError,
    onError = Color(0xFF240008)
)

private val ForgeLightColorScheme = lightColorScheme(
    primary = RoleCoderCyanDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD5F5FB),
    onPrimaryContainer = Color(0xFF003640),
    secondary = RoleMainAmberDark,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFECC9),
    onSecondaryContainer = Color(0xFF3E2200),
    tertiary = RoleReasoningVioletDark,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFECE5FF),
    onTertiaryContainer = Color(0xFF26115B),
    background = PaperBg,
    onBackground = InkPrimaryLight,
    surface = PaperSurface,
    onSurface = InkPrimaryLight,
    surfaceVariant = PaperSurfaceHigh,
    onSurfaceVariant = InkSecondaryLight,
    surfaceContainerLowest = PaperSurface,
    surfaceContainerLow = PaperBg,
    surfaceContainer = PaperSurfaceHigh,
    surfaceContainerHigh = Color(0xFFDFE6F2),
    outline = PaperOutline,
    outlineVariant = Color(0xFFE3E8F2),
    error = Color(0xFFC62847),
    onError = Color.White
)

@Composable
fun LocalForgeTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) ForgeDarkColorScheme else ForgeLightColorScheme
    val roleAccents = if (darkTheme) {
        RoleAccentPalette(
            main = RoleMainAmber,
            coder = RoleCoderCyan,
            reasoning = RoleReasoningViolet,
            custom = RoleCustomEmerald,
            codeBackground = Color(0xFF070A0F),
            codeBorder = Color(0xFF1F2B40)
        )
    } else {
        RoleAccentPalette(
            main = RoleMainAmberDark,
            coder = RoleCoderCyanDark,
            reasoning = RoleReasoningVioletDark,
            custom = RoleCustomEmeraldDark,
            codeBackground = Color(0xFF101623),
            codeBorder = Color(0xFF28344B)
        )
    }

    CompositionLocalProvider(LocalRoleAccents provides roleAccents) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = NexusShapes,
            content = content
        )
    }
}
