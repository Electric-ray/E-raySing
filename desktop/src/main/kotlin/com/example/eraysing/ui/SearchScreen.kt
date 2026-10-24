package com.example.eraysing.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.eraysing.ERayApp
import com.example.eraysing.data.Hangul
import com.example.eraysing.data.IndexGroups
import com.example.eraysing.data.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 검색 화면: 가수 / 제목 / 곡번호 3가지 방법 */
@Composable
fun SearchScreen(app: ERayApp) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val holder = rememberSaveableStateHolder()
    val titles = listOf("가수", "제목", "곡번호")
    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = tab) {
            titles.forEachIndexed { i, t ->
                Tab(selected = tab == i, onClick = { tab = i },
                    text = { Text(t, fontSize = 16.sp, fontWeight = if (tab == i) FontWeight.Bold else FontWeight.Normal) })
            }
        }
        // 탭을 바꿔도 각 탭의 스크롤/검색어/선택 상태를 보관했다가 복원한다
        holder.SaveableStateProvider("search$tab") {
            when (tab) {
                0 -> SingerTab(app)
                1 -> TitleTab(app)
                else -> NumberTab(app)
            }
        }
    }
}

/**
 * 제목 탭: 검색어가 없으면 전체 곡을 제목 초성 그룹(ㄱ~ㅎ → A~Z → #)으로 둘러볼 수 있고
 * (가수 탭과 같은 점프 바), 검색어를 입력하면 부분 일치 + 초성 일치 결과를 보여준다.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TitleTab(app: ERayApp) {
    var q by rememberSaveable { mutableStateOf("") }
    // results: null = 아직 검색 전/검색 중 (빈 목록과 구분해 "결과 없음" 깜빡임을 막는다)
    var results by remember { mutableStateOf<List<Song>?>(null) }
    val cachedTitles = app.libraryCache.titles?.takeIf { it.first == app.dbVersion }?.second
    var grouped by remember { mutableStateOf(cachedTitles ?: emptyMap()) }
    var loaded by remember { mutableStateOf(cachedTitles != null) }
    val browseState = rememberLazyListState()
    val resultState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(app.dbVersion) {
        val c = app.libraryCache.titles
        if (c != null && c.first == app.dbVersion) { grouped = c.second; loaded = true; return@LaunchedEffect }
        val g = withContext(Dispatchers.Default) {
            app.db.songDao().allSongs()
                .groupBy { IndexGroups.of(it.title) }
                .mapValues { (_, l) -> l.sortedBy { it.title.lowercase() } }
        }
        app.libraryCache.titles = app.dbVersion to g
        grouped = g
        loaded = true
    }

    LaunchedEffect(q, app.dbVersion) {
        val t = q.trim()
        if (t.isEmpty()) { results = null; return@LaunchedEffect }
        delay(150) // 입력이 멈추면 검색
        results = withContext(Dispatchers.IO) {
            app.db.songDao().searchTitle(if (Hangul.isChosungQuery(t)) t.filter { !it.isWhitespace() } else t, 200)
        }
    }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = q, onValueChange = { q = it }, singleLine = true,
            leadingIcon = { Icon(Icons.Default.Search, null) },
            label = { Text("제목 찾기 (일부 / 초성 예: ㅅㄴㅇ)") },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
        )
        when {
            q.isNotBlank() -> {
                val r = results
                if (r == null) { /* 검색 중 */ }
                else if (r.isEmpty()) EmptyHint("검색 결과가 없습니다")
                else {
                    Text(
                        if (r.size >= 200) "200곡 이상 — 검색어를 더 입력하세요" else "${r.size}곡",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    LazyColumn(Modifier.fillMaxSize(), state = resultState) {
                        items(r, key = { it.path }) { s -> SongRow(app, s) }
                    }
                }
            }
            !loaded -> EmptyHint("불러오는 중...")
            grouped.isEmpty() -> EmptyHint("곡 인덱스가 비어 있습니다.\n설정 탭에서 폴더 스캔을 실행하세요.")
            else -> {
                val groups = remember(grouped) { IndexGroups.ALL.filter { it in grouped } }
                val startIndex = remember(grouped, groups) {
                    var idx = 0
                    groups.associateWith { g -> idx.also { idx += 1 + grouped.getValue(g).size } }
                }
                Row(Modifier.fillMaxSize()) {
                    LazyColumn(Modifier.weight(1f), state = browseState) {
                        groups.forEach { g ->
                            stickyHeader(key = "h$g") {
                                Text(
                                    g, style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)
                                        .padding(horizontal = 16.dp, vertical = 4.dp)
                                )
                            }
                            items(grouped.getValue(g), key = { it.path }) { s -> SongRow(app, s) }
                        }
                    }
                    JumpBar(
                        letters = groups,
                        modifier = Modifier.fillMaxHeight().width(28.dp).padding(vertical = 8.dp)
                    ) { g -> startIndex[g]?.let { i -> scope.launch { browseState.scrollToItem(i) } } }
                }
            }
        }
    }
}
/** 곡번호 입력: 큰 숫자 키패드 + 곡 정보 미리보기 */
@Composable
fun NumberTab(app: ERayApp) {
    var digits by rememberSaveable { mutableStateOf("") }
    // found: null = 조회 전 (탭 복귀 직후 "해당 번호 없음"이 잠깐 보이지 않게)
    var found by remember { mutableStateOf<List<Song>?>(null) }

    LaunchedEffect(digits, app.dbVersion) {
        found = if (digits.isEmpty()) emptyList()
        else withContext(Dispatchers.IO) { app.db.songDao().byNumber(digits.toInt()) }
    }

    Column(Modifier.fillMaxSize()) {
        Text(
            if (digits.isEmpty()) "곡번호를 입력하세요" else digits,
            style = MaterialTheme.typography.displayMedium,
            color = if (digits.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )

        // 미리보기 영역 (최대 2줄 높이 확보)
        Box(Modifier.fillMaxWidth().heightIn(min = 76.dp)) {
            val f = found
            when {
                digits.isEmpty() || f == null -> {}
                f.isEmpty() -> Text(
                    "해당 번호의 곡이 없습니다", color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center)
                )
                else -> Column { f.take(3).forEach { s -> SongRow(app, s) } }
            }
        }

        Spacer(Modifier.weight(1f))
        Keypad(
            onDigit = { if (digits.length < 5) digits += it },
            onBackspace = { digits = digits.dropLast(1) },
            onClear = { digits = "" }
        )
    }
}

@Composable
private fun Keypad(onDigit: (String) -> Unit, onBackspace: () -> Unit, onClear: () -> Unit) {
    val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("전체삭제", "0", "←"))
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { k ->
                    FilledTonalButton(
                        onClick = {
                            when (k) { "전체삭제" -> onClear(); "←" -> onBackspace(); else -> onDigit(k) }
                        },
                        modifier = Modifier.weight(1f).height(64.dp),
                        shape = MaterialTheme.shapes.large
                    ) { Text(k, fontSize = if (k.length > 1) 16.sp else 26.sp) }
                }
            }
        }
    }
}
