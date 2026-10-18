package com.example.eraysing.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.example.eraysing.ERayApp
import com.example.eraysing.data.QueueRow
import kotlinx.coroutines.launch

/** 예약 탭: 드래그로 순서 변경, 스와이프로 삭제, 전체 비우기, 파일에서 직접 추가 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun QueueScreen(app: ERayApp) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val q = app.queue
    val listState = rememberLazyListState()
    var draggingId by remember { mutableStateOf<Long?>(null) }
    var dragDelta by remember { mutableFloatStateOf(0f) }
    var confirmClear by remember { mutableStateOf(false) }
    var showPlaylists by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            val n = q.addFiles(uris)
            Toast.makeText(ctx, if (n > 0) "${n}곡 예약됨" else "파일을 추가하지 못했습니다", Toast.LENGTH_SHORT).show()
        }
    }

    // 드래그 중인 항목의 중심이 다른 항목 영역에 들어오면 자리를 바꾼다
    fun onDrag(dy: Float) {
        val id = draggingId ?: return
        dragDelta += dy
        val infos = listState.layoutInfo.visibleItemsInfo
        val me = infos.firstOrNull { it.key == id } ?: return
        val center = me.offset + me.size / 2f + dragDelta
        val target = infos.firstOrNull { it.key != id && center >= it.offset && center <= it.offset + it.size } ?: return
        q.move(me.index, target.index)
        dragDelta += (me.offset - target.offset) // 자리 이동으로 바뀐 기준 위치만큼 보정
    }

    if (showPlaylists) PlaylistSheet(app) { showPlaylists = false }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("예약 전체 비우기") },
            text = { Text("예약된 ${q.items.size}곡을 모두 지울까요?") },
            confirmButton = { TextButton(onClick = { q.clear(); confirmClear = false }) { Text("비우기") } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("취소") } }
        )
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("예약 ${q.items.size}곡", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            TextButton(enabled = q.items.isNotEmpty(), onClick = { confirmClear = true }) { Text("전체 비우기") }
        }
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                picker.launch(arrayOf("audio/midi", "audio/mid", "application/octet-stream", "*/*"))
            }) { Text("파일에서 추가") }
            OutlinedButton(onClick = { showPlaylists = true }) { Text("플레이리스트") }
        }

        app.playback.current?.let { now ->
            Text(
                "재생 중  ${now.title}" + if (now.singer.isNotEmpty()) " — ${now.singer}" else "",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }

        if (q.items.isEmpty()) {
            EmptyHint("예약된 곡이 없습니다.\n곡 목록에서 ＋ 를 누르거나 파일에서 추가하세요.")
        } else {
            LazyColumn(Modifier.fillMaxSize(), state = listState) {
                itemsIndexed(q.items, key = { _, r -> r.id }) { index, row ->
                    val dragged = draggingId == row.id
                    QueueItemRow(
                        index = index, row = row, dragged = dragged, dragDelta = dragDelta,
                        modifier = if (dragged) Modifier else Modifier.animateItemPlacement(),
                        onDragStart = { draggingId = row.id; dragDelta = 0f },
                        onDrag = { onDrag(it) },
                        onDragEnd = { draggingId = null; dragDelta = 0f; q.commit() },
                        onRemove = { q.remove(row) },
                        onPlayNow = { q.playNow(row) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueItemRow(
    index: Int, row: QueueRow, dragged: Boolean, dragDelta: Float, modifier: Modifier,
    onDragStart: () -> Unit, onDrag: (Float) -> Unit, onDragEnd: () -> Unit,
    onRemove: () -> Unit, onPlayNow: () -> Unit
) {
    val dismiss = rememberSwipeToDismissBoxState(confirmValueChange = { v ->
        if (v != SwipeToDismissBoxValue.Settled) { onRemove(); true } else false
    })
    SwipeToDismissBox(
        state = dismiss,
        modifier = modifier.zIndex(if (dragged) 1f else 0f).graphicsLayer { translationY = if (dragged) dragDelta else 0f },
        enableDismissFromStartToEnd = !dragged,
        enableDismissFromEndToStart = !dragged,
        backgroundContent = {
            Box(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.errorContainer).padding(horizontal = 20.dp),
                contentAlignment = if (dismiss.dismissDirection == SwipeToDismissBoxValue.StartToEnd)
                    Alignment.CenterStart else Alignment.CenterEnd
            ) { Icon(Icons.Default.Delete, contentDescription = "삭제", tint = MaterialTheme.colorScheme.onErrorContainer) }
        }
    ) {
        Surface(color = if (dragged) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.background) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${index + 1}", color = MaterialTheme.colorScheme.primary, modifier = Modifier.width(28.dp))
                Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                    Text(row.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val sub = listOfNotNull(
                        row.singer.takeIf { it.isNotEmpty() },
                        row.songNo?.let { "%05d".format(it) },
                        if (row.isTempCopy) "파일" else null
                    ).joinToString(" · ")
                    if (sub.isNotEmpty()) Text(
                        sub, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onPlayNow) {
                    Icon(Icons.Default.PlayArrow, contentDescription = "지금 재생", tint = MaterialTheme.colorScheme.primary)
                }
                // 드래그 핸들: 누른 채 위아래로 움직여 순서 변경
                Text(
                    "≡", fontSize = 26.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp).pointerInput(row.id) {
                        detectDragGestures(
                            onDragStart = { onDragStart() },
                            onDragEnd = { onDragEnd() },
                            onDragCancel = { onDragEnd() },
                            onDrag = { change, amount -> change.consume(); onDrag(amount.y) }
                        )
                    }
                )
            }
        }
    }
}
