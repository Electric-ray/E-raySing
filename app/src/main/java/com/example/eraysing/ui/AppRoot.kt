package com.example.eraysing.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import com.example.nukedsc55.MidiFilePlayer
import com.example.eraysing.ERayApp

private enum class Dest(val label: String) { SEARCH("검색"), QUEUE("예약"), SETTINGS("설정") }

/** 하단: 미니 플레이어 + 탭 내비게이션 (검색 · 예약 · 설정) */
@Composable
fun AppRoot(app: ERayApp) {
    var dest by rememberSaveable { mutableStateOf(Dest.SEARCH) }
    var showPlayer by rememberSaveable { mutableStateOf(false) }
    val holder = rememberSaveableStateHolder()

    // 노래(재생) 중에는 화면이 꺼지지 않게 (설정에서 끌 수 있음)
    val view = LocalView.current
    val keepOn = app.uiPrefs.keepScreenOn && app.playback.playState == MidiFilePlayer.State.PLAYING
    DisposableEffect(keepOn) {
        view.keepScreenOn = keepOn
        onDispose { view.keepScreenOn = false }
    }

    Box(Modifier.fillMaxSize()) {
    Scaffold(
        bottomBar = {
            Column {
                MiniPlayer(app) { showPlayer = true }
                NavigationBar {
                    Dest.values().forEach { d ->
                        NavigationBarItem(
                            selected = dest == d, onClick = { dest = d },
                            icon = {
                                val vec = when (d) {
                                    Dest.SEARCH -> Icons.Default.Search
                                    Dest.QUEUE -> Icons.AutoMirrored.Filled.List
                                    Dest.SETTINGS -> Icons.Default.Settings
                                }
                                if (d == Dest.QUEUE && app.queue.items.isNotEmpty()) {
                                    BadgedBox(badge = { Badge { Text("${app.queue.items.size}") } }) { Icon(vec, d.label) }
                                } else Icon(vec, d.label)
                            },
                            label = { Text(d.label) }
                        )
                    }
                }
            }
        }
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            // 탭을 떠나도 각 화면의 스크롤/입력 상태를 보관했다가 돌아오면 복원한다
            holder.SaveableStateProvider(dest.name) {
                when (dest) {
                    Dest.SEARCH -> SearchScreen(app)
                    Dest.QUEUE -> QueueScreen(app)
                    Dest.SETTINGS -> SettingsScreen(app)
                }
            }
        }
    }
    // 전체 재생 화면 (가사): 미니 플레이어를 탭하면 아래에서 올라온다
    AnimatedVisibility(
        visible = showPlayer && app.playback.current != null,
        enter = slideInVertically { it }, exit = slideOutVertically { it }
    ) {
        PlayerScreen(app, onClose = { showPlayer = false }, onOpenQueue = { showPlayer = false; dest = Dest.QUEUE })
    }
    }
}