package com.example.eraysing

import com.example.eraysing.data.PlaylistItemRow
import com.example.eraysing.data.PlaylistRow
import com.example.eraysing.data.PlaylistSummary
import com.example.eraysing.data.QueueRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 플레이리스트 저장소: 현재 예약 목록을 이름을 붙여 저장하고, 나중에 불러온다.
 *
 * - 라이브러리 곡은 파일 경로만 저장한다 (파일이 사라졌으면 불러올 때 제외).
 * - 파일 선택기로 추가했던 곡은 재생을 시작하면 임시 복사본이 지워지므로,
 *   저장할 때 플레이리스트 전용 영구 복사본을 만들어 둔다. 불러올 때는 그 복사본에서
 *   새 임시 복사본을 만들어 예약에 넣는다. (플레이리스트를 지우면 영구 복사본도 함께 삭제)
 */
class PlaylistStore(private val app: ERayApp) {

    data class SaveResult(val saved: Int, val skipped: Int)
    data class LoadResult(val loaded: Int, val missing: Int)

    private val dao get() = app.db.playlistDao()
    private val dir = File(com.example.eraysing.AppDirs.filesDir, "playlist_files").apply { mkdirs() }

    suspend fun list(): List<PlaylistSummary> = withContext(Dispatchers.IO) { dao.summaries() }

    suspend fun find(name: String): PlaylistRow? = withContext(Dispatchers.IO) { dao.findByName(name) }

    /**
     * 현재 예약 목록(snapshot)을 name 으로 저장. 같은 이름이 있으면 덮어쓴다.
     * 파일이 이미 없어진 항목은 건너뛰고 skipped 로 센다. 저장할 항목이 하나도 없으면 아무것도 쓰지 않는다.
     */
    suspend fun saveCurrent(name: String, snapshot: List<QueueRow>): SaveResult = withContext(Dispatchers.IO) {
        val old = dao.findByName(name)
        val pid = old?.id ?: app.queue.newRowId()
        val oldFiles = if (old != null) dao.items(old.id).filter { it.isFileCopy }.map { File(it.path) } else emptyList()

        val items = ArrayList<PlaylistItemRow>(snapshot.size)
        var skipped = 0
        for (r in snapshot) {
            val src = File(r.path)
            if (!src.exists()) { skipped++; continue }
            if (r.isTempCopy) {
                val dst = File(dir, "${app.queue.newRowId()}.mid")
                if (runCatching { src.copyTo(dst, overwrite = true) }.isFailure) { skipped++; continue }
                items.add(PlaylistItemRow(app.queue.newRowId(), pid, items.size, dst.absolutePath, r.songNo, r.title, r.singer, true))
            } else {
                items.add(PlaylistItemRow(app.queue.newRowId(), pid, items.size, r.path, r.songNo, r.title, r.singer, false))
            }
        }
        if (items.isEmpty()) return@withContext SaveResult(0, skipped)

        dao.save(PlaylistRow(pid, name, System.currentTimeMillis()), items)
        oldFiles.forEach { it.delete() } // 덮어쓴 경우 이전 영구 복사본 정리
        SaveResult(items.size, skipped)
    }

    /**
     * 플레이리스트를 예약 목록으로 불러온다. replace=true 면 현재 목록을 교체, false 면 뒤에 추가.
     * (호출은 메인 스레드 코루틴에서 — 예약 목록 갱신이 메인에서 이뤄진다)
     */
    suspend fun load(id: Long, replace: Boolean): LoadResult {
        var missing = 0
        val rows = withContext(Dispatchers.IO) {
            val out = ArrayList<QueueRow>()
            for (it in dao.items(id)) {
                val src = File(it.path)
                if (!src.exists()) { missing++; continue }
                if (it.isFileCopy) {
                    val dst = app.queue.newTempFile()
                    if (runCatching { src.copyTo(dst, overwrite = true) }.isFailure) { missing++; continue }
                    out.add(QueueRow(app.queue.newRowId(), 0, dst.absolutePath, it.songNo, it.title, it.singer, true))
                } else {
                    out.add(QueueRow(app.queue.newRowId(), 0, it.path, it.songNo, it.title, it.singer, false))
                }
            }
            out
        }
        app.queue.enqueue(rows, replace)
        return LoadResult(rows.size, missing)
    }

    /** @return 이름 변경 성공 여부 (같은 이름이 이미 있으면 false) */
    suspend fun rename(id: Long, newName: String): Boolean = withContext(Dispatchers.IO) {
        val ex = dao.findByName(newName)
        if (ex != null && ex.id != id) false else { dao.rename(id, newName); true }
    }

    suspend fun delete(id: Long) = withContext(Dispatchers.IO) {
        val files = dao.items(id).filter { it.isFileCopy }.map { File(it.path) }
        dao.remove(id)
        files.forEach { it.delete() }
    }
}
