package com.example.eraysing.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import javax.swing.JFileChooser
import javax.swing.UIManager

// ───────────── 토스트 (Android Toast 대체) ─────────────

private var toastMsg by mutableStateOf<String?>(null)
private var toastSeq by mutableIntStateOf(0)

/** 화면 하단에 잠깐 메시지를 띄운다 (어느 스레드에서 불러도 된다) */
fun toast(msg: String) {
    toastMsg = msg
    toastSeq++
}

@Composable
fun ToastHost(modifier: Modifier = Modifier) {
    val msg = toastMsg
    val seq = toastSeq
    LaunchedEffect(seq) {
        if (msg != null) { delay(2800); if (seq == toastSeq) toastMsg = null }
    }
    if (msg != null) {
        Box(modifier.padding(bottom = 96.dp), contentAlignment = Alignment.BottomCenter) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                shadowElevation = 6.dp
            ) {
                Text(msg, Modifier.padding(horizontal = 20.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

// ───────────── 뒤로 가기 (Android BackHandler 대체: Esc 키) ─────────────

object BackStack {
    private val handlers = ArrayList<() -> Unit>()
    @Synchronized fun push(h: () -> Unit) { handlers.add(h) }
    @Synchronized fun remove(h: () -> Unit) { handlers.remove(h) }
    /** Esc 가 눌렸을 때. 처리한 핸들러가 있으면 true */
    @Synchronized fun dispatch(): Boolean {
        val h = handlers.lastOrNull() ?: return false
        h(); return true
    }
}

@Composable
fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    val cb by rememberUpdatedState(onBack)
    DisposableEffect(enabled) {
        val h: () -> Unit = { cb() }
        if (enabled) BackStack.push(h)
        onDispose { BackStack.remove(h) }
    }
}

// ───────────── 파일/폴더 선택 창 ─────────────

private fun useSystemLookAndFeel() {
    runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
}

/** 폴더 선택 창. 취소하면 null */
suspend fun pickFolder(title: String, start: File? = null): File? = withContext(Dispatchers.Main) {
    useSystemLookAndFeel()
    val fc = JFileChooser().apply {
        dialogTitle = title
        fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
        isAcceptAllFileFilterUsed = false
        if (start != null && start.exists()) currentDirectory = if (start.isDirectory) start else start.parentFile
    }
    if (fc.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) fc.selectedFile else null
}

/** MIDI 파일 여러 개 선택. 취소하면 빈 목록 */
suspend fun pickMidiFiles(title: String = "MIDI 파일 선택"): List<File> = withContext(Dispatchers.Main) {
    val dlg = FileDialog(null as Frame?, title, FileDialog.LOAD).apply {
        isMultipleMode = true
        setFilenameFilter { _, name -> name.lowercase().let { it.endsWith(".mid") || it.endsWith(".midi") || it.endsWith(".kar") || it.endsWith(".okm") || it.endsWith(".okw") } }
        isVisible = true
    }
    dlg.files?.toList() ?: emptyList()
}

/** 텍스트 파일(가사 등) 선택. 취소하면 null */
suspend fun pickTextFile(title: String = "텍스트 파일 선택"): File? = withContext(Dispatchers.Main) {
    val dlg = FileDialog(null as Frame?, title, FileDialog.LOAD).apply { isVisible = true }
    dlg.files?.firstOrNull()
}
