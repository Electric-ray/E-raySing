package com.example.eraysing.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.eraysing.ERayApp
import com.example.nukedsc55.MidiFilePlayer
import kotlinx.coroutines.delay

/** 모든 화면 하단에 고정되는 미니 플레이어 (곡이 로드된 뒤에만 표시) */
@Composable
fun MiniPlayer(app: ERayApp, onOpen: () -> Unit) {
    val pb = app.playback
    val now = pb.current ?: return

    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(0L) }
    LaunchedEffect(pb.playState, now) {
        while (true) {
            pos = pb.positionMs; dur = pb.durationMs
            if (pb.playState != MidiFilePlayer.State.PLAYING) break
            delay(250)
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant, tonalElevation = 3.dp,
        modifier = Modifier.clickable(onClick = onOpen) // 탭하면 전체 재생 화면(가사)
    ) {
        Column {
            LinearProgressIndicator(
                progress = { if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f },
                modifier = Modifier.fillMaxWidth().height(2.dp)
            )
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(now.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val reserved = app.queue.items.size
                    val sub = listOf(now.singer.takeIf { it.isNotEmpty() }, if (reserved > 0) "예약 ${reserved}곡" else null)
                        .filterNotNull().joinToString(" · ").ifEmpty { pb.status }
                    Text(
                        sub, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                // 버튼이 4개라 좌우 여백을 줄여 곡 제목 자리를 확보한다
                val pad = PaddingValues(horizontal = 8.dp)
                TextButton(onClick = onOpen, contentPadding = pad) { Text("가사") }
                TextButton(onClick = { pb.togglePause() }, contentPadding = pad) {
                    Text(if (pb.playState == MidiFilePlayer.State.PLAYING) "일시정지" else "재생")
                }
                TextButton(onClick = { pb.stop() }, contentPadding = pad) { Text("정지") }
                TextButton(enabled = app.queue.items.isNotEmpty(), onClick = { app.queue.advance() }, contentPadding = pad) { Text("다음") }
            }
        }
    }
}
