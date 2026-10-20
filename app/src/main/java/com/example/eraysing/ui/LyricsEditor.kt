package com.example.eraysing.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.eraysing.ERayApp
import com.example.eraysing.NowPlaying
import com.example.eraysing.data.LyricsLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 가사 편집 화면.
 * - 가사가 있으면 그 내용을 불러와 편집하고 원래 파일에 덮어쓴다 (인코딩 유지).
 * - 가사가 없으면 빈 편집기를 열고, 저장하면 가사 폴더에 `곡번호.txt` (UTF-8) 로 만든다.
 * - 저장 후 DB 의 hasLyrics 를 갱신하고 재생 화면의 가사도 자동으로 다시 로드된다.
 * - 뒤로가기 또는 `취소` 누를 때 변경이 있으면 확인 창을 띄운다.
 */
@Composable
fun LyricsEditor(
    app: ERayApp,
    now: NowPlaying,
    initialLyrics: LyricsLoader.Result,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val loader = remember { LyricsLoader() }

    // 초기값: Found 이면 본문, 아니면 빈 문자열
    val initial = if (initialLyrics is LyricsLoader.Result.Found) initialLyrics.text else ""
    var field by remember { mutableStateOf(TextFieldValue(initial)) }
    var saving by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val changed by remember { derivedStateOf { field.text != initial } }
    val focus = remember { FocusRequester() }

    fun tryDiscard() { if (changed) confirmDiscard = true else onDismiss() }

    BackHandler { tryDiscard() }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("변경 내용 버리기") },
            text = { Text("저장하지 않은 편집 내용이 있습니다. 나가시겠습니까?") },
            confirmButton = { TextButton(onClick = { confirmDiscard = false; onDismiss() }) { Text("나가기") } },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("계속 편집") } }
        )
    }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // ── 상단 바 ──
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { tryDiscard() }) { Text("취소") }
                Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                    Text(now.title, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    val no = now.songNo
                    Text(
                        if (no != null) "곡번호 %05d".format(no) + "  · " +
                                (if (initialLyrics is LyricsLoader.Result.Found) "편집" else "새 가사")
                        else "곡번호 없음",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(
                    enabled = !saving && now.songNo != null,
                    onClick = {
                        val no = now.songNo ?: return@Button
                        val text = field.text.trimEnd()
                        if (text.isBlank()) {
                            // 내용이 비어 있으면 가사 파일 삭제(또는 아무것도 안 함)
                            if (initialLyrics is LyricsLoader.Result.Found) {
                                scope.launch {
                                    saving = true
                                    runCatching { loader.delete(no) }
                                    app.db.songDao().setHasLyrics(no, false)
                                    saving = false
                                    Toast.makeText(ctx, "가사 파일을 삭제했습니다", Toast.LENGTH_SHORT).show()
                                    onDismiss()
                                }
                            } else {
                                Toast.makeText(ctx, "가사 내용을 입력하세요", Toast.LENGTH_SHORT).show()
                            }
                            return@Button
                        }
                        scope.launch {
                            saving = true
                            val result = runCatching {
                                val f = loader.save(no, text)
                                withContext(Dispatchers.IO) { app.db.songDao().setHasLyrics(no, true) }
                                f.name
                            }
                            saving = false
                            result.onSuccess { fname ->
                                Toast.makeText(ctx, "저장됨: $fname", Toast.LENGTH_SHORT).show()
                                onDismiss()
                            }.onFailure { e ->
                                Toast.makeText(ctx, "저장 실패: ${e.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                ) { Text(if (saving) "저장 중…" else "저장") }
            }

            if (now.songNo == null) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Text(
                        "곡번호를 알 수 없어 저장할 수 없습니다.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            HorizontalDivider()

            // ── 편집 영역 ──
            Box(
                Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                if (field.text.isEmpty()) {
                    Text(
                        "여기에 가사를 입력하세요…",
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        fontSize = 18.sp
                    )
                }
                BasicTextField(
                    value = field,
                    onValueChange = { field = it },
                    modifier = Modifier.fillMaxSize().focusRequester(focus).verticalScroll(rememberScrollState()),
                    textStyle = TextStyle(
                        fontSize = 18.sp,
                        lineHeight = (18 * 1.6f).sp,
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    decorationBox = { inner -> inner() }
                )
            }
        }
    }

    // 화면이 열리면 키보드와 포커스
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}
