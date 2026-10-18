package com.example.eraysing.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.example.eraysing.ERayApp
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.eraysing.data.Song

/**
 * 곡 한 줄: 제목 / 가수 · 곡번호 · 분류 · 가사.
 * - 탭: 바로 재생 / ＋ 버튼: 예약 추가 / 길게 누르기: 바로 재생 · 예약 추가 · 다음 곡으로 예약
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SongRow(app: ERayApp, song: Song, showSinger: Boolean = true) {
    val ctx = LocalContext.current
    var menu by remember { mutableStateOf(false) }

    fun reserve(next: Boolean) {
        val pos = app.queue.addSong(song, next)
        Toast.makeText(ctx, if (next) "다음 곡으로 예약: ${song.title}" else "예약 ${pos}번째: ${song.title}", Toast.LENGTH_SHORT).show()
    }

    Box {
        Row(
            Modifier.fillMaxWidth()
                .combinedClickable(onClick = { app.playback.play(song) }, onLongClick = { menu = true })
                .padding(start = 16.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(song.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val no = song.songNo?.let { "%05d".format(it) } ?: "번호없음"
                val parts = buildList {
                    if (showSinger && song.singer.isNotEmpty()) add(song.singer)
                    add(no)
                    add(song.category)
                    if (song.hasLyrics) add("가사")
                }
                Text(
                    parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = { reserve(next = false) }) {
                Icon(Icons.Default.Add, contentDescription = "예약 추가", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = { app.playback.play(song) }) {
                Icon(Icons.Default.PlayArrow, contentDescription = "바로 재생", tint = MaterialTheme.colorScheme.primary)
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("바로 재생") }, onClick = { menu = false; app.playback.play(song) })
            DropdownMenuItem(text = { Text("예약 추가") }, onClick = { menu = false; reserve(next = false) })
            DropdownMenuItem(text = { Text("다음 곡으로 예약") }, onClick = { menu = false; reserve(next = true) })
        }
    }
}
@Composable
fun EmptyHint(text: String) {
    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
}
