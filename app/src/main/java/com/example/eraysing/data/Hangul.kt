package com.example.eraysing.data

/** 한글 초성 유틸 */
object Hangul {
    private const val CHO = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"

    fun isSyllable(c: Char) = c in '\uAC00'..'\uD7A3'
    fun isChosungJamo(c: Char) = c in CHO

    /**
     * 초성 문자열. 한글 음절 → 초성, 호환 자모는 그대로, 영문/숫자는 소문자,
     * 공백·기호는 제거한다. 예) "사나이 눈물" → "ㅅㄴㅇㄴㅁ"
     */
    fun chosung(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) {
            when {
                isSyllable(c) -> sb.append(CHO[(c - '\uAC00') / 588])
                isChosungJamo(c) -> sb.append(c)
                c.isLetterOrDigit() -> sb.append(c.lowercaseChar())
            }
        }
        return sb.toString()
    }

    /** 검색어가 초성 자음으로만 이루어졌는지 (공백 무시) */
    fun isChosungQuery(q: String): Boolean {
        val t = q.filter { !it.isWhitespace() }
        return t.isNotEmpty() && t.all { isChosungJamo(it) }
    }
}

/** 최상위 폴더명 → 분류 */
object Categories {
    const val GANADA = "가나다"
    const val ENGLISH = "영문"
    const val JAPANESE = "일본곡"
    const val NUMBER = "숫자"
    const val HANJA = "한자"
    const val ETC = "기타곡"
    const val UNSORTED = "미분류"

    /** 폴더명이 길고 괄호가 붙어 있어("기타곡(의식·시상…)") 앞부분으로 판별한다. */
    fun of(topFolder: String): String = when {
        topFolder.isEmpty() -> UNSORTED
        topFolder.startsWith("기타곡") -> ETC
        topFolder.startsWith("미분류") -> UNSORTED
        topFolder.startsWith("영문") -> ENGLISH
        topFolder.startsWith("일본곡") -> JAPANESE
        topFolder.startsWith("숫자") -> NUMBER
        topFolder.startsWith("한자") -> HANJA
        topFolder.length == 1 && Hangul.isChosungJamo(topFolder[0]) -> GANADA
        else -> ETC
    }
}

/** 가수 목록의 초성 점프 바용 그룹: ㄱ~ㅎ(쌍자음은 기본 자음에 합침) → A~Z → # */
object IndexGroups {
    val HANGUL = listOf("ㄱ", "ㄴ", "ㄷ", "ㄹ", "ㅁ", "ㅂ", "ㅅ", "ㅇ", "ㅈ", "ㅊ", "ㅋ", "ㅌ", "ㅍ", "ㅎ")
    val LATIN = ('A'..'Z').map { it.toString() }
    const val OTHER = "#"
    val ALL: List<String> = HANGUL + LATIN + OTHER

    private fun merge(c: Char): String = when (c) {
        'ㄲ' -> "ㄱ"; 'ㄸ' -> "ㄷ"; 'ㅃ' -> "ㅂ"; 'ㅆ' -> "ㅅ"; 'ㅉ' -> "ㅈ"
        else -> c.toString()
    }

    /** 이름의 첫 글자(문자/숫자)로 그룹 결정. 한자·일본어·숫자 등은 "#" */
    fun of(name: String): String {
        val c = name.firstOrNull { it.isLetterOrDigit() } ?: return OTHER
        return when {
            Hangul.isSyllable(c) -> merge(Hangul.chosung(c.toString())[0])
            Hangul.isChosungJamo(c) -> merge(c)
            c in 'A'..'Z' -> c.toString()
            c in 'a'..'z' -> c.uppercaseChar().toString()
            else -> OTHER
        }
    }

    fun order(group: String): Int = ALL.indexOf(group).let { if (it < 0) ALL.size else it }
}