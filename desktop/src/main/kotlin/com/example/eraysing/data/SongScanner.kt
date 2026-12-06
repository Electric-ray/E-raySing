package com.example.eraysing.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

/**
 * 곡 폴더(기본 midi_data/midi) 이하를 재귀 스캔해 Room 에 반영한다.
 * - 증분: (경로, 수정시각, 크기)가 같으면 건너뜀. 사라진 파일은 삭제.
 * - 가사: 가사 폴더(하위 폴더 포함)의 곡번호.txt 파일명을 모아 hasLyrics 갱신.
 *   (MIDI 파일명은 5자리 0패딩, 가사 파일명은 패딩 없음 → 숫자로 비교)
 */
class SongScanner(
    private val dao: SongDao,
    private val midiDir: File = Paths.midiDir(),
    private val lyricsDir: File = Paths.lyricsDir()
) {

    data class Progress(val phase: String, val count: Int)

    data class Result(
        val total: Int,
        val added: Int,
        val removed: Int,
        val parseFailed: Int,
        val lyricFiles: Int,
        val withLyrics: Int,
        val elapsedMs: Long
    )

    private companion object {
        const val BATCH = 500
        const val SQL_CHUNK = 500
    }

    /**
     * 가사 폴더(하위 폴더 포함)의 곡번호.txt 목록으로 모든 곡의 hasLyrics 를 다시 계산한다 (곡 폴더는 건드리지 않음).
     * 가사 폴더만 바꿨을 때 전체 스캔 없이 빠르게 반영하기 위해 따로 뺐다.
     * @return 가사가 있는 곡번호 수 (같은 번호의 파일이 여러 개여도 1로 센다)
     */
    suspend fun refreshLyrics(): Int = withContext(Dispatchers.IO) {
        // 하위 폴더까지 훑어 곡번호 → 파일 목록을 새로 만들고(재생 때 가사 찾기에도 쓰인다), 그 번호들로 hasLyrics 를 갱신
        val index = LyricsIndex.rebuild(lyricsDir)
        dao.clearLyricsFlag()
        index.keys.toList().chunked(SQL_CHUNK).forEach { dao.markLyrics(it) }
        index.size
    }

    suspend fun scan(onProgress: (Progress) -> Unit): Result = withContext(Dispatchers.IO) {
        val t0 = System.currentTimeMillis()
        val midiRoot = midiDir
        require(midiRoot.isDirectory) { "폴더가 없습니다: ${midiRoot.absolutePath}" }

        val existing = HashMap<String, FileState>()
        dao.fileStates().forEach { existing[it.path] = it }
        val seen = HashSet<String>(existing.size + 1024)
        val batch = ArrayList<Song>(BATCH)
        var visited = 0
        var added = 0
        var parseFailed = 0

        // (디렉터리, 최상위 폴더명) 스택으로 순회
        val stack = ArrayDeque<Pair<File, String>>()
        stack.addLast(midiRoot to "")
        while (stack.isNotEmpty()) {
            coroutineContext.ensureActive()
            val (dir, top) = stack.removeLast()
            val children = dir.listFiles() ?: continue
            for (f in children) {
                if (f.isDirectory) {
                    stack.addLast(f to (if (top.isEmpty()) f.name else top))
                    continue
                }
                if (!FileNameParser.isMidiFile(f.name)) continue
                visited++
                val path = f.absolutePath
                seen.add(path)
                val modified = f.lastModified()
                val size = f.length()
                val st = existing[path]
                // 예전 스캔에서 파일명으로 저장된 .okm/.okw 는 파일이 안 바뀌었어도 내장 제목으로 다시 갱신한다
                val lower = f.name.lowercase()
                val okmTitleStale = st != null && (lower.endsWith(".okm") || lower.endsWith(".okw")) &&
                    st.title == FileNameParser.stripExtension(f.name) && OkmFile.peekTitle(f) != null
                if (st == null || st.modified != modified || st.size != size || okmTitleStale) {
                    val parsed = FileNameParser.parse(f.name)
                    if (parsed == null) parseFailed++
                    // 규약에 맞지 않는 .okm/.okw 는 파일 안에 들어 있는 제목을 쓴다 (예: A002.OKM → 59년왕십리)
                    val okmTitle = if (parsed == null) OkmFile.peekTitle(f) else null
                    val title = parsed?.title ?: okmTitle ?: FileNameParser.stripExtension(f.name)
                    val singer = parsed?.singer ?: ""
                    batch.add(
                        Song(
                            path = path, songNo = parsed?.songNo, title = title, singer = singer,
                            category = Categories.of(top), folder = top,
                            titleCho = Hangul.chosung(title), singerCho = Hangul.chosung(singer),
                            hasLyrics = false, modified = modified, size = size
                        )
                    )
                    added++
                    if (batch.size >= BATCH) { dao.upsertAll(batch.toList()); batch.clear() }
                }
                if (visited % 200 == 0) onProgress(Progress("MIDI 스캔", visited))
            }
        }
        if (batch.isNotEmpty()) { dao.upsertAll(batch.toList()); batch.clear() }

        // 사라진 파일 정리
        val gone = existing.keys.filter { it !in seen }
        gone.chunked(SQL_CHUNK).forEach { dao.deleteByPaths(it) }

        // 가사 존재 여부
        onProgress(Progress("가사 확인", visited))
        val lyricFileCount = refreshLyrics()

        Result(
            total = dao.count(), added = added, removed = gone.size, parseFailed = parseFailed,
            lyricFiles = lyricFileCount, withLyrics = dao.countWithLyrics(),
            elapsedMs = System.currentTimeMillis() - t0
        )
    }
}
