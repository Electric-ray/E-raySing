package com.example.eraysing.ui

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.eraysing.ERayApp
import com.example.eraysing.data.PlaylistSummary
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 플레이리스트 시트: 현재 예약 목록 저장 / 저장된 목록 불러오기(교체·뒤에 추가) / 이름 변경 / 삭제
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistSheet(app: ERayApp, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = app.playlists
    val q = app.queue

    var list by remember { mutableStateOf<List<PlaylistSummary>?>(null) }
    var saveDialog by remember { mutableStateOf(false) }
    var saveName by remember { mutableStateOf("") }
    var overwriteName by remember { mutableStateOf<String?>(null) }
    var loadTarget by remember { mutableStateOf<PlaylistSummary?>(null) }
    var renameTarget by remember { mutableStateOf<PlaylistSummary?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<PlaylistSummary?>(null) }

    fun toast(msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
    fun reload() { scope.launch { list = store.list() } }
    LaunchedEffect(Unit) { list = store.list() }

    fun doSave(name: String) {
        scope.launch {
            val r = store.saveCurrent(name, q.items.toList())
            toast(
                when {
                    r.saved == 0 -> "저장할 수 있는 곡이 없습니다"
                    r.skipped > 0 -> "‘$name’ 저장됨 (${r.saved}곡, 파일 없음 ${r.skipped}곡 제외)"
                    else -> "‘$name’ 저장됨 (${r.saved}곡)"
                }
            )
            reload()
        }
    }

    fun doLoad(p: PlaylistSummary, replace: Boolean) {
        scope.launch {
            val r = store.load(p.id, replace)
            toast(
                if (r.loaded == 0) "불러올 수 있는 곡이 없습니다 (파일 없음 ${r.missing}곡)"
                else "‘${p.name}’ ${r.loaded}곡 " + (if (replace) "불러옴" else "추가됨") +
                        if (r.missing > 0) " (파일 없음 ${r.missing}곡 제외)" else ""
            )
            if (r.loaded > 0) onDismiss()
        }
    }

    // 목록이 비어 있으면 묻지 않고 바로 불러온다. 이미 예약이 있으면 교체/추가 선택.
    fun requestLoad(p: PlaylistSummary) {
        if (q.items.isEmpty()) doLoad(p, replace = true) else loadTarget = p
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            Text("플레이리스트", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            Button(
                enabled = q.items.isNotEmpty(),
                onClick = { saveName = ""; saveDialog = true },
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (q.items.isEmpty()) "저장할 예약 곡이 없습니다" else "현재 예약 ${q.items.size}곡을 플레이리스트로 저장") }
            Spacer(Modifier.height(8.dp))
            HorizontalDivider()

            val l = list
            when {
                l == null -> {}
                l.isEmpty() -> EmptyHint("저장된 플레이리스트가 없습니다")
                else -> LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                    items(l, key = { it.id }) { p ->
                        PlaylistListItem(p, onClick = { requestLoad(p) },
                            onLoad = { requestLoad(p) },
                            onRename = { renameTarget = p; renameText = p.name },
                            onDelete = { deleteTarget = p })
                    }
                }
            }
        }
    }

    // ── 저장: 이름 입력 ──
    if (saveDialog) {
        AlertDialog(
            onDismissRequest = { saveDialog = false },
            title = { Text("플레이리스트 저장") },
            text = {
                OutlinedTextField(
                    value = saveName, onValueChange = { saveName = it }, singleLine = true,
                    label = { Text("이름") }, modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(enabled = saveName.isNotBlank(), onClick = {
                    val name = saveName.trim()
                    saveDialog = false
                    scope.launch { if (store.find(name) != null) overwriteName = name else doSave(name) }
                }) { Text("저장") }
            },
            dismissButton = { TextButton(onClick = { saveDialog = false }) { Text("취소") } }
        )
    }
    overwriteName?.let { name ->
        AlertDialog(
            onDismissRequest = { overwriteName = null },
            title = { Text("같은 이름이 있습니다") },
            text = { Text("‘$name’ 플레이리스트를 현재 예약 목록으로 덮어쓸까요?") },
            confirmButton = { TextButton(onClick = { overwriteName = null; doSave(name) }) { Text("덮어쓰기") } },
            dismissButton = { TextButton(onClick = { overwriteName = null }) { Text("취소") } }
        )
    }

    // ── 불러오기: 교체 / 뒤에 추가 ──
    loadTarget?.let { p ->
        AlertDialog(
            onDismissRequest = { loadTarget = null },
            title = { Text("‘${p.name}’ 불러오기") },
            text = { Text("현재 예약 ${q.items.size}곡이 있습니다. 어떻게 불러올까요?") },
            confirmButton = { TextButton(onClick = { loadTarget = null; doLoad(p, replace = true) }) { Text("목록 교체") } },
            dismissButton = {
                Row {
                    TextButton(onClick = { loadTarget = null }) { Text("취소") }
                    TextButton(onClick = { loadTarget = null; doLoad(p, replace = false) }) { Text("뒤에 추가") }
                }
            }
        )
    }

    // ── 이름 변경 ──
    renameTarget?.let { p ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("이름 변경") },
            text = {
                OutlinedTextField(
                    value = renameText, onValueChange = { renameText = it }, singleLine = true,
                    label = { Text("이름") }, modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(enabled = renameText.isNotBlank(), onClick = {
                    val n = renameText.trim()
                    renameTarget = null
                    scope.launch {
                        if (store.rename(p.id, n)) reload() else toast("같은 이름의 플레이리스트가 있습니다")
                    }
                }) { Text("변경") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("취소") } }
        )
    }

    // ── 삭제 확인 ──
    deleteTarget?.let { p ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("플레이리스트 삭제") },
            text = { Text("‘${p.name}’ (${p.cnt}곡)을 삭제할까요? 현재 예약 목록에는 영향이 없습니다.") },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    scope.launch { store.delete(p.id); reload() }
                }) { Text("삭제") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("취소") } }
        )
    }
}

@Composable
private fun PlaylistListItem(
    p: PlaylistSummary, onClick: () -> Unit,
    onLoad: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    val date = remember(p.createdAt) { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.KOREA).format(Date(p.createdAt)) }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${p.cnt}곡 · $date", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Box {
            TextButton(onClick = { menu = true }) { Text("⋮") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("불러오기") }, onClick = { menu = false; onLoad() })
                DropdownMenuItem(text = { Text("이름 변경") }, onClick = { menu = false; onRename() })
                DropdownMenuItem(text = { Text("삭제") }, onClick = { menu = false; onDelete() })
            }
        }
    }
}
