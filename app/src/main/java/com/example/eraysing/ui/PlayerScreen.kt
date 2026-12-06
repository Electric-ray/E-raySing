package com.example.eraysing.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.eraysing.ERayApp
import com.example.eraysing.NowPlaying
import com.example.eraysing.UiPrefs
import com.example.eraysing.data.LyricsLoader
import com.example.nukedsc55.MidiFilePlayer
import kotlinx.coroutines.delay

private fun fmt(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

/**
 * 전체 재생 화면: 곡 정보, 가사(화면 대부분), 시크바, 재생 컨트롤, 다음 예약 곡.
 * (M6에서 키 조절 ♭ [+2] ♯ 가 이 화면에 추가된다)
 */
@Composable
fun PlayerScreen(app: ERayApp, onClose: () -> Unit, onOpenQueue: () -> Unit) {
    BackHandler(onBack = onClose)
    val pb = app.playback
    val prefs = app.uiPrefs
    val now = pb.current ?: return

    // ── 진행 상황 ──
    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(0L) }
    var seeking by remember { mutableStateOf(false) }
    var seekValue by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(pb.playState, now) {
        while (true) {
            if (!seeking) { pos = pb.positionMs; dur = pb.durationMs }
            if (pb.playState != MidiFilePlayer.State.PLAYING) break
            delay(if (now.syncedLyrics != null) 50 else 200) // 글자 칠하기는 더 촘촘하게
        }
    }

    // ── 가사 ──
    val loader = remember { LyricsLoader() }
    var lyrics by remember { mutableStateOf<LyricsLoader.Result?>(null) }
    var editLyrics by remember { mutableStateOf(false) }

    fun reloadLyrics(no: Int?) {
        if (no != null) { /* 아래 LaunchedEffect 의 트리거로 쓰기 위해 별도 상태를 둔다 */ }
    }
    var lyricVersion by remember { mutableIntStateOf(0) }

    LaunchedEffect(now, lyricVersion) {
        lyrics = null
        val no = now.songNo
        var r: LyricsLoader.Result? = if (no != null) loader.load(no) else null
        // 가사 폴더에 곡번호.txt 가 없으면 .okm/.okw 에 들어 있던 가사를 대신 보여 준다
        val emb = now.embeddedLyrics
        if ((r == null || r is LyricsLoader.Result.Missing) && emb != null) r = LyricsLoader.Result.Found(emb)
        lyrics = r
    }
    val scroll = rememberScrollState()
    LaunchedEffect(now) { scroll.scrollTo(0) }
    // 곡 진행률에 비례해 자동 스크롤 (시간 정보가 없는 일반 텍스트 가사용). 손으로 스크롤하는 동안은 건너뛴다.
    LaunchedEffect(pos, prefs.autoScroll, lyrics) {
        if (!prefs.autoScroll || lyrics !is LyricsLoader.Result.Found || dur <= 0 || scroll.isScrollInProgress || now.syncedLyrics != null) return@LaunchedEffect
        val target = (scroll.maxValue * (pos.toFloat() / dur)).toInt()
        scroll.animateScrollTo(target, tween(durationMillis = 300, easing = LinearEasing))
    }

    // 편집 화면: 재생 화면 위에 전체를 덮어 띄운다
    val currentLyrics = lyrics
    if (editLyrics && currentLyrics != null) {
        LyricsEditor(app = app, now = now, initialLyrics = currentLyrics) {
            editLyrics = false
            lyricVersion++ // 닫으면 가사 다시 로드
        }
        return
    }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            // 상단: 닫기 + 가사 옵션
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onClose) { Text("▼ 닫기") }
                Spacer(Modifier.weight(1f))
                TextButton(
                    enabled = lyrics != null && now.songNo != null,
                    onClick = { editLyrics = true }
                ) { Text("편집") }
                TextButton(
                    enabled = prefs.lyricSizeSp > UiPrefs.MIN_LYRIC_SP,
                    onClick = { prefs.updateLyricSize(prefs.lyricSizeSp - 2) }
                ) { Text("가−", fontSize = 18.sp) }
                TextButton(
                    enabled = prefs.lyricSizeSp < UiPrefs.MAX_LYRIC_SP,
                    onClick = { prefs.updateLyricSize(prefs.lyricSizeSp + 2) }
                ) { Text("가+", fontSize = 18.sp) }
                FilterChip(
                    selected = prefs.autoScroll, onClick = { prefs.updateAutoScroll(!prefs.autoScroll) },
                    label = { Text("자동 스크롤") }
                )
            }

            // 곡 정보
            Text(
                now.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            val sub = listOfNotNull(now.singer.takeIf { it.isNotEmpty() }, now.songNo?.let { "%05d".format(it) }).joinToString(" · ")
            if (sub.isNotEmpty()) Text(
                sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))

            // 글자 칠하기 지연 조절 (싱크가 있는 곡만): 칠하기가 노래보다 빠르면 +, 느리면 −
            if (now.syncedLyrics != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { prefs.updateLyricDelay(prefs.lyricDelayMs - 100) }) { Text("싱크 −") }
                    Text("가사 지연 ${prefs.lyricDelayMs}ms", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { prefs.updateLyricDelay(prefs.lyricDelayMs + 100) }) { Text("싱크 +") }
                }
            }
            // 가사 (남는 공간 전부)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val l = lyrics
                val synced = now.syncedLyrics
                when {
                    now.songNo == null && now.embeddedLyrics == null -> LyricsMessage("곡번호를 알 수 없는 파일이라 가사를 찾을 수 없습니다")
                    l == null -> LyricsMessage("가사 불러오는 중...")
                    l is LyricsLoader.Result.Missing -> LyricsMessage("가사 파일이 없습니다 (곡번호 ${now.songNo})")
                    l is LyricsLoader.Result.Failed -> LyricsMessage("가사를 읽지 못했습니다: ${l.message}")
                    // .okm 내장 가사를 보여 주는 중이고 글자 싱크가 있으면 곡 진행에 맞춰 칠한다
                    l is LyricsLoader.Result.Found && synced != null && l.text == now.embeddedLyrics -> SyncedLyricsView(
                        synced, pos - prefs.lyricDelayMs, prefs.lyricSizeSp, prefs.autoScroll, Modifier.fillMaxSize()
                    )
                    l is LyricsLoader.Result.Found -> Text(
                        l.text,
                        fontSize = prefs.lyricSizeSp.sp, lineHeight = (prefs.lyricSizeSp * 1.55f).sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxSize().verticalScroll(scroll).padding(vertical = 12.dp)
                    )
                }
            }

            // 시크바 + 시간
            Slider(
                value = if (seeking) seekValue else if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f,
                onValueChange = { seeking = true; seekValue = it },
                onValueChangeFinished = {
                    val ms = (seekValue * dur).toLong()
                    pb.seekTo(ms)
                    pos = ms
                    seeking = false
                },
                enabled = dur > 0
            )
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                Text(fmt(if (seeking) (seekValue * dur).toLong() else pos), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.weight(1f))
                Text(fmt(dur), style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(8.dp))

            // 키(음정) 조절: ♭ 내림 / 현재 값(탭하면 원음) / ♯ 올림. 드럼·타악 파트는 전조되지 않는다.
            val range = prefs.keyRange
            val keyPad = PaddingValues(horizontal = 4.dp)
            Row(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically
            ) {

                OutlinedButton(
                    enabled = pb.transpose > -range, onClick = { pb.adjustTranspose(-1, range) },
                    contentPadding = keyPad, modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) { Text("♭ 내림", fontSize = 16.sp, textAlign = TextAlign.Center) }
                OutlinedButton(
                    onClick = { pb.resetTranspose() }, contentPadding = keyPad,
                    modifier = Modifier.weight(1.2f).heightIn(min = 48.dp)
                ) {
                    Text(
                        if (pb.transpose == 0) "원음" else "%+d · 원음".format(pb.transpose),
                        fontSize = 16.sp, textAlign = TextAlign.Center,
                        color = if (pb.transpose == 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary,
                        fontWeight = if (pb.transpose == 0) FontWeight.Normal else FontWeight.Bold
                    )
                }
                OutlinedButton(
                    enabled = pb.transpose < range, onClick = { pb.adjustTranspose(1, range) },
                    contentPadding = keyPad, modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) { Text("♯ 올림", fontSize = 16.sp, textAlign = TextAlign.Center) }
            }

            // 재생 컨트롤
            // 기본 버튼 안쪽 여백(좌우 24dp)이 커서 "처음으로"가 줄바꿈되어 잘리던 문제:
            // 여백을 줄이고 글자 수에 맞게 폭 비율을 나눴다. 글꼴 크기를 키워 두 줄이 되더라도
            // 잘리지 않도록 높이는 고정이 아니라 최소값으로 둔다.
            val tight = PaddingValues(horizontal = 4.dp)
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { pb.seekTo(0); pos = 0 }, contentPadding = tight,
                    modifier = Modifier.weight(1.25f).fillMaxHeight().heightIn(min = 52.dp)
                ) { Text("처음으로", textAlign = TextAlign.Center) }
                Button(
                    onClick = { pb.togglePause() }, contentPadding = tight,
                    modifier = Modifier.weight(1.35f).fillMaxHeight().heightIn(min = 52.dp)
                ) {
                    Text(
                        if (pb.playState == MidiFilePlayer.State.PLAYING) "일시정지" else "재생",
                        fontSize = 17.sp, textAlign = TextAlign.Center
                    )
                }
                OutlinedButton(
                    onClick = { pb.stop() }, contentPadding = tight,
                    modifier = Modifier.weight(0.9f).fillMaxHeight().heightIn(min = 52.dp)
                ) { Text("정지", textAlign = TextAlign.Center) }
                OutlinedButton(
                    enabled = app.queue.items.isNotEmpty(), onClick = { app.queue.advance() }, contentPadding = tight,
                    modifier = Modifier.weight(0.9f).fillMaxHeight().heightIn(min = 52.dp)
                ) { Text("다음", textAlign = TextAlign.Center) }
            }

            // 다음 예약 곡 + 예약 바로가기
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                val next = app.queue.items.firstOrNull()
                Text(
                    if (next != null) "다음 곡  ${next.title}" else "예약된 곡 없음",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onOpenQueue) {
                    Text(if (app.queue.items.isEmpty()) "예약 목록" else "예약 목록 (${app.queue.items.size})")
                }
            }
        }
    }
}

@Composable
private fun LyricsMessage(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}
