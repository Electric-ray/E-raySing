package com.example.eraysing.data

/** 파일명 파싱 결과 */
data class ParsedSong(
    val title: String,
    val singer: String,
    val songNo: Int,
    /** 파일명에 적힌 원문 곡번호 (예: "03751") */
    val songNoText: String
)

/**
 * `제목-가수-곡번호.mid` 파서.
 * 제목·가수에 하이픈이 들어갈 수 있으므로 **뒤에서부터** 분리한다:
 * 마지막 토큰 = 곡번호(숫자만), 그 앞 토큰 = 가수, 나머지 = 제목.
 * (가수명 자체에 하이픈이 있으면 오인될 수 있음 — CSV 보정으로 해결 예정)
 */
object FileNameParser {

    private val EXTS = listOf(".midi", ".mid", ".kar", ".okm", ".okw")

    fun isMidiFile(name: String): Boolean {
        val l = name.lowercase()
        return EXTS.any { l.endsWith(it) }
    }

    fun stripExtension(name: String): String {
        val l = name.lowercase()
        val ext = EXTS.firstOrNull { l.endsWith(it) } ?: return name
        return name.substring(0, name.length - ext.length)
    }

    /** 규약에 맞지 않으면 null */
    fun parse(fileName: String): ParsedSong? {
        val base = stripExtension(fileName)
        val last = base.lastIndexOf('-')
        if (last <= 0) return null
        val noText = base.substring(last + 1).trim()
        if (noText.isEmpty() || noText.length > 9 || !noText.all { it in '0'..'9' }) return null
        val rest = base.substring(0, last)
        val prev = rest.lastIndexOf('-')
        if (prev <= 0) return null
        val title = rest.substring(0, prev).trim()
        val singer = rest.substring(prev + 1).trim()
        if (title.isEmpty()) return null
        return ParsedSong(title, singer, noText.toInt(), noText)
    }
}
