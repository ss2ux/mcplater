package com.ss2ux.mplater

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

enum class ThemeMode(val label: String) {
    BLACK("블랙"), GRAY("회색"), WHITE("화이트")
}

/** 앱 전체에서 쓰는 색 모음. 하드코딩 대신 LocalAppColors.current 로 가져다 씀 */
data class AppColors(
    val dark: Boolean,
    val background: Color,
    val surface: Color,        // 미니 플레이어 등
    val textPrimary: Color,
    val textSecondary: Color,
    val accent: Color,         // 재생 중인 곡 강조
    val placeholder: Color,    // 앨범아트가 없을 때 바탕
    val lyricCurrent: Color,   // 현재 자막 줄
    val lyricOther: Color,     // 나머지 자막 줄
    val errorBox: Color
)

fun colorsFor(mode: ThemeMode): AppColors = when (mode) {
    ThemeMode.BLACK -> AppColors(
        dark = true,
        background = Color(0xFF000000),
        surface = Color(0xFF1E1E1E),
        textPrimary = Color(0xFFFFFFFF),
        textSecondary = Color(0xFF9A9A9A),
        accent = Color(0xFF64B5F6),
        placeholder = Color(0xFF2A2A2A),
        lyricCurrent = Color(0xFFFFFFFF),
        lyricOther = Color(0xFF7A7A7A),
        errorBox = Color(0xFF4A1F1F)
    )
    ThemeMode.GRAY -> AppColors(
        dark = true,
        background = Color(0xFF2B2B2D),
        surface = Color(0xFF3A3A3D),
        textPrimary = Color(0xFFFFFFFF),
        textSecondary = Color(0xFFB0B0B0),
        accent = Color(0xFF64B5F6),
        placeholder = Color(0xFF4A4A4D),
        lyricCurrent = Color(0xFFFFFFFF),
        lyricOther = Color(0xFF8E8E93),
        errorBox = Color(0xFF5A2A2A)
    )
    ThemeMode.WHITE -> AppColors(
        dark = false,
        background = Color(0xFFFFFFFF),
        surface = Color(0xFFEDEDED),
        textPrimary = Color(0xFF111111),
        textSecondary = Color(0xFF888888),
        accent = Color(0xFF1565C0),
        placeholder = Color(0xFFDDDDDD),
        lyricCurrent = Color(0xFF1565C0),
        lyricOther = Color(0xFF777777),
        errorBox = Color(0xFFFFEBEE)
    )
}

val LocalAppColors = staticCompositionLocalOf { colorsFor(ThemeMode.WHITE) }

@Composable
fun MplaterTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val c = remember(mode) { colorsFor(mode) }
    val scheme = if (c.dark) {
        darkColorScheme(
            background = c.background,
            surface = c.background,
            onBackground = c.textPrimary,
            onSurface = c.textPrimary
        )
    } else {
        lightColorScheme(
            background = c.background,
            surface = c.background,
            onBackground = c.textPrimary,
            onSurface = c.textPrimary
        )
    }

    // 상태바/내비게이션바 색과 아이콘 밝기를 테마에 맞춤
    val view = LocalView.current
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        window.statusBarColor = c.background.toArgb()
        window.navigationBarColor = c.background.toArgb()
        val ic = WindowCompat.getInsetsController(window, view)
        ic.isAppearanceLightStatusBars = !c.dark
        ic.isAppearanceLightNavigationBars = !c.dark
    }

    CompositionLocalProvider(LocalAppColors provides c) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
