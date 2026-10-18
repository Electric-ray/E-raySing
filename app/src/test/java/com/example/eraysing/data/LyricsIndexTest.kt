package com.example.eraysing.data

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LyricsIndexTest {

    @get:Rule val tmp = TemporaryFolder()
    private lateinit var root: File

    private fun file(rel: String, text: String = rel): File =
        File(root, rel).also { it.parentFile.mkdirs(); it.writeText(text, Charsets.UTF_8) }

    @Before fun setUp() {
        root = tmp.newFolder("가사")
        LyricsIndex.invalidate() // 전역 목록이 테스트끼리 섞이지 않게
    }

    @After fun tearDown() { LyricsIndex.invalidate() }

    private fun layout() {
        file("100.txt", "root-100")
        file("readme.txt")
        file("sub/200.txt", "sub-200")
        file("sub/100.txt", "sub-100")        // 같은 곡번호가 하위 폴더에도 있음
        file("sub/deep/00300.txt", "deep-300") // 0 패딩, 2단계 하위
        file("sub/x_1.txt")                    // 숫자만이 아닌 이름
        file("sub/UPPER/400.TXT", "upper-400") // 확장자 대문자
    }

    @Test fun findsFilesInSubfoldersAtAnyDepth() {
        layout()
        val m = LyricsIndex.build(root)
        assertEquals(setOf(100, 200, 300, 400), m.keys)
        assertEquals("00300.txt", m.getValue(300).name)
        assertEquals("400.TXT", m.getValue(400).name)
    }

    @Test fun shallowestFolderWinsOnDuplicateNumbers() {
        layout()
        val f = LyricsIndex.build(root).getValue(100)
        assertEquals(File(root, "100.txt"), f) // 하위 폴더의 sub/100.txt 가 아니라 최상위 파일
    }

    @Test fun ignoresNonNumericNames() {
        layout()
        val names = LyricsIndex.build(root).values.map { it.name }
        assertFalse("readme.txt" in names)
        assertFalse("x_1.txt" in names)
    }

    @Test fun missingFolderGivesEmptyIndex() {
        assertTrue(LyricsIndex.build(File(root, "없는폴더")).isEmpty())
    }

    @Test fun loaderFindsLyricsInSubfoldersAndReadsThem() = runBlocking {
        layout()
        val loader = LyricsLoader(dirOverride = root)
        assertEquals(LyricsLoader.Result.Found("deep-300"), loader.load(300))
        assertEquals(LyricsLoader.Result.Found("sub-200"), loader.load(200))
        assertEquals(LyricsLoader.Result.Missing, loader.load(999))
    }

    @Test fun newFileInRootIsFoundWithoutRescanButSubfolderNeedsRescan() {
        layout()
        val loader = LyricsLoader(dirOverride = root)
        assertNotNull(loader.fileFor(200))           // 목록을 만든다

        file("777.txt", "late-root")                  // 스캔 뒤에 최상위에 추가
        assertNotNull(loader.fileFor(777))           // 최상위는 직접 확인하므로 바로 찾는다

        file("sub/888.txt", "late-sub")               // 스캔 뒤에 하위 폴더에 추가
        assertNull(loader.fileFor(888))              // 목록에 없음 → 폴더 스캔(새로고침) 필요
        LyricsIndex.rebuild(root)
        assertNotNull(loader.fileFor(888))           // 새로고침 후에는 찾는다
    }

    @Test fun switchingFolderRebuildsIndex() {
        layout()
        val other = tmp.newFolder("다른가사")
        File(other, "x").mkdirs()
        File(other, "x/500.txt").writeText("other-500")

        assertNotNull(LyricsLoader(dirOverride = root).fileFor(200))
        val loader2 = LyricsLoader(dirOverride = other)
        assertNotNull(loader2.fileFor(500))          // 다른 폴더로 바꾸면 그 폴더 기준으로 다시 만든다
        assertNull(loader2.fileFor(200))
    }
}
