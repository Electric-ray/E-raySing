package com.example.eraysing.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.widget.Toast
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.eraysing.ERayApp
import com.example.eraysing.UiPrefs
import com.example.eraysing.PlaybackController
import com.example.eraysing.data.FolderPaths
import com.example.eraysing.data.LyricsLogRow
import com.example.eraysing.data.Paths
import com.example.eraysing.data.SongScanner
import com.example.nukedsc55.GearmulatorEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Android 11+: 전체 파일 접근, Android 10: READ_EXTERNAL_STORAGE */
fun hasStorageAccess(ctx: Context): Boolean =
    if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
    else ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED

@Composable
fun SettingsScreen(app: ERayApp) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val pb = app.playback

    var access by remember { mutableStateOf(hasStorageAccess(ctx)) }
    var scanning by remember { mutableStateOf(false) }
    var scanText by remember { mutableStateOf("") }
    var dbCount by remember { mutableIntStateOf(0) }
    var lyricCount by remember { mutableIntStateOf(0) }
    var showModelDialog by remember { mutableStateOf(false) }
    var confirmQuit by remember { mutableStateOf(false) }
    var showLyricsLog by remember { mutableStateOf(false) }

    // 폴더 위치 (기본값 또는 사용자 지정)
    var midiPath by remember { mutableStateOf(Paths.midiDir().absolutePath) }
    var lyricsPath by remember { mutableStateOf(Paths.lyricsDir().absolutePath) }
    var midiCustom by remember { mutableStateOf(!Paths.isMidiDefault()) }
    var lyricsCustom by remember { mutableStateOf(!Paths.isLyricsDefault()) }
    var pickKind by rememberSaveable { mutableStateOf<FolderKind?>(null) }
    var manualTarget by remember { mutableStateOf<FolderKind?>(null) }
    var manualText by remember { mutableStateOf("") }
    var pendingRescan by remember { mutableStateOf(false) }

    LaunchedEffect(app.dbVersion) {
        withContext(Dispatchers.IO) {
            dbCount = app.db.songDao().count()
            lyricCount = app.db.songDao().countWithLyrics()
        }
    }
    LaunchedEffect(Unit) { while (true) { access = hasStorageAccess(ctx); delay(500) } }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        access = hasStorageAccess(ctx)
    }
    fun toast(msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()

    fun startScan() {
        scanning = true; scanText = "스캔 시작..."
        scope.launch {
            try {
                val r = SongScanner(app.db.songDao()).scan { p -> scanText = "${p.phase}: ${p.count}" }
                app.dbVersion++
                scanText = "완료 ${r.elapsedMs / 1000.0}초 · 전체 ${r.total} · 신규/변경 ${r.added} · 삭제 ${r.removed} · " +
                        "파싱실패 ${r.parseFailed} · 가사파일 ${r.lyricFiles} · 가사연결 ${r.withLyrics}"
            } catch (e: Exception) {
                scanText = "스캔 실패: ${e.message}"
            }
            scanning = false
        }
    }

    /** dir == null 이면 기본값으로 되돌린다 */
    fun applyFolder(kind: FolderKind, dir: File?) {
        if (dir != null && !dir.isDirectory) { toast("폴더를 찾을 수 없습니다: ${dir.absolutePath}"); return }
        when (kind) {
            FolderKind.MIDI -> {
                Paths.setMidiDir(dir)
                midiPath = Paths.midiDir().absolutePath
                midiCustom = !Paths.isMidiDefault()
                pendingRescan = true // 곡 목록은 다시 스캔해야 새 폴더가 반영된다
            }
            FolderKind.LYRICS -> {
                Paths.setLyricsDir(dir)
                lyricsPath = Paths.lyricsDir().absolutePath
                lyricsCustom = !Paths.isLyricsDefault()
                // 가사 폴더는 전체 스캔 없이 가사 연결만 빠르게 갱신
                scope.launch {
                    val n = SongScanner(app.db.songDao()).refreshLyrics()
                    app.dbVersion++
                    toast("가사 폴더 적용: 가사 파일 ${n}개")
                }
            }
        }
    }

    val treePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        val kind = pickKind
        pickKind = null
        if (uri != null && kind != null) {
            val path = FolderPaths.treeUriToPath(uri, Environment.getExternalStorageDirectory().absolutePath)
            if (path == null) toast("이 위치는 지원하지 않습니다. 내부 저장소나 SD 카드의 폴더를 고르거나 경로를 직접 입력하세요.")
            else applyFolder(kind, File(path))
        }
    }

    if (pendingRescan) {
        AlertDialog(
            onDismissRequest = { pendingRescan = false },
            title = { Text("곡 목록 다시 스캔") },
            text = { Text("곡 폴더가 바뀌었습니다. 지금 새 폴더를 스캔할까요?\n이전 폴더의 곡은 목록에서 빠집니다. 나중에 하려면 '폴더 스캔 / 새로고침'을 누르세요.") },
            confirmButton = {
                TextButton(onClick = {
                    pendingRescan = false
                    if (access) startScan() else toast("저장소 접근 권한이 필요합니다")
                }) { Text("스캔") }
            },
            dismissButton = { TextButton(onClick = { pendingRescan = false }) { Text("나중에") } }
        )
    }

    manualTarget?.let { kind ->
        AlertDialog(
            onDismissRequest = { manualTarget = null },
            title = { Text(if (kind == FolderKind.MIDI) "곡 폴더 경로" else "가사 폴더 경로") },
            text = {
                OutlinedTextField(
                    value = manualText, onValueChange = { manualText = it }, label = { Text("폴더 경로") },
                    supportingText = { Text("예: /storage/emulated/0/Download/midi_data/midi") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(enabled = manualText.isNotBlank(), onClick = {
                    manualTarget = null
                    applyFolder(kind, File(manualText.trim()))
                }) { Text("적용") }
            },
            dismissButton = { TextButton(onClick = { manualTarget = null }) { Text("취소") } }
        )
    }

    if (showLyricsLog) LyricsLogDialog(app) { showLyricsLog = false }

    if (confirmQuit) {
        AlertDialog(
            onDismissRequest = { confirmQuit = false },
            title = { Text("앱 종료") },
            text = { Text("앱을 완전히 종료할까요?\n재생이 멈추고 알림도 사라집니다. 예약 목록은 저장되어 다음 실행 때 그대로 복원됩니다.") },
            confirmButton = { TextButton(onClick = { confirmQuit = false; app.quit() }) { Text("종료") } },
            dismissButton = { TextButton(onClick = { confirmQuit = false }) { Text("취소") } }
        )
    }

    if (showModelDialog) GearModelDialog(pb) { showModelDialog = false }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("설정", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            // 스크롤하지 않아도 보이도록 제목 줄에 둔다
            OutlinedButton(
                onClick = { confirmQuit = true },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) { Text("앱 종료") }
        }

        // ── 저장소 ──
        SectionTitle("저장소")
        Text("접근 권한: " + if (access) "허용됨" else "필요")
        if (!access) {
            Button(onClick = {
                if (Build.VERSION.SDK_INT >= 30) {
                    ctx.startActivity(
                        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                } else permLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
            }) { Text(if (Build.VERSION.SDK_INT >= 30) "전체 파일 접근 허용 설정 열기" else "저장소 권한 요청") }
        }

        // ── 폴더 위치 ──
        SectionTitle("폴더 위치")
        FolderSetting(
            label = "곡(MIDI) 폴더", path = midiPath, custom = midiCustom,
            onPick = { pickKind = FolderKind.MIDI; treePicker.launch(null) },
            onManual = { manualText = midiPath; manualTarget = FolderKind.MIDI },
            onReset = { applyFolder(FolderKind.MIDI, null) }
        )
        FolderSetting(
            label = "가사 폴더", path = lyricsPath, custom = lyricsCustom,
            onPick = { pickKind = FolderKind.LYRICS; treePicker.launch(null) },
            onManual = { manualText = lyricsPath; manualTarget = FolderKind.LYRICS },
            onReset = { applyFolder(FolderKind.LYRICS, null) }
        )
        Text(
            "기본값은 Download/midi_data/midi 와 Download/midi_data/가사 입니다. 곡 폴더를 바꾸면 다시 스캔해야 목록이 갱신됩니다. 두 폴더 모두 하위 폴더까지 읽습니다.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // ── 곡 인덱스 ──
        SectionTitle("곡 인덱스")
        Text("${dbCount}곡", style = MaterialTheme.typography.bodySmall)
        Button(enabled = access && !scanning, onClick = { startScan() }) {
            Text(if (scanning) "스캔 중..." else "폴더 스캔 / 새로고침")
        }
        if (scanText.isNotEmpty()) Text(scanText, style = MaterialTheme.typography.bodySmall)

        // ── 재생 화면 ──
        SectionTitle("재생 화면")
        Text("가사 글자 크기 ${app.uiPrefs.lyricSizeSp}sp")
        Slider(
            value = app.uiPrefs.lyricSizeSp.toFloat(),
            onValueChange = { app.uiPrefs.updateLyricSize(it.toInt()) },
            valueRange = UiPrefs.MIN_LYRIC_SP.toFloat()..UiPrefs.MAX_LYRIC_SP.toFloat()
        )
        Text("가사 미리보기 ABC 123", fontSize = app.uiPrefs.lyricSizeSp.sp)
        SettingSwitch("가사 자동 스크롤 (곡 진행률에 맞춤)", app.uiPrefs.autoScroll) { app.uiPrefs.updateAutoScroll(it) }
        SettingSwitch("노래 중 화면 켜짐 유지", app.uiPrefs.keepScreenOn) { app.uiPrefs.updateKeepScreenOn(it) }

        // ── 키 조절 ──
        SectionTitle("키 조절 범위")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(6, 12, 24).forEach { n ->
                FilterChip(
                    selected = app.uiPrefs.keyRange == n,
                    onClick = { app.uiPrefs.updateKeyRange(n); pb.clampTranspose(n) },
                    label = { Text("±$n") }
                )
            }
        }
        Text("재생 화면의 ♭/♯ 버튼으로 반음씩 조절합니다. 드럼·타악 파트는 전조되지 않고, 곡이 끝나거나 다음 곡으로 넘어가면 원음으로 돌아옵니다.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        // ── 엔진 ──
        SectionTitle("연주 엔진")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PlaybackController.EngineKind.values().forEach { k ->
                FilterChip(
                    selected = pb.engineKind == k,
                    onClick = {
                        pb.selectEngine(k)
                        // emu88 은 누를 때마다 기기 모델(SC-55 / SC-88 / SC-8850 …)을 고를 수 있다
                        if (k == PlaybackController.EngineKind.EMU88) showModelDialog = true
                    },
                    label = { Text(pb.engineName(k)) }
                )
            }
        }
        if (pb.engineKind == PlaybackController.EngineKind.EMU88) {
            Text("emu88 기기 모델은 emu88 칩을 눌러 바꿀 수 있습니다", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { pb.restartEngine() }) { Text("엔진 시작") }
            OutlinedButton(onClick = { pb.resetDevice() }) { Text("초기화") }
        }
        Text(pb.status, style = MaterialTheme.typography.bodySmall)

        // ── 정보 ──
        SectionTitle("정보")
        val version = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "-" }
        Text("E-raySing $version · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})", style = MaterialTheme.typography.bodySmall)
        Text("곡 폴더: $midiPath", style = MaterialTheme.typography.bodySmall)
        Text("가사 폴더: $lyricsPath", style = MaterialTheme.typography.bodySmall)
        Text("곡 ${dbCount}곡 · 가사 연결 ${lyricCount}곡", style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = { showLyricsLog = true }) { Text("가사 로그 확인") }
        Text("ROM 폴더: Download/rom_gearmulator, Download/rom_mu2000", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun GearModelDialog(pb: PlaybackController, onDismiss: () -> Unit) {
    var available by remember { mutableStateOf<Set<GearmulatorEngine.Model>?>(null) }
    LaunchedEffect(Unit) { available = pb.availableGearModels() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("emu88 기기 선택") },
        text = {
            val av = available
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (av == null) {
                    Text("ROM 확인 중...")
                } else {
                    if (av.isEmpty()) {
                        Text("사용 가능한 ROM이 없습니다.\nDownload/rom_gearmulator 폴더를 확인하세요.",
                            color = MaterialTheme.colorScheme.error)
                    }
                    GearmulatorEngine.Model.values().forEach { m ->
                        val ok = m in av
                        Row(
                            Modifier.fillMaxWidth().clickable(enabled = ok) { pb.selectGearModel(m); onDismiss() }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = pb.gearModel == m, enabled = ok,
                                onClick = { pb.selectGearModel(m); onDismiss() })
                            Text(
                                m.label + if (ok) "" else "  (ROM 없음)",
                                color = if (ok) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("닫기") } }
    )
}

private enum class FolderKind { MIDI, LYRICS }

@Composable
private fun FolderSetting(
    label: String, path: String, custom: Boolean,
    onPick: () -> Unit, onManual: () -> Unit, onReset: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label + if (custom) "" else "  (기본값)", style = MaterialTheme.typography.titleSmall)
        Text(path, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onPick) { Text("폴더 선택") }
            TextButton(onClick = onManual) { Text("직접 입력") }
            TextButton(enabled = custom, onClick = onReset) { Text("기본값으로") }
        }
    }
}

@Composable
private fun SettingSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun SectionTitle(t: String) {
    HorizontalDivider()
    Text(t, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}
/** 가사 로그 확인 다이얼로그 */
@Composable
private fun LyricsLogDialog(app: ERayApp, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<LyricsLogRow>?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { rows = withContext(Dispatchers.IO) { app.db.lyricsLogDao().recentAll() } }

    val fmt = remember { java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.KOREA) }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("로그 전체 삭제") },
            text = { Text("가사 변경 로그를 모두 지울까요?") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    scope.launch {
                        withContext(Dispatchers.IO) { app.db.lyricsLogDao().deleteAll() }
                        rows = emptyList()
                    }
                }) { Text("삭제") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("취소") } }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("가사 변경 로그", Modifier.weight(1f))
                val cnt = rows?.size ?: 0
                if (cnt > 0) TextButton(onClick = { confirmClear = true }) { Text("전체 삭제") }
            }
        },
        text = {
            val r = rows
            when {
                r == null -> Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                r.isEmpty() -> Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) {
                    Text("가사 변경 기록이 없습니다", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else -> Column(Modifier.fillMaxWidth().heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
                    r.forEach { row ->
                        val color = when (row.action) {
                            "추가" -> MaterialTheme.colorScheme.primary
                            "수정" -> MaterialTheme.colorScheme.secondary
                            else -> MaterialTheme.colorScheme.error
                        }
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "[%s]  %05d번".format(row.action, row.songNo),
                                    color = color,
                                    style = MaterialTheme.typography.labelMedium
                                )
                                Text(row.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                                Text(
                                    fmt.format(java.util.Date(row.changedAt)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("닫기") } }
    )
}
