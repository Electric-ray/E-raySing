package com.example.eraysing.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.eraysing.ERayApp
import com.example.eraysing.data.Hangul
import com.example.eraysing.data.IndexGroups
import com.example.eraysing.data.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class SingerItem(val name: String, val cnt: Int, val group: String)

/** 가수 목록(가나다 → 영문 → #) + 초성 점프 바. 가수를 고르면 그 가수의 곡 목록. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SingerTab(app: ERayApp) {
    val cachedSingers = app.libraryCache.singers?.takeIf { it.first == app.dbVersion }?.second
    var singers by remember { mutableStateOf(cachedSingers ?: emptyList()) }
    var loaded by remember { mutableStateOf(cachedSingers != null) }
    // 가수 상세로 들어갔다 나와도 선택/검색어/스크롤 위치가 유지되도록 early return 보다 위에서 보관한다
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var filter by rememberSaveable { mutableStateOf("") }
    val groupedState = rememberLazyListState()
    val filteredState = rememberLazyListState()

    LaunchedEffect(app.dbVersion) {
        val c = app.libraryCache.singers
        if (c != null && c.first == app.dbVersion) { singers = c.second; loaded = true; return@LaunchedEffect }
        val list = withContext(Dispatchers.Default) {
            app.db.songDao().singers()
                .map { SingerItem(it.singer, it.cnt, IndexGroups.of(it.singer)) }
                .sortedWith(compareBy({ IndexGroups.order(it.group) }, { it.name.lowercase() }))
        }
        app.libraryCache.singers = app.dbVersion to list
        singers = list
        loaded = true
    }

    BackHandler(enabled = selected != null) { selected = null }
    val sel = selected
    if (sel != null) {
        SingerSongs(app, sel) { selected = null }
        return
    }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = filter, onValueChange = { filter = it }, singleLine = true,
            leadingIcon = { Icon(Icons.Default.Search, null) },
            label = { Text("가수 찾기 (이름 / 초성)") },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
        )

        val q = filter.trim()
        if (q.isNotEmpty()) {
            val list = remember(q, singers) {
                if (Hangul.isChosungQuery(q)) {
                    val cq = q.filter { !it.isWhitespace() }
                    singers.filter { Hangul.chosung(it.name).contains(cq) }
                } else singers.filter { it.name.contains(q, ignoreCase = true) }
            }
            if (list.isEmpty()) EmptyHint("일치하는 가수가 없습니다")
            LazyColumn(Modifier.fillMaxSize(), state = filteredState) {
                items(list, key = { it.name }) { s -> SingerRow(s) { selected = s.name } }
            }
        } else if (!loaded) {
            EmptyHint("불러오는 중...")
        } else if (singers.isEmpty()) {
            EmptyHint("곡 인덱스가 비어 있습니다.\n설정 탭에서 폴더 스캔을 실행하세요.")
        } else {
            val grouped = remember(singers) { singers.groupBy { it.group } }
            val groups = remember(grouped) { IndexGroups.ALL.filter { it in grouped } }
            // 그룹별 첫 항목 인덱스 (헤더 1칸 + 가수들)
            val startIndex = remember(grouped, groups) {
                var idx = 0
                groups.associateWith { g -> idx.also { idx += 1 + grouped.getValue(g).size } }
            }
            val listState = groupedState
            val scope = rememberCoroutineScope()
            Row(Modifier.fillMaxSize()) {
                LazyColumn(Modifier.weight(1f), state = listState) {
                    groups.forEach { g ->
                        stickyHeader(key = "h$g") {
                            Text(
                                g, style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)
                                    .padding(horizontal = 16.dp, vertical = 4.dp)
                            )
                        }
                        items(grouped.getValue(g), key = { it.name }) { s -> SingerRow(s) { selected = s.name } }
                    }
                }
                JumpBar(
                    letters = groups,
                    modifier = Modifier.fillMaxHeight().width(28.dp).padding(vertical = 8.dp)
                ) { g -> startIndex[g]?.let { i -> scope.launch { listState.scrollToItem(i) } } }
            }
        }
    }
}

@Composable
private fun SingerRow(s: SingerItem, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(s.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("${s.cnt}곡", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 우측 초성 점프 바: 탭하거나 위아래로 드래그 */
@Composable
internal fun JumpBar(letters: List<String>, modifier: Modifier, onSelect: (String) -> Unit) {
    var h by remember { mutableIntStateOf(0) }
    fun pick(y: Float) {
        if (h == 0 || letters.isEmpty()) return
        val i = ((y / h) * letters.size).toInt().coerceIn(0, letters.size - 1)
        onSelect(letters[i])
    }
    Column(
        modifier
            .onSizeChanged { h = it.height }
            .pointerInput(letters) { detectTapGestures(onPress = { pick(it.y) }) }
            .pointerInput(letters) {
                detectVerticalDragGestures(
                    onDragStart = { pick(it.y) },
                    onVerticalDrag = { change, _ -> pick(change.position.y) }
                )
            },
        verticalArrangement = Arrangement.SpaceEvenly,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        letters.forEach { Text(it, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary) }
    }
}

@Composable
private fun SingerSongs(app: ERayApp, singer: String, onBack: () -> Unit) {
    var songs by remember { mutableStateOf<List<Song>>(emptyList()) }
    LaunchedEffect(singer, app.dbVersion) {
        songs = withContext(Dispatchers.IO) { app.db.songDao().bySinger(singer) }
    }
    val songListState = rememberLazyListState()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "뒤로") }
            Column {
                Text(singer, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${songs.size}곡", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        LazyColumn(Modifier.fillMaxSize(), state = songListState) {
            items(songs, key = { it.path }) { s -> SongRow(app, s, showSinger = false) }
        }
    }
}
