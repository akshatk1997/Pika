package com.example.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily

import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import com.example.model.ThemeMode

private val FeatherDarkColorScheme = darkColorScheme(
  primary = FeatherTealDark,
  onPrimary = FeatherOnTealDark,
  primaryContainer = FeatherTealContainerDark,
  onPrimaryContainer = FeatherOnTealContainerDark,
  secondary = FeatherMintDark,
  background = FeatherBgDark,
  surface = FeatherSurfaceDark,
  surfaceVariant = FeatherSurfaceVariantDark,
  onBackground = FeatherOnSurfaceDark,
  onSurface = FeatherOnSurfaceDark,
  onSurfaceVariant = FeatherOnSurfaceVariantDark,
  outline = FeatherOutlineDark,
  error = FeatherDangerRed
)

private val FeatherLightColorScheme = lightColorScheme(
  primary = FeatherTealLight,
  onPrimary = FeatherOnTealLight,
  primaryContainer = FeatherTealContainerLight,
  onPrimaryContainer = FeatherOnTealContainerLight,
  secondary = FeatherMintLight,
  background = FeatherBgLight,
  surface = FeatherSurfaceLight,
  surfaceVariant = FeatherSurfaceVariantLight,
  onBackground = FeatherOnSurfaceLight,
  onSurface = FeatherOnSurfaceLight,
  onSurfaceVariant = FeatherOnSurfaceVariantLight,
  outline = FeatherOutlineLight,
  error = FeatherDangerRed
)

val NothingDarkColorScheme = darkColorScheme(
  primary = Color(0xFFD71921),
  onPrimary = Color.White,
  primaryContainer = Color(0xFF2B090C),
  onPrimaryContainer = Color(0xFFFFDAD8),
  secondary = Color(0xFFE4E4E7),
  onSecondary = Color(0xFF09090B),
  background = Color(0xFF000000),
  surface = Color(0xFF0D0D0D),
  surfaceVariant = Color(0xFF18181B),
  onBackground = Color(0xFFF4F4F5),
  onSurface = Color(0xFFF4F4F5),
  onSurfaceVariant = Color(0xFFA1A1AA),
  outline = Color(0xFF27272A),
  error = FeatherDangerRed
)

val NothingLightColorScheme = lightColorScheme(
  primary = Color(0xFFD71921),
  onPrimary = Color.White,
  primaryContainer = Color(0xFFFFDAD8),
  onPrimaryContainer = Color(0xFF410004),
  secondary = Color(0xFF27272A),
  onSecondary = Color.White,
  background = Color(0xFFF4F4F5),
  surface = Color(0xFFFFFFFF),
  surfaceVariant = Color(0xFFE4E4E7),
  onBackground = Color(0xFF09090B),
  onSurface = Color(0xFF09090B),
  onSurfaceVariant = Color(0xFF52525B),
  outline = Color(0xFFD4D4D8),
  error = FeatherDangerRed
)

val LocalReduceMotion = staticCompositionLocalOf { false }

fun isReducedMotionEnabled(context: Context): Boolean {
  return try {
    val scale = Settings.Global.getFloat(
      context.contentResolver,
      Settings.Global.ANIMATOR_DURATION_SCALE,
      1.0f
    )
    scale == 0.0f
  } catch (_: Throwable) {
    false
  }
}

@Composable
fun FeatherTheme(
  themeMode: ThemeMode = ThemeMode.SYSTEM,
  dynamicColor: Boolean = false,
  nothingThemeEnabled: Boolean = false,
  resolvedDarkTheme: Boolean? = null,
  content: @Composable () -> Unit
) {
  val context = LocalContext.current
  val darkTheme = resolvedDarkTheme ?: when (themeMode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.DARK -> true
    ThemeMode.LIGHT -> false
  }
  val colorScheme = when {
    nothingThemeEnabled -> if (darkTheme) NothingDarkColorScheme else NothingLightColorScheme
    dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
      try {
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
      } catch (_: Throwable) {
        if (darkTheme) FeatherDarkColorScheme else FeatherLightColorScheme
      }
    }
    darkTheme -> FeatherDarkColorScheme
    else -> FeatherLightColorScheme
  }
  val reduceMotion = remember(context) { isReducedMotionEnabled(context) }
  val typography = remember(nothingThemeEnabled) {
    if (!nothingThemeEnabled) {
      FeatherTypography
    } else {
      FeatherTypography.copy(
        displayLarge = FeatherTypography.displayLarge.copy(fontFamily = FontFamily.Monospace),
        displayMedium = FeatherTypography.displayMedium.copy(fontFamily = FontFamily.Monospace),
        displaySmall = FeatherTypography.displaySmall.copy(fontFamily = FontFamily.Monospace),
        headlineLarge = FeatherTypography.headlineLarge.copy(fontFamily = FontFamily.Monospace),
        headlineMedium = FeatherTypography.headlineMedium.copy(fontFamily = FontFamily.Monospace),
        headlineSmall = FeatherTypography.headlineSmall.copy(fontFamily = FontFamily.Monospace),
        titleLarge = FeatherTypography.titleLarge.copy(fontFamily = FontFamily.Monospace),
        titleMedium = FeatherTypography.titleMedium.copy(fontFamily = FontFamily.Monospace),
        titleSmall = FeatherTypography.titleSmall.copy(fontFamily = FontFamily.Monospace),
        bodyLarge = FeatherTypography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
        bodyMedium = FeatherTypography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
        bodySmall = FeatherTypography.bodySmall.copy(fontFamily = FontFamily.Monospace),
        labelLarge = FeatherTypography.labelLarge.copy(fontFamily = FontFamily.Monospace),
        labelMedium = FeatherTypography.labelMedium.copy(fontFamily = FontFamily.Monospace),
        labelSmall = FeatherTypography.labelSmall.copy(fontFamily = FontFamily.Monospace)
      )
    }
  }

  CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
    MaterialTheme(
      colorScheme = colorScheme,
      typography = typography,
      content = content
    )
  }
}
