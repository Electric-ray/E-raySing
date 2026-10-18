package com.example.eraysing.data

import org.junit.Assert.*
import org.junit.Test

class LyricsDecodeTest {
    private val sample = "사람들은 모두 변하나봐 그래 나도 변했으니까\n모두 변해가는 모습에 나도 따라 변하겠지\nIt's just a\nPiece of my wish"

    @Test fun utf8() {
        assertEquals(sample, decodeLyrics(sample.toByteArray(Charsets.UTF_8)))
    }

    @Test fun utf8WithBom() {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        assertEquals(sample, decodeLyrics(bom + sample.toByteArray(Charsets.UTF_8)))
    }

    @Test fun cp949Fallback() {
        // UTF-8 로는 해석이 안 되므로 CP949 로 재시도해야 한다
        val bytes = sample.toByteArray(cp949())
        assertEquals(sample, decodeLyrics(bytes))
    }

    @Test fun normalizesLineEndingsAndTrims() {
        assertEquals("가\n나\n다", decodeLyrics("가\r\n나\r다\n\n".toByteArray(Charsets.UTF_8)))
    }

    @Test fun emptyIsEmpty() {
        assertEquals("", decodeLyrics(ByteArray(0)))
    }
}
