package com.example.eraysing.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.example.eraysing.ERayApp
import com.example.eraysing.ui.AppRoot
import com.example.eraysing.ui.BackStack
import com.example.eraysing.ui.ERayTheme
import com.example.eraysing.ui.ToastHost

fun main() = application {
    val app = ERayApp()
    app.exitApp = { exitApplication() }
    LaunchedEffect(Unit) { app.init() }

    Window(
        onCloseRequest = { app.quit() },
        title = "E-raySing",
        state = rememberWindowState(size = DpSize(480.dp, 900.dp)),
        onKeyEvent = { e ->
            // Esc = Android 의 뒤로 가기
            if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) BackStack.dispatch() else false
        }
    ) {
        window.minimumSize = java.awt.Dimension(380, 600)
        ERayTheme {
            Surface {
                Box(Modifier.fillMaxSize()) {
                    AppRoot(app)
                    ToastHost(Modifier.fillMaxSize())
                }
            }
        }
    }
}
