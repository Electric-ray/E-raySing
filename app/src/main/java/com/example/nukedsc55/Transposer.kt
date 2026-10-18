package com.example.nukedsc55

/**
 * Transposer — MIDI 메시지 스트림에 반음 단위 전조(키 조절)를 적용한다. 안드로이드 API 없음(JVM 테스트 가능).
 *
 * 규칙
 *  1. Note On/Off 의 노트 번호에 offset 을 더한다 (결과 0~127 로 clamp).
 *  2. 드럼·타악 파트는 전조하지 않는다:
 *     - MIDI 채널 10 (0-based 9) 은 항상 제외
 *     - Bank Select MSB(CC0) 가 드럼/효과음 뱅크(GM2=120, XG SFX=126, XG 드럼=127)인 채널
 *     - GS "Use for Rhythm Part" SysEx 로 리듬 파트가 된 채널 (F0 41 dev 42 12 40 1x 15 mm F7, mm≠0)
 *     - XG Part Mode SysEx 로 드럼이 된 채널 (F0 43 1n 4C 08 pp 07 mm F7, mm≠0)
 *     - (선택) 제외 프로그램 목록 excludedPrograms 에 든 음색
 *     GM/GS/XG 리셋 SysEx 를 만나면 SysEx·뱅크로 인한 드럼 지정은 모두 해제된다.
 *  3. 불협(stuck note) 방지: Note On 때 실제로 보낸 노트 번호를 (채널, 원래 노트)별로 기록해 두고,
 *     Note Off 는 기록된 값으로 짝을 맞춘다. 재생 중 키가 바뀌어도 이미 울리는 노트는 원래 오프셋으로
 *     정상 종료되고, 이후 새 노트부터 새 오프셋이 적용된다.
 *
 * 스레드: 호출자가 동기화한다 (MidiFilePlayer 는 자신의 lock 안에서만 호출).
 */
class Transposer {

    companion object {
        /** Bank Select MSB 가 이 값이면 드럼/효과음 계열로 보고 전조하지 않는다 */
        private val DRUM_BANKS = setOf(120, 126, 127)
        const val RHYTHM_CHANNEL = 9
    }

    /** 현재 전조량 (반음). 0 이면 통과. */
    var semitones: Int = 0

    /** 전조에서 제외할 프로그램 번호(0~127). 기본은 비어 있음. */
    var excludedPrograms: Set<Int> = emptySet()

    private val bankDrum = BooleanArray(16)
    private val sysexDrum = BooleanArray(16)
    private val program = IntArray(16)
    // (채널, 원래 노트) → 실제로 보낸 노트들 (먼저 울린 것부터)
    private val active = Array(16) { arrayOfNulls<ArrayDeque<Int>>(128) }

    /** 곡 시작/시크/로드 시: 드럼 지정·프로그램·진행 중 노트 기록을 모두 초기화 (semitones 는 유지) */
    fun resetState() {
        bankDrum.fill(false)
        sysexDrum.fill(false)
        program.fill(0)
        clearActive()
    }

    /** 진행 중 노트 기록만 비움 (엔진의 All Notes Off 와 함께 호출) */
    fun clearActive() {
        for (ch in 0 until 16) active[ch].fill(null)
    }

    /** 이 채널이 전조 대상에서 제외되는지 */
    fun isExcluded(ch: Int): Boolean =
        ch == RHYTHM_CHANNEL || bankDrum[ch] || sysexDrum[ch] || program[ch] in excludedPrograms

    /**
     * 메시지 1개를 처리해 실제로 보낼 메시지를 돌려준다.
     * 바뀌지 않으면 같은 배열, 노트 번호가 바뀌면 새 배열 (원본은 재생마다 재사용되므로 절대 수정하지 않는다).
     */
    fun process(m: ByteArray): ByteArray {
        if (m.isEmpty()) return m
        val st = m[0].toInt() and 0xFF
        if (st == 0xF0) { observeSysex(m); return m }
        if (st < 0x80 || st >= 0xF0) return m
        val ch = st and 0x0F
        return when (st and 0xF0) {
            0xB0 -> {
                if (m.size >= 3 && m[1].toInt() == 0) bankDrum[ch] = (m[2].toInt() and 0x7F) in DRUM_BANKS
                m
            }
            0xC0 -> { if (m.size >= 2) program[ch] = m[1].toInt() and 0x7F; m }
            0x90 -> if (m.size < 3) m
                    else if ((m[2].toInt() and 0x7F) == 0) noteOff(m, ch) // 벨로시티 0 = Note Off
                    else noteOn(m, ch)
            0x80 -> if (m.size < 3) m else noteOff(m, ch)
            0xA0 -> if (m.size < 3) m else polyPressure(m, ch)
            else -> m
        }
    }

    private fun noteOn(m: ByteArray, ch: Int): ByteArray {
        if (isExcluded(ch)) return m // 제외 파트: 기록 없이 원음 그대로
        val note = m[1].toInt() and 0x7F
        val sent = (note + semitones).coerceIn(0, 127)
        // offset 이 0 이어도 기록한다: 같은 음이 겹쳐 울릴 때 Off 짝이 어긋나지 않도록
        (active[ch][note] ?: ArrayDeque<Int>().also { active[ch][note] = it }).addLast(sent)
        return withNote(m, sent)
    }

    private fun noteOff(m: ByteArray, ch: Int): ByteArray {
        val note = m[1].toInt() and 0x7F
        val q = active[ch][note]
        if (q == null || q.isEmpty()) return m // 기록 없음(제외 파트이거나 일시정지/시크로 기록이 지워진 경우): 그대로
        return withNote(m, q.removeFirst())
    }

    private fun polyPressure(m: ByteArray, ch: Int): ByteArray {
        val note = m[1].toInt() and 0x7F
        val q = active[ch][note]
        if (q == null || q.isEmpty()) return m
        return withNote(m, q.last())
    }

    private fun withNote(m: ByteArray, note: Int): ByteArray {
        if ((m[1].toInt() and 0x7F) == note) return m
        return m.copyOf().also { it[1] = note.toByte() }
    }

    // ── SysEx 관찰: 리셋 / GS 리듬 파트 / XG 파트 모드 ──

    private fun observeSysex(m: ByteArray) {
        fun b(i: Int) = if (i < m.size) m[i].toInt() and 0xFF else -1
        when {
            // GM System On: F0 7E dev 09 01 F7
            b(1) == 0x7E && b(3) == 0x09 && b(4) == 0x01 -> clearDrumFlags()
            // GS Reset: F0 41 dev 42 12 40 00 7F 00 41 F7
            b(1) == 0x41 && b(3) == 0x42 && b(4) == 0x12 && b(5) == 0x40 && b(6) == 0x00 && b(7) == 0x7F -> clearDrumFlags()
            // XG System On: F0 43 1n 4C 00 00 7E 00 F7
            b(1) == 0x43 && b(3) == 0x4C && b(4) == 0x00 && b(5) == 0x00 && b(6) == 0x7E -> clearDrumFlags()
            // GS Use for Rhythm Part: F0 41 dev 42 12 40 1x 15 mm cs F7
            b(1) == 0x41 && b(3) == 0x42 && b(4) == 0x12 && b(5) == 0x40 && (b(6) and 0xF0) == 0x10 && b(7) == 0x15 && b(8) >= 0 -> {
                val x = b(6) and 0x0F
                // 블록 0x10 = 파트 10(채널 10), 0x11~0x19 = 파트 1~9, 0x1A~0x1F = 파트 11~16 (파트 n = 채널 n 가정)
                val ch = if (x == 0) 9 else if (x <= 9) x - 1 else x
                sysexDrum[ch] = b(8) != 0
            }
            // XG Part Mode: F0 43 1n 4C 08 pp 07 mm F7 (pp = 파트 0~15, mm: 0=보통, 그 외=드럼)
            b(1) == 0x43 && b(3) == 0x4C && b(4) == 0x08 && b(6) == 0x07 && b(7) >= 0 -> {
                val pp = b(5)
                if (pp in 0..15) sysexDrum[pp] = b(7) != 0
            }
        }
    }

    private fun clearDrumFlags() {
        bankDrum.fill(false)
        sysexDrum.fill(false)
    }
}
