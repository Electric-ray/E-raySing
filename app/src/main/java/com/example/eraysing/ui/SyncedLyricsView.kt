package com.example.eraysing.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.eraysing.data.SyncedLyrics

/**
 * 글자 단위로 칠해지는 가사 (.okm 가사 싱크).
 * posMs 까지 불린 글자는 강조색으로 칠하고, 현재 줄이 화면 위쪽 1/3 지점에 오도록 따라간다.
 * 앱(안드로이드)과 PC 버전이 같은 파일을 쓴다 (desktop/build.gradle.kts 의 syncShared).
 */
@Composable
fun SyncedLyricsView(
    lyrics: SyncedLyrics,
    posMs: Long,
    fontSp: Int,
    follow: Boolean,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val active = lyrics.activeLine(posMs)

    LaunchedEffect(lyrics) { listState.scrollToItem(0) }
    LaunchedEffect(active, follow) {
        if (!follow || active < 0 || listState.isScrollInProgress) return@LaunchedEffect
        val vh = listState.layoutInfo.viewportSize.height
        listState.animateScrollToItem(active, -(vh / 3))
    }

    val sungColor = MaterialTheme.colorScheme.primary
    val activeColor = MaterialTheme.colorScheme.onSurface
    val idleColor = MaterialTheme.colorScheme.onSurfaceVariant

    LazyColumn(
        modifier = modifier,
        state = listState,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        contentPadding = PaddingValues(vertical = 120.dp)
    ) {
        itemsIndexed(lyrics.lines) { i, line ->
            if (line.text.isEmpty()) {
                Spacer(Modifier.height((fontSp * 0.8f).dp))
            } else {
                val n = if (i <= active) line.sungCount(posMs) else 0
                val text = remember(line, n) {
                    buildAnnotatedString {
                        withStyle(SpanStyle(color = sungColor)) { append(line.text.substring(0, n)) }
                        append(line.text.substring(n))
                    }
                }
                Text(
                    text,
                    color = if (i == active) activeColor else idleColor,
                    fontSize = fontSp.sp, lineHeight = (fontSp * 1.55f).sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
