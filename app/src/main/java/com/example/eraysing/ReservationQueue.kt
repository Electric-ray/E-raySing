package com.example.eraysing

import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.mutableStateListOf
import com.example.eraysing.data.FileNameParser
import com.example.eraysing.data.QueueRow
import com.example.eraysing.data.Song
import com.example.nukedsc55.MidiFilePlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 예약(Playlist) 큐.
 * - items: 아직 재생 전인 곡들. 지금 재생 중인 곡은 포함하지 않는다.
 * - 곡이 끝나면 맨 앞 항목을 꺼내 자동 재생한다. 비면 대기 상태가 된다.
 * - 변경될 때마다 DB 에 저장되어 앱을 다시 열어도 유지된다.
 */
class ReservationQueue(private val app: ERayApp) {

    private val pb get() = app.playback
    private val dao get() = app.db.queueDao()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val tempDir = File(app.filesDir, "queue_files").apply { mkdirs() }

    val items = mutableStateListOf<QueueRow>()
    private var persistJob: Job? = null
    private var lastId = 0L

    @Synchronized
    private fun newId(): Long {
        lastId = maxOf(lastId + 1, System.currentTimeMillis() * 1000)
        return lastId
    }

    /** 플레이리스트 저장/불러오기에서 쓰는 id·임시 파일 생성 */
    fun newRowId(): Long = newId()
    fun newTempFile(): File = File(tempDir, "${newId()}.mid")

    /**
     * 플레이리스트 불러오기: replace=true 면 현재 예약을 비우고 교체, false 면 뒤에 추가.
     * 재생 중이 아니면 첫 곡부터 바로 시작한다.
     */
    fun enqueue(rows: List<QueueRow>, replace: Boolean) {
        if (rows.isEmpty()) return
        if (replace) { items.forEach { deleteTemp(it) }; items.clear() }
        items.addAll(rows)
        persist()
        maybeStart()
    }

    /** 앱 시작 시 한 번: 자동 다음 곡 연결 + 저장된 예약 복원 (사라진 파일은 제외) */
    fun init() {
        pb.onTrackFinished = { advance(fromFinish = true) }
        pb.hasNext = { items.isNotEmpty() }
        scope.launch {
            val rows = withContext(Dispatchers.IO) { dao.all().filter { File(it.path).exists() } }
            items.addAll(0, rows)
        }
    }

    // ───────────── 추가 ─────────────

    /** 라이브러리 곡 예약. next=true 면 맨 앞("다음 곡")에 넣는다. 반환값: 목록에서의 위치(1부터) */
    fun addSong(song: Song, next: Boolean = false): Int =
        insert(QueueRow(newId(), 0, song.path, song.songNo, song.title, song.singer, false), next)

    /** 파일 선택기로 고른 .mid 들을 앱 내부에 복사해 예약에 추가한다. 반환값: 추가된 곡 수 */
    suspend fun addFiles(uris: List<Uri>): Int {
        var added = 0
        for (uri in uris) {
            val row = withContext(Dispatchers.IO) { importFile(uri) } ?: continue
            items.add(row)
            added++
        }
        if (added > 0) { persist(); maybeStart() }
        return added
    }

    private fun importFile(uri: Uri): QueueRow? {
        val name = displayName(uri) ?: "midi.mid"
        val bytes = runCatching { app.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            ?: return null
        val id = newId()
        val copy = File(tempDir, "$id.mid")
        if (runCatching { copy.writeBytes(bytes) }.isFailure) return null
        // 파일명이 규약(제목-가수-곡번호)에 맞으면 곡번호를 얻어 가사와 연결한다
        val parsed = FileNameParser.parse(name)
        return QueueRow(
            id, 0, copy.absolutePath, parsed?.songNo,
            parsed?.title ?: com.example.eraysing.data.OkmFile.peekTitle(copy) ?: FileNameParser.stripExtension(name), parsed?.singer ?: "", true
        )
    }

    private fun displayName(uri: Uri): String? =
        runCatching {
            app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')

    private fun insert(row: QueueRow, next: Boolean): Int {
        val pos = if (next) 0 else items.size
        items.add(pos, row)
        persist()
        maybeStart()
        return pos + 1
    }

    // ───────────── 편집 ─────────────

    fun remove(row: QueueRow) {
        if (items.remove(row)) { deleteTemp(row); persist() }
    }

    fun clear() {
        items.forEach { deleteTemp(it) }
        items.clear()
        persist()
    }

    /** 드래그 중 순서 변경 (저장은 commit() 에서) */
    fun move(from: Int, to: Int) {
        if (from == to || from !in items.indices || to !in items.indices) return
        items.add(to, items.removeAt(from))
    }

    /** 드래그가 끝났을 때 저장 */
    fun commit() = persist()

    /** 목록의 곡을 지금 바로 재생 (그 항목은 목록에서 빠진다) */
    fun playNow(row: QueueRow) {
        if (items.remove(row)) persist()
        pb.playEntry(row)
    }

    // ───────────── 진행 ─────────────

    /**
     * 다음 예약 곡 재생. 파일이 사라진 항목은 건너뛴다.
     * fromFinish: 곡이 자연 종료되어 호출된 경우. 목록이 비면 대기 상태가 된다.
     * (사용자가 "다음"을 눌렀는데 목록이 비었으면 현재 곡을 정지한다)
     */
    fun advance(fromFinish: Boolean = false) {
        while (items.isNotEmpty()) {
            val row = items.removeAt(0)
            persist()
            if (!File(row.path).exists()) { pb.notify("파일 없음: ${row.title}"); continue }
            pb.playEntry(row)
            return
        }
        if (!fromFinish) pb.stop()
    }

    /** 아무것도 재생 중이 아니면 방금 추가한 곡부터 바로 시작 */
    private fun maybeStart() {
        if (pb.playState == MidiFilePlayer.State.STOPPED && !pb.busy) advance(fromFinish = true)
    }

    // ───────────── 저장 ─────────────

    private fun deleteTemp(row: QueueRow) {
        if (row.isTempCopy) scope.launch(Dispatchers.IO) { File(row.path).delete() }
    }

    private fun persist() {
        val snapshot = items.mapIndexed { i, r -> r.copy(position = i) }
        persistJob?.cancel()
        persistJob = scope.launch(Dispatchers.IO) { dao.replaceAll(snapshot) }
    }
}
