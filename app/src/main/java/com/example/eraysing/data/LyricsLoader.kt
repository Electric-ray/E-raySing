package com.example.eraysing.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** 가사 바이트 → 문자열. UTF-8(BOM 포함) 우선, 실패하면 CP949(EUC-KR)로 재시도한다. */
fun decodeLyrics(bytes: ByteArray): String {
    var start = 0
    // UTF-8 BOM(EF BB BF) 제거
    if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) start = 3

    val strictUtf8 = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
    val text = try {
        strictUtf8.decode(ByteBuffer.wrap(bytes, start, bytes.size - start)).toString()
    } catch (e: CharacterCodingException) {
        String(bytes, start, bytes.size - start, cp949())
    }
    return text.replace("\r\n", "\n").replace('\r', '\n').trimEnd()
}

/** CP949 (MS949). 기기에 없으면 EUC-KR 로 대체. */
fun cp949(): Charset =
    runCatching { Charset.forName("x-windows-949") }.getOrNull()
        ?: runCatching { Charset.forName("MS949") }.getOrNull()
        ?: Charset.forName("EUC-KR")

/**
 * 가사 폴더(기본 midi_data/가사)의 곡번호.txt 를 읽는다. 하위 폴더에 나눠 두어도 찾는다.
 * 파일명은 0 패딩이 없는 것이 기본이다 (예: 2412.txt). 5자리 0 패딩 이름(02412.txt)도 같은 곡번호로 본다.
 */
class LyricsLoader(private val dirOverride: File? = null) {

    /** 설정에서 가사 폴더를 바꾸면 곧바로 반영되도록 읽을 때마다 현재 값을 조회한다 */
    private val dir: File get() = dirOverride ?: Paths.lyricsDir()


    sealed interface Result {
        data class Found(val text: String) : Result
        data object Missing : Result
        data class Failed(val message: String) : Result
    }

    /**
     * 곡번호의 가사 파일. 하위 폴더까지 훑어 만든 목록(LyricsIndex)에서 먼저 찾고,
     * 목록에 없으면(마지막 스캔 뒤에 새로 넣은 파일 등) 가사 폴더 바로 아래만 직접 확인한다.
     * 하위 폴더에 새로 넣은 파일은 폴더 스캔(새로고침) 후 반영된다.
     */
    fun fileFor(songNo: Int): File? {
        LyricsIndex.find(dir, songNo)?.let { return it }
        return listOf("$songNo.txt", "%05d.txt".format(songNo)).map { File(dir, it) }.firstOrNull { it.isFile }
    }
    suspend fun load(songNo: Int): Result = withContext(Dispatchers.IO) {
        val f = fileFor(songNo) ?: return@withContext Result.Missing
        try {
            val text = decodeLyrics(f.readBytes())
            if (text.isBlank()) Result.Missing else Result.Found(text)
        } catch (e: Exception) {
            Result.Failed(e.message ?: "읽기 실패")
        }
    }

    /**
     * 가사 텍스트를 저장한다.
     * - 파일이 이미 있으면 같은 파일(같은 인코딩)에 덮어쓴다.
     * - 없으면 가사 폴더 바로 아래에 `곡번호.txt` (UTF-8) 로 새로 만든다.
     * @return 저장된 파일 (DB hasLyrics 갱신에 사용)
     */
    suspend fun save(songNo: Int, text: String): File = withContext(Dispatchers.IO) {
        val lyricsDir = dir
        lyricsDir.mkdirs()
        val target = fileFor(songNo) ?: File(lyricsDir, "$songNo.txt")
        val charset = if (target.exists()) detectCharset(target) else Charsets.UTF_8
        target.writeText(text, charset)
        // 저장한 파일이 목록에 없으면 목록에 추가 (하위 폴더 탐색 캐시에도 반영)
        LyricsIndex.invalidate()
        target
    }

    /** 가사 파일을 삭제한다. */
    suspend fun delete(songNo: Int): Boolean = withContext(Dispatchers.IO) {
        val f = fileFor(songNo) ?: return@withContext false
        val ok = f.delete()
        if (ok) LyricsIndex.invalidate()
        ok
    }

    /** 기존 파일의 인코딩을 추측한다 (저장 시 원래 인코딩 유지용) */
    private fun detectCharset(f: File): java.nio.charset.Charset {
        val bytes = runCatching { f.readBytes() }.getOrNull() ?: return Charsets.UTF_8
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                .decode(java.nio.ByteBuffer.wrap(bytes))
            Charsets.UTF_8
        } catch (_: Exception) { cp949() }
    }
}
