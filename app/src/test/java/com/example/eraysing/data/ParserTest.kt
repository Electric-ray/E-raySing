package com.example.eraysing.data

import org.junit.Assert.*
import org.junit.Test

class FileNameParserTest {

    @Test fun basic() {
        val p = FileNameParser.parse("사나이 눈물-나훈아-03751.mid")!!
        assertEquals("사나이 눈물", p.title)
        assertEquals("나훈아", p.singer)
        assertEquals(3751, p.songNo)
        assertEquals("03751", p.songNoText)
    }

    @Test fun parenthesesInTitleAndSinger() {
        val p = FileNameParser.parse("사계(Hiphop Ver.)-거북이(Turtles)-07884.mid")!!
        assertEquals("사계(Hiphop Ver.)", p.title)
        assertEquals("거북이(Turtles)", p.singer)
        assertEquals(7884, p.songNo)
    }

    @Test fun titleWithFeatAndComma() {
        val p = FileNameParser.parse("사고 치고 싶어 (Feat.손담비,이하늘)-이블-46584.mid")!!
        assertEquals("사고 치고 싶어 (Feat.손담비,이하늘)", p.title)
        assertEquals("이블", p.singer)
    }

    @Test fun hyphenInTitleSplitsFromTheEnd() {
        val p = FileNameParser.parse("Rock-n-Roll Star-Oasis-12345.mid")!!
        assertEquals("Rock-n-Roll Star", p.title)
        assertEquals("Oasis", p.singer)
        assertEquals(12345, p.songNo)
    }

    @Test fun upperCaseExtension() {
        assertNotNull(FileNameParser.parse("A-B-00001.MID"))
        assertTrue(FileNameParser.isMidiFile("x.MID"))
        assertFalse(FileNameParser.isMidiFile("x.txt"))
    }

    @Test fun failures() {
        assertNull(FileNameParser.parse("제목만.mid"))
        assertNull(FileNameParser.parse("제목-가수.mid"))          // 곡번호 없음
        assertNull(FileNameParser.parse("제목-가수-abc.mid"))      // 숫자 아님
        assertNull(FileNameParser.parse("제목-가수-.mid"))
        assertNull(FileNameParser.parse("-가수-12345.mid"))        // 제목 없음
        assertNull(FileNameParser.parse("제목-가수-12345678901.mid")) // 너무 김
    }
}

class HangulTest {
    @Test fun chosung() {
        assertEquals("ㅅㄴㅇㄴㅁ", Hangul.chosung("사나이 눈물"))
        assertEquals("ㅅㄱ(hiphopver)".replace("(", "").replace(")", ""), Hangul.chosung("사계(Hiphop Ver.)"))
        assertEquals("ㄱㅂㅇturtles", Hangul.chosung("거북이(Turtles)"))
        assertEquals("ㅅㅇㅅ", Hangul.chosung("ㅅㅇㅅ"))
    }

    @Test fun chosungQuery() {
        assertTrue(Hangul.isChosungQuery("ㅅㅇㅅ"))
        assertTrue(Hangul.isChosungQuery("ㅅ ㅇ"))
        assertFalse(Hangul.isChosungQuery("사ㅇ"))
        assertFalse(Hangul.isChosungQuery(""))
    }

    @Test fun categories() {
        assertEquals(Categories.GANADA, Categories.of("ㄱ"))
        assertEquals(Categories.ETC, Categories.of("기타곡(의식·시상·효과음·동요·민요 등)"))
        assertEquals(Categories.UNSORTED, Categories.of("미분류(파일명 형식 불일치)"))
        assertEquals(Categories.ENGLISH, Categories.of("영문"))
        assertEquals(Categories.JAPANESE, Categories.of("일본곡"))
        assertEquals(Categories.NUMBER, Categories.of("숫자"))
        assertEquals(Categories.HANJA, Categories.of("한자"))
        assertEquals(Categories.UNSORTED, Categories.of(""))
    }
}

class IndexGroupsTest {
    @Test fun groups() {
        assertEquals("ㄴ", IndexGroups.of("나훈아"))
        assertEquals("ㄱ", IndexGroups.of("까치"))        // 쌍자음 합침
        assertEquals("ㅅ", IndexGroups.of("쏘냐"))
        assertEquals("A", IndexGroups.of("abba"))
        assertEquals("B", IndexGroups.of("BTS"))
        assertEquals("#", IndexGroups.of("2NE1"))
        assertEquals("#", IndexGroups.of("嵐"))
        assertEquals("ㅇ", IndexGroups.of("(여자)아이들"))  // 앞의 기호는 건너뜀
        assertEquals("#", IndexGroups.of(""))
    }

    @Test fun order() {
        assertTrue(IndexGroups.order("ㅎ") < IndexGroups.order("A"))
        assertTrue(IndexGroups.order("Z") < IndexGroups.order("#"))
    }
}