package com.chow.pomegranate

import android.content.Intent
import android.os.Bundle
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.WindowCompat
import org.koin.android.ext.koin.androidContext

class MainActivity : ComponentActivity() {
    private val todayNavigation = TodayNavigation()

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == OPEN_TODAY) todayNavigation.open()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        WindowCompat.enableEdgeToEdge(window)
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && intent.action == OPEN_TODAY) todayNavigation.open()

        // 让系统启动窗口直接交给首页或数据库错误页，不绘制中间的空白帧。
        val decor = window.decorView
        var startupReady = false
        decor.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (!startupReady) return false
                decor.viewTreeObserver.removeOnPreDrawListener(this)
                return true
            }
        })
        setContent {
            App(
                platformKoinConfiguration = { androidContext(this@MainActivity) },
                onStartupReady = { startupReady = true },
                onThemeResolved = ::applyThemeToWindow,
                todayNavigation = todayNavigation,
                onTodayChanged = { TodayWidget.publish(applicationContext, it) },
            )
        }
    }

    /**
     * 应用内主题（浅色 / 深色 / 跟随系统）解析出来后同步给窗口。
     *
     * 只按系统深浅决定是不够的，应用内选深色而系统是浅色时会出现两个问题：
     *  - 窗口最底层仍是浅色，启动窗口、对话框和页面转场会闪一下白；
     *  - `WindowCompat.enableEdgeToEdge(window)` 按「系统浅色」把系统栏图标设成深色，
     *    压在纯黑界面上等于看不见（实测状态栏亮像素 0%）。
     */
    private fun applyThemeToWindow(background: Color, isDark: Boolean) {
        window.setBackgroundDrawable(background.toArgb().toDrawable())
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !isDark
            isAppearanceLightNavigationBars = !isDark
        }
    }
}

@Preview
@Composable
fun AppAndroidPreview() {
    App()
}
