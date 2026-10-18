package com.example.eraysing.data

import java.io.File

/**
 * 가사 폴더 이하(하위 폴더 포함)의 `곡번호.txt` 를 한 번 훑어 만든 "곡번호 → 파일" 목록.
 *
 * 가사 파일이 수만 개일 수 있어 곡을 재생할 때마다 폴더를 뒤지면 느리므로 목록을 보관해 두고 쓴다.
 * 목록은 가사 폴더가 바뀌었거나 처음 쓸 때 만들고, 폴더 스캔/가사 폴더 변경 때 다시 만든다.
 *
 * - 파일명이 숫자만으로 된 .txt 만 대상 (예: 2412.txt, 02412.txt → 곡번호 2412)
 * - 같은 곡번호가 여러 폴더에 있으면 더 얕은 폴더(상위)의 파일을 우선한다
 */
object LyricsIndex {

    private const val MAX_DEPTH = 20 // 심볼릭 링크 순환 등 이상 구조 방어

    @Volatile private var indexedDir: String? = null
    @Volatile private var map: Map<Int, File> = emptyMap()

    /** 폴더를 훑어 목록을 만든다 (저장하지 않음). 폴더가 없으면 빈 목록. */
    fun build(dir: File): Map<Int, File> {
        val result = HashMap<Int, File>()
        if (!dir.isDirectory) return result
        // 너비 우선: 같은 번호면 상위 폴더 파일이 먼저 들어가 우선권을 갖는다
        val queue = ArrayDeque<Pair<File, Int>>()
        queue.addLast(dir to 0)
        while (queue.isNotEmpty()) {
            val (d, depth) = queue.removeFirst()
            val children = d.listFiles() ?: continue
            for (f in children) {
                if (f.isDirectory) {
                    if (depth < MAX_DEPTH) queue.addLast(f to depth + 1)
                } else if (f.name.endsWith(".txt", ignoreCase = true)) {
                    val no = f.name.substringBeforeLast('.').toIntOrNull() ?: continue
                    result.putIfAbsent(no, f)
                }
            }
        }
        return result
    }

    /** 목록을 새로 만들어 보관하고 돌려준다 */
    fun rebuild(dir: File): Map<Int, File> {
        val m = build(dir)
        synchronized(this) {
            indexedDir = dir.absolutePath
            map = m
        }
        return m
    }

    /** 보관된 목록에서 찾는다. 이 폴더로 만든 목록이 없으면 먼저 만든다. */
    fun find(dir: File, songNo: Int): File? {
        if (indexedDir != dir.absolutePath) rebuild(dir)
        return map[songNo]?.takeIf { it.isFile }
    }

    /** 보관된 목록을 버린다 (다음에 쓸 때 다시 만든다) */
    fun invalidate() {
        synchronized(this) {
            indexedDir = null
            map = emptyMap()
        }
    }
}
