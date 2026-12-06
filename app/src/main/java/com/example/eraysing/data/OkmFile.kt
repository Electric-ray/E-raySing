package com.example.eraysing.data

/** 글자 단위로 시각이 붙은 가사 한 줄. charMs[i] = i번째 글자가 "불린 것으로 칠해지는" 시각(ms), 시각을 모르면 -1 */
class SyncedLine(val text: String, val charMs: LongArray) {
    /** 이 줄에서 가장 먼저 칠해지는 시각. 시각 정보가 없으면 -1 */
    val startMs: Long = charMs.filter { it >= 0 }.minOrNull() ?: -1L
    /** posMs 까지 칠해진 글자 수 (charMs 는 앞에서부터 오름차순이므로 앞 글자부터 센다) */
    fun sungCount(posMs: Long): Int {
        var n = 0
        while (n < charMs.size && charMs[n] in 0..posMs) n++
        return n
    }
}

/** 곡 진행에 맞춰 글자를 칠할 수 있는 가사 (OKM 가사 싱크 블록 기반) */
class SyncedLyrics(val lines: List<SyncedLine>) {
    /** posMs 시점에 "현재 줄" = 이미 시작한 줄 중 마지막. 아직 아무 줄도 시작 안 했으면 -1 */
    fun activeLine(posMs: Long): Int {
        var a = -1
        for (i in lines.indices) { val s = lines[i].startMs; if (s in 0..posMs) a = i }
        return a
    }
}

/**
 * 옥소리 노래방(NORE45) 곡 파일 `.OKM` / `.OKW` 해석기.
 *
 * 컨테이너 구조 (JMPlayer 포맷 분석 기록, JJOME / CC BY 4.0, MIT 소스 참고):
 *   0x000  "Oksori Music File" (평문 시그니처)
 *   0x027  제목 (평문 Johab, NUL 종료) — 0x85 부터는 가사 미리보기
 *   0x1AE  가사 싱크 블록 크기 (u32 LE)
 *   0x1B2  가사 텍스트 블록 크기 (u16 LE)
 *   0x1B4  예비 블록 크기 (u16 LE)
 *   0x1CE  MIDI 크기 (u32 LE)
 *   0x1D2  악기 블록 크기 (u16 LE)   ← .OKA(OPL 악기)에서만 의미가 있다
 *   0x15A  멜로디 채널 (0-based)
 *   0x310  본문. 전부 XOR 0xA8: [SMF][싱크][텍스트][예비][악기]
 *
 * 가사 텍스트 블록 (실제 파일로 확인):
 *   0x0D = 화면 한 줄의 끝, 0x07 = 화면(페이지) 넘김, "- " = 음을 늘임 표식. 띄어쓰기는 없다.
 * 가사 싱크 블록: 5바이트 레코드 (u16 틱, u16 텍스트 블록 안의 바이트 위치, u8 종류).
 *   종류 1 = 줄/페이지 구분 바이트(0x0D, 0x07)에 붙은 레코드, 종류 2 = 글자(음절) 하이라이트 시각.
 *   틱 단위는 SMF 틱이 아니라 그 1/10 이다 (SMF 틱 = 싱크 틱 × 10).
 *
 * 확장자가 아니라 시그니처로 판별하므로 임시 복사본(.mid 로 저장됨)에도 동작한다.
 */
object OkmFile {

    private const val SIGNATURE = "Oksori Music File"
    private const val XOR_KEY = 0xA8
    private const val TITLE_OFFSET = 0x27
    private const val PREVIEW_OFFSET = 0x85
    private const val MELODY_CH_OFFSET = 0x15A
    private const val BODY_OFFSET = 0x310

    /** 싱크 레코드의 틱 1 = SMF 틱 10 (멜로디 음표 시작 틱과 ×10 으로 맞는 것을 1,700여 곡 중 표본으로 확인) */
    private const val SYNC_TICK_UNIT = 10

    /** 가사 싱크 레코드 하나: 이 틱(SMF 틱)에 텍스트 블록의 byteOffset 위치 글자를 하이라이트 */
    class SyncRecord(val tick: Int, val textByteOffset: Int)

    class Content(
        /** 복호화한 표준 MIDI 파일 (SmfParser 입력) */
        val smf: ByteArray,
        val title: String,
        /** 줄바꿈은 \n. 가사가 없으면 빈 문자열 */
        val lyrics: String,
        /** 글자 단위 시각이 붙은 가사. 싱크 정보가 없으면 null */
        val synced: SyncedLyrics?,
        /** 멜로디(노래) 채널, 0부터. 헤더 값이 범위 밖이면 -1 */
        val melodyChannel: Int,
        /** 악기 블록이 들어 있으면 true → OPL 용 .OKA 일 가능성이 높다 (프로그램 번호가 GM 이 아님) */
        val hasOplInstruments: Boolean,
        /** 원본 싱크 레코드 */
        val sync: List<SyncRecord>
    )

    fun isOkm(data: ByteArray): Boolean {
        if (data.size < SIGNATURE.length) return false
        for (i in SIGNATURE.indices) if (data[i] != SIGNATURE[i].code.toByte()) return false
        return true
    }

    /**
     * 스캔용: 파일 앞 0x85 바이트만 읽어 내장 제목을 꺼낸다 (전체를 읽지 않아 빠르다).
     * OKM 이 아니거나 제목이 비었으면 null.
     */
    fun peekTitle(file: java.io.File): String? = runCatching {
        val head = ByteArray(PREVIEW_OFFSET)
        val n = file.inputStream().use { it.read(head) }
        if (n < PREVIEW_OFFSET || !isOkm(head)) return@runCatching null
        var end = TITLE_OFFSET
        while (end < PREVIEW_OFFSET && head[end].toInt() != 0) end++
        decodeJohab(head.copyOfRange(TITLE_OFFSET, end), dropIsolatedLatin = false).ifBlank { null }
    }.getOrNull()

    /** 시그니처가 맞지만 구조가 깨졌으면 null */
    fun parse(raw: ByteArray): Content? {
        if (!isOkm(raw) || raw.size < BODY_OFFSET) return null

        val syncSize = u32(raw, 0x1AE)
        val textSize = u16(raw, 0x1B2)
        val midiSizeRaw = u32(raw, 0x1CE)
        val instSize = u16(raw, 0x1D2)

        val avail = raw.size - BODY_OFFSET
        val midiSize = midiSizeRaw.coerceIn(0, avail)
        if (midiSize < 14) return null

        val smf = xorRange(raw, BODY_OFFSET, midiSize)
        if (!(smf[0] == 'M'.code.toByte() && smf[1] == 'T'.code.toByte() && smf[2] == 'h'.code.toByte() && smf[3] == 'd'.code.toByte())) return null

        // 가사 텍스트 / 싱크 (경계를 벗어나면 가사만 포기하고 곡은 재생한다)
        val syncStart = BODY_OFFSET + midiSize
        val textStart = syncStart + syncSize
        var lyrics = ""
        var synced: SyncedLyrics? = null
        var sync: List<SyncRecord> = emptyList()
        if (textSize > 0 && textStart.toLong() + textSize <= raw.size) {
            if (syncSize > 0 && syncStart.toLong() + syncSize <= raw.size) {
                val s = xorRange(raw, syncStart, syncSize)
                val list = ArrayList<SyncRecord>(syncSize / 5)
                var i = 0
                while (i + 5 <= s.size) { list.add(SyncRecord(u16(s, i), u16(s, i + 2))); i += 5 }
                sync = list
            }
            val built = buildLyrics(xorRange(raw, textStart, textSize), sync, TickClock(smf))
            lyrics = built.lines.joinToString("\n") { it.text }
            synced = built.takeIf { b -> b.lines.any { it.startMs >= 0 } && sync.isNotEmpty() }
        }

        val title = run {
            var end = TITLE_OFFSET
            while (end < PREVIEW_OFFSET && end < raw.size && raw[end].toInt() != 0) end++
            decodeJohab(raw.copyOfRange(TITLE_OFFSET, end), dropIsolatedLatin = false)
        }

        val mel = raw[MELODY_CH_OFFSET].toInt() and 0xFF
        return Content(
            smf = smf, title = title, lyrics = lyrics, synced = synced,
            melodyChannel = if (mel in 0..15) mel else -1,
            hasOplInstruments = instSize > 0,
            sync = sync
        )
    }

    // ───────────── 내부 ─────────────

    private fun u16(d: ByteArray, o: Int) = (d[o].toInt() and 0xFF) or ((d[o + 1].toInt() and 0xFF) shl 8)
    private fun u32(d: ByteArray, o: Int): Int {
        val v = u16(d, o).toLong() or (u16(d, o + 2).toLong() shl 16)
        return if (v > Int.MAX_VALUE) Int.MAX_VALUE else v.toInt()
    }

    private fun xorRange(d: ByteArray, off: Int, len: Int): ByteArray {
        val out = ByteArray(len)
        for (i in 0 until len) out[i] = (d[off + i].toInt() xor XOR_KEY).toByte()
        return out
    }

    /**
     * 텍스트 블록 → 줄 목록(+ 글자별 시각). 0x0D 로 줄을 나누고 0x07 은 빈 줄(페이지 구분)로 바꾼다.
     * 글자마다 텍스트 블록 안의 원래 바이트 위치를 기억해 두었다가 싱크 레코드와 짝을 짓는다.
     * 해석하고 나니 비는 줄(싱크 표식뿐인 줄)은 버린다.
     */
    private fun buildLyrics(text: ByteArray, sync: List<SyncRecord>, clock: TickClock): SyncedLyrics {
        val tickAt = HashMap<Int, Int>(sync.size * 2)
        for (r in sync) { val old = tickAt[r.textByteOffset]; if (old == null || r.tick < old) tickAt[r.textByteOffset] = r.tick }

        val outText = ArrayList<String>()
        val outMs = ArrayList<LongArray>()
        fun addBlank() { if (outText.isNotEmpty() && outText.last().isNotEmpty()) { outText.add(""); outMs.add(LongArray(0)) } }

        var segStart = 0
        var cur = java.io.ByteArrayOutputStream()
        fun flush() {
            val raw = cur.toByteArray(); cur = java.io.ByteArrayOutputStream()
            if (raw.isEmpty()) { addBlank(); return }
            val offs = ArrayList<Int>(raw.size)
            val s = decodeJohab(raw, dropIsolatedLatin = true, dropHoldMarkers = true, offsets = offs, baseOffset = segStart)
            if (s.isEmpty()) return
            val ms = LongArray(s.length) { j -> tickAt[offs[j]]?.let { clock.toMs(it * SYNC_TICK_UNIT) } ?: -1L }
            // 시각이 없는 글자(띄어쓰기 등)는 앞 글자 시각을 따라가고, 줄 맨 앞은 처음 아는 시각으로 채운다
            var last = -1L
            for (j in ms.indices) { if (ms[j] < 0) ms[j] = last else last = ms[j] }
            val first = ms.firstOrNull { it >= 0 } ?: -1L
            if (first >= 0) for (j in ms.indices) { if (ms[j] < 0) ms[j] = first else break }
            // 시각은 앞에서 뒤로 줄어들지 않게 (싱크 레코드가 뒤섞여 있어도 칠하기가 거꾸로 가지 않도록)
            var mx = -1L
            for (j in ms.indices) { if (ms[j] >= 0) { if (ms[j] < mx) ms[j] = mx else mx = ms[j] } }
            outText.add(s); outMs.add(ms)
        }
        for (i in text.indices) {
            when (text[i].toInt()) {
                0x0D -> { flush(); segStart = i + 1 }
                0x07 -> { flush(); addBlank(); segStart = i + 1 }
                else -> cur.write(text[i].toInt())
            }
        }
        flush()
        while (outText.isNotEmpty() && outText.last().isEmpty()) { outText.removeAt(outText.lastIndex); outMs.removeAt(outMs.lastIndex) }
        return SyncedLyrics(outText.indices.map { SyncedLine(outText[it], outMs[it]) })
    }

    /** SMF 틱 → 재생 시각(ms). 템포 변경과 SMPTE 를 반영한다. */
    private class TickClock(smf: ByteArray) {
        private var division = 480
        private var smpteTicksPerSec = 0.0
        private val tTick = ArrayList<Long>()
        private val tUs = ArrayList<Int>()
        private val baseUs = ArrayList<Double>()

        init {
            runCatching { scan(smf) }
            // 템포 목록을 틱 순으로 정렬하고 구간별 누적 시간을 미리 계산
            val order = tTick.indices.sortedBy { tTick[it] }
            val ticks = order.map { tTick[it] }
            val uss = order.map { tUs[it] }
            tTick.clear(); tUs.clear()
            if (ticks.isEmpty() || ticks[0] > 0) { tTick.add(0L); tUs.add(500000) }
            tTick.addAll(ticks); tUs.addAll(uss)
            var acc = 0.0
            for (i in tTick.indices) {
                baseUs.add(acc)
                if (i + 1 < tTick.size) acc += (tTick[i + 1] - tTick[i]).toDouble() * tUs[i] / division
            }
        }

        private fun be16(d: ByteArray, p: Int) = ((d[p].toInt() and 0xFF) shl 8) or (d[p + 1].toInt() and 0xFF)
        private fun be32(d: ByteArray, p: Int) = (be16(d, p) shl 16) or be16(d, p + 2)

        private fun scan(d: ByteArray) {
            val div = be16(d, 12)
            if (div and 0x8000 != 0) {
                val fps = when (256 - (div shr 8)) { 29 -> 29.97; else -> (256 - (div shr 8)).toDouble() }
                smpteTicksPerSec = fps * maxOf(div and 0xFF, 1)
            } else division = if (div == 0) 480 else div
            var p = 8 + be32(d, 4)
            while (p + 8 <= d.size) {
                val len = be32(d, p + 4).coerceAtLeast(0)
                val end = minOf(d.size.toLong(), p.toLong() + 8 + len).toInt()
                if (d[p] == 'M'.code.toByte() && d[p + 1] == 'T'.code.toByte() && d[p + 2] == 'r'.code.toByte() && d[p + 3] == 'k'.code.toByte()) {
                    walkTrack(d, p + 8, end)
                }
                p = end
            }
        }

        private fun walkTrack(d: ByteArray, start: Int, end: Int) {
            var p = start; var tick = 0L; var running = 0
            fun varLen(): Long { var v = 0L; var n = 0; while (p < end && n < 4) { val b = d[p++].toInt() and 0xFF; v = (v shl 7) or (b and 0x7F).toLong(); n++; if (b and 0x80 == 0) break }; return v }
            while (p < end) {
                tick += varLen()
                if (p >= end) break
                var st = d[p].toInt() and 0xFF
                if (st < 0x80) { if (running == 0) return; st = running } else { p++; if (st < 0xF0) running = st }
                when {
                    st == 0xFF -> {
                        if (p >= end) return
                        val type = d[p++].toInt() and 0xFF
                        val len = varLen().toInt()
                        if (type == 0x51 && len == 3 && p + 3 <= end) {
                            val us = ((d[p].toInt() and 0xFF) shl 16) or ((d[p + 1].toInt() and 0xFF) shl 8) or (d[p + 2].toInt() and 0xFF)
                            if (us > 0) { tTick.add(tick); tUs.add(us) }
                        }
                        p += len
                        if (type == 0x2F) return
                    }
                    st == 0xF0 || st == 0xF7 -> p += varLen().toInt()
                    st and 0xF0 == 0xC0 || st and 0xF0 == 0xD0 -> p += 1
                    else -> p += 2
                }
            }
        }

        fun toMs(tick: Int): Long {
            if (smpteTicksPerSec > 0) return (tick * 1000.0 / smpteTicksPerSec).toLong()
            var k = 0
            for (i in tTick.indices) { if (tTick[i] <= tick) k = i else break }
            val us = baseUs[k] + (tick - tTick[k]).toDouble() * tUs[k] / division
            return (us / 1000.0).toLong()
        }
    }

    // Johab 조합형 → 유니코드 (JMPlayer okafilehandler.cpp 와 같은 표)
    private val JUNG_MAP = intArrayOf(
        -1, -1, -1, 0, 1, 2, 3, 4, -1, -1, 5, 6, 7, 8, 9, 10,
        -1, -1, 11, 12, 13, 14, 15, 16, -1, -1, 17, 18, 19, 20, -1, -1
    )
    private val JONG_MAP = intArrayOf(
        -1, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14,
        15, 16, -1, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26, 27, -1, -1
    )

    private fun isAlnum(c: Int) = (c in 'a'.code..'z'.code) || (c in 'A'.code..'Z'.code) || (c in '0'.code..'9'.code)
    private fun isAlpha(c: Int) = (c in 'a'.code..'z'.code) || (c in 'A'.code..'Z'.code)

    /**
     * dropIsolatedLatin: 앞뒤가 영숫자가 아닌 외톨이 알파벳 한 글자는 싱크용 제어 표식으로 보고 버린다
     * (JMPlayer 와 같은 휴리스틱). 가사 본문에만 쓰고 제목에는 쓰지 않는다.
     * dropHoldMarkers: '-'(음 늘임, 뒤따르는 빈칸 하나 포함)와 '@' 를 뺀다.
     * offsets: 주면 결과 글자마다 원래 data 안의 위치(+baseOffset)를 담아 준다 (앞뒤 공백을 자른 뒤 결과와 1:1).
     */
    fun decodeJohab(
        data: ByteArray, dropIsolatedLatin: Boolean, dropHoldMarkers: Boolean = false,
        offsets: MutableList<Int>? = null, baseOffset: Int = 0
    ): String {
        val sb = StringBuilder(data.size / 2 + 4)
        val offs = ArrayList<Int>(data.size / 2 + 4)
        var i = 0
        while (i < data.size) {
            val c1 = data[i].toInt() and 0xFF
            if (c1 >= 0x80) {
                if (i + 1 >= data.size) break
                val code = (c1 shl 8) or (data[i + 1].toInt() and 0xFF)
                if (code in 0x8400..0xD3FF) {
                    val cho = (code shr 10) and 0x1F
                    val jung = JUNG_MAP[(code shr 5) and 0x1F]
                    val jong = JONG_MAP[code and 0x1F]
                    val choIdx = if (cho in 2..20) cho - 2 else -1
                    if (choIdx >= 0 && jung >= 0 && jong >= 0) {
                        sb.append((0xAC00 + (choIdx * 21 + jung) * 28 + jong).toChar())
                        offs.add(baseOffset + i)
                    }
                }
                i += 2 // 해석 못 한 2바이트는 싱크/제어 표식으로 보고 건너뛴다
                continue
            }
            if (c1 != 0) {
                // '-' 는 "음을 늘임" 표식(뒤에 빈칸 하나가 붙음), '@' 도 싱크 표식이다. 화면용 가사에서는 뺀다.
                if (dropHoldMarkers && (c1 == '-'.code || c1 == '@'.code)) {
                    i++
                    if (c1 == '-'.code && i < data.size && data[i].toInt() == ' '.code) i++
                    continue
                }
                var skip = false
                if (dropIsolatedLatin && isAlpha(c1)) {
                    val prevAlnum = sb.isNotEmpty() && isAlnum(sb[sb.length - 1].code)
                    val nextAlnum = i + 1 < data.size && isAlnum(data[i + 1].toInt() and 0xFF)
                    skip = !prevAlnum && !nextAlnum
                }
                val ok = isAlnum(c1) || c1.toChar() in " -?!.,()[]/*:;'\"@"
                if (!skip && ok) { sb.append(c1.toChar()); offs.add(baseOffset + i) }
            }
            i++
        }
        // 앞뒤 공백 제거 (offsets 도 같이 맞춘다)
        var a = 0; var b = sb.length
        while (a < b && sb[a].isWhitespace()) a++
        while (b > a && sb[b - 1].isWhitespace()) b--
        offsets?.let { it.clear(); for (j in a until b) it.add(offs[j]) }
        return sb.substring(a, b)
    }
}
