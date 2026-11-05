package com.ss2ux.mplater

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 앱이 죽으면 오류 내용을 저장해 두었다가 다음 실행 때 화면에 보여줌
        val crashPrefs = getSharedPreferences("prefs", Context.MODE_PRIVATE)
        val oldHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                crashPrefs.edit()
                    .putString("lastCrash", android.util.Log.getStackTraceString(e).take(3500))
                    .commit()
            } catch (ignored: Throwable) {
            }
            oldHandler?.uncaughtException(t, e)
        }
        setContent {
            // 테마 선택값은 저장해 두었다가 다음 실행에도 유지 (처음에는 블랙)
            var themeIdx by remember {
                mutableStateOf(
                    crashPrefs.getInt("theme", 0).coerceIn(0, ThemeMode.values().size - 1)
                )
            }
            MplaterTheme(ThemeMode.values()[themeIdx]) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = LocalAppColors.current.background
                ) {
                    AppScreen(themeIdx) { i ->
                        themeIdx = i
                        crashPrefs.edit().putInt("theme", i).apply()
                    }
                }
            }
        }
    }
}
