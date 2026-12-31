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
    uiManifest: com.example.engine.UiManifest = com.example.engine.UiManifest(),
    content: @Composable () -> Unit
) {
    val accentPrimary = when (uiManifest.accentPreset.lowercase()) {
        "emerald" -> if (darkTheme) RoleCustomEmerald else RoleCustomEmeraldDark
        "amber" -> if (darkTheme) RoleMainAmber else RoleMainAmberDark
        "violet" -> if (darkTheme) RoleReasoningViolet else RoleReasoningVioletDark
        "cyan" -> if (darkTheme) RoleCoderCyan else RoleCoderCyanDark
        "rose" -> if (darkTheme) Color(0xFFFF6E8A) else Color(0xFFC62847)
        else -> if (darkTheme) RoleCoderCyan else RoleCoderCyanDark
    }
    val baseScheme = if (darkTheme) ForgeDarkColorScheme else ForgeLightColorScheme
    val colorScheme = if (uiManifest.accentPreset == "default") {
        baseScheme
    } else {
        baseScheme.copy(
            primary = accentPrimary,
            primaryContainer = accentPrimary.copy(alpha = if (darkTheme) 0.24f else 0.16f)
        )
    }
    val baseRadius = uiManifest.cornerRadiusDp.coerceIn(8, 28)
    val dynamicShapes = Shapes(
        extraSmall = RoundedCornerShape((baseRadius - 6).coerceAtLeast(4).dp),
        small = RoundedCornerShape((baseRadius - 4).coerceAtLeast(6).dp),
        medium = RoundedCornerShape(baseRadius.dp),
        large = RoundedCornerShape((baseRadius + 2).coerceAtMost(30).dp),
        extraLarge = RoundedCornerShape((baseRadius + 8).coerceAtMost(36).dp)
    )
    val scale = uiManifest.fontScale.coerceIn(0.85f, 1.25f)
    val dynamicTypography = if (scale == 1.0f) {
        Typography
    } else {
        Typography.copy(
            displaySmall = Typography.displaySmall.copy(fontSize = Typography.displaySmall.fontSize * scale, lineHeight = Typography.displaySmall.lineHeight * scale),
            headlineMedium = Typography.headlineMedium.copy(fontSize = Typography.headlineMedium.fontSize * scale, lineHeight = Typography.headlineMedium.lineHeight * scale),
            headlineSmall = Typography.headlineSmall.copy(fontSize = Typography.headlineSmall.fontSize * scale, lineHeight = Typography.headlineSmall.lineHeight * scale),
            titleLarge = Typography.titleLarge.copy(fontSize = Typography.titleLarge.fontSize * scale, lineHeight = Typography.titleLarge.lineHeight * scale),
            titleMedium = Typography.titleMedium.copy(fontSize = Typography.titleMedium.fontSize * scale, lineHeight = Typography.titleMedium.lineHeight * scale),
            titleSmall = Typography.titleSmall.copy(fontSize = Typography.titleSmall.fontSize * scale, lineHeight = Typography.titleSmall.lineHeight * scale),
            bodyLarge = Typography.bodyLarge.copy(fontSize = Typography.bodyLarge.fontSize * scale, lineHeight = Typography.bodyLarge.lineHeight * scale),
            bodyMedium = Typography.bodyMedium.copy(fontSize = Typography.bodyMedium.fontSize * scale, lineHeight = Typography.bodyMedium.lineHeight * scale),
            bodySmall = Typography.bodySmall.copy(fontSize = Typography.bodySmall.fontSize * scale, lineHeight = Typography.bodySmall.lineHeight * scale),
            labelLarge = Typography.labelLarge.copy(fontSize = Typography.labelLarge.fontSize * scale, lineHeight = Typography.labelLarge.lineHeight * scale),
            labelMedium = Typography.labelMedium.copy(fontSize = Typography.labelMedium.fontSize * scale, lineHeight = Typography.labelMedium.lineHeight * scale),
            labelSmall = Typography.labelSmall.copy(fontSize = Typography.labelSmall.fontSize * scale, lineHeight = Typography.labelSmall.lineHeight * scale)
        )
    }
    val roleAccents = if (darkTheme) {
        RoleAccentPalette(
            main = RoleMainAmber,
            coder = if (uiManifest.accentPreset == "default") RoleCoderCyan else accentPrimary,
            reasoning = RoleReasoningViolet,
            custom = RoleCustomEmerald,
            codeBackground = Color(0xFF070A0F),
            codeBorder = Color(0xFF1F2B40)
        )
    } else {
        RoleAccentPalette(
            main = RoleMainAmberDark,
            coder = if (uiManifest.accentPreset == "default") RoleCoderCyanDark else accentPrimary,
            reasoning = RoleReasoningVioletDark,
            custom = RoleCustomEmeraldDark,
            codeBackground = Color(0xFF101623),
            codeBorder = Color(0xFF28344B)
        )
    }

    CompositionLocalProvider(LocalRoleAccents provides roleAccents) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = dynamicTypography,
            shapes = dynamicShapes,
            content = content
        )
    }
}
