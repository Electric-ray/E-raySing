package com.example.eraysing.data

import org.junit.Assert.*
import org.junit.Test

class OkmFileTest {

    private fun b(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
    private fun u16(d: ByteArray, o: Int, v: Int) { d[o] = v.toByte(); d[o + 1] = (v shr 8).toByte() }
    private fun u32(d: ByteArray, o: Int, v: Int) { u16(d, o, v and 0xFFFF); u16(d, o + 2, v ushr 16) }

    // Johab "왕십리"
    private val wangsimni = b(0xB5, 0xD7, 0xAF, 0xB3, 0x9F, 0xA1)

    /** 120BPM, 192 PPQ, 템포 이벤트 하나뿐인 SMF */
    private val smf = b(
        0x4D, 0x54, 0x68, 0x64, 0, 0, 0, 6, 0, 0, 0, 1, 0, 0xC0,
        0x4D, 0x54, 0x72, 0x6B, 0, 0, 0, 11,
        0x00, 0xFF, 0x51, 0x03, 0x07, 0xA1, 0x20,
        0x00, 0xFF, 0x2F, 0x00
    )

    /** 텍스트: 0x07(페이지) 0x0D(줄) 왕십리 → 바이트 위치 0, 1, 2(왕), 4(십), 6(리) */
    private fun buildOkm(sig: String = "Oksori Music File"): ByteArray {
        val text = b(0x07, 0x0D) + wangsimni
        fun rec(tick: Int, off: Int, type: Int) = b(tick and 0xFF, tick shr 8, off and 0xFF, off shr 8, type)
        val sync = rec(0, 0, 1) + rec(100, 2, 2) + rec(150, 4, 2) + rec(200, 6, 2)
        val out = ByteArray(0x310 + smf.size + sync.size + text.size)
        sig.toByteArray(Charsets.ISO_8859_1).copyInto(out, 0)
        wangsimni.copyInto(out, 0x27)
        u32(out, 0x1AE, sync.size); u16(out, 0x1B2, text.size); u32(out, 0x1CE, smf.size); u16(out, 0x1D2, 0)
        var p = 0x310
        for (part in listOf(smf, sync, text)) for (x in part) out[p++] = (x.toInt() xor 0xA8).toByte()
        return out
    }

    @Test fun signature() {
        assertTrue(OkmFile.isOkm(buildOkm()))
        assertFalse(OkmFile.isOkm(smf))
        // 다른 제조사(hansol) 포맷은 해석하지 않는다
        assertNull(OkmFile.parse(buildOkm("hansol Music File ")))
    }

    @Test fun decryptsSmfAndReadsTitle() {
        val c = OkmFile.parse(buildOkm())!!
        assertArrayEquals(smf, c.smf)
        assertEquals("왕십리", c.title)
        assertFalse(c.hasOplInstruments)
    }

    @Test fun lyricsAreSplitIntoLines() {
        val c = OkmFile.parse(buildOkm())!!
        assertEquals("왕십리", c.lyrics)
    }

    @Test fun syncTickUnitIsTenSmfTicks() {
        // 싱크 틱 100 → SMF 틱 1000 → 192PPQ·500000µs/박 에서 2604ms
        val s = OkmFile.parse(buildOkm())!!.synced!!
        assertEquals(1, s.lines.size)
        assertArrayEquals(longArrayOf(2604, 3906, 5208), s.lines[0].charMs)
        assertEquals(-1, s.activeLine(2000))
        assertEquals(0, s.activeLine(2604))
        assertEquals(0, s.lines[0].sungCount(2000).coerceAtLeast(0))
        assertEquals(2, s.lines[0].sungCount(4000))
        assertEquals(3, s.lines[0].sungCount(9999))
    }

    @Test fun holdMarkersAreDropped() {
        // "왕" + "- "(음 늘임) + "십"
        val data = b(0xB5, 0xD7, 0x2D, 0x20, 0xAF, 0xB3)
        assertEquals("왕십", OkmFile.decodeJohab(data, dropIsolatedLatin = true, dropHoldMarkers = true))
    }

    @Test fun offsetsFollowDecodedCharacters() {
        val offs = ArrayList<Int>()
        val s = OkmFile.decodeJohab(b(0x20) + wangsimni + b(0x20), false, false, offs, baseOffset = 10)
        assertEquals("왕십리", s)
        assertEquals(listOf(11, 13, 15), offs)
    }

    @Test fun truncatedFileIsRejected() {
        assertNull(OkmFile.parse(buildOkm().copyOf(0x100)))
    }
}
