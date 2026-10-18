package com.example.nukedsc55

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class TransposerTest {

    private fun on(ch: Int, n: Int, v: Int = 100) = byteArrayOf((0x90 or ch).toByte(), n.toByte(), v.toByte())
    private fun off(ch: Int, n: Int) = byteArrayOf((0x80 or ch).toByte(), n.toByte(), 0)
    private fun cc(ch: Int, c: Int, v: Int) = byteArrayOf((0xB0 or ch).toByte(), c.toByte(), v.toByte())
    private fun pc(ch: Int, p: Int) = byteArrayOf((0xC0 or ch).toByte(), p.toByte())
    private fun sysex(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }
    private fun note(m: ByteArray) = m[1].toInt() and 0x7F

    @Test fun passesThroughWhenZero() {
        val t = Transposer()
        assertEquals(60, note(t.process(on(0, 60))))
        assertEquals(60, note(t.process(off(0, 60))))
    }

    @Test fun transposesNoteOnAndOff() {
        val t = Transposer().apply { semitones = 2 }
        assertEquals(62, note(t.process(on(0, 60))))
        assertEquals(62, note(t.process(off(0, 60))))
    }

    @Test fun keepsStatusAndVelocity() {
        val t = Transposer().apply { semitones = 3 }
        val out = t.process(on(5, 60, 77))
        assertEquals(0x95, out[0].toInt() and 0xFF)
        assertEquals(77, out[2].toInt())
    }

    @Test fun clampsToValidRange() {
        val up = Transposer().apply { semitones = 12 }
        assertEquals(127, note(up.process(on(0, 120))))
        assertEquals(127, note(up.process(off(0, 120))))
        val down = Transposer().apply { semitones = -12 }
        assertEquals(0, note(down.process(on(0, 5))))
        assertEquals(0, note(down.process(off(0, 5))))
    }

    @Test fun doesNotMutateOriginalMessage() {
        val t = Transposer().apply { semitones = 5 }
        val m = on(0, 60)
        t.process(m)
        assertEquals(60, note(m)) // 원본은 재생마다 재사용되므로 바뀌면 안 된다
    }

    @Test fun channel10IsNeverTransposed() {
        val t = Transposer().apply { semitones = 5 }
        assertEquals(36, note(t.process(on(9, 36))))
        assertEquals(36, note(t.process(off(9, 36))))
    }

    @Test fun bankSelectDrumBanksAreExcluded() {
        for (bank in listOf(120, 126, 127)) {
            val t = Transposer().apply { semitones = 4 }
            t.process(cc(2, 0, bank))
            assertEquals("bank $bank", 40, note(t.process(on(2, 40))))
            // 멜로디 뱅크로 돌아오면 다시 전조된다
            t.process(cc(2, 0, 0))
            assertEquals(44, note(t.process(on(2, 40))))
        }
    }

    @Test fun gsRhythmPartSysex() {
        val t = Transposer().apply { semitones = 3 }
        // 파트 1(채널 1, idx0)을 리듬 파트로: F0 41 10 42 12 40 11 15 01 cs F7
        t.process(sysex(0xF0, 0x41, 0x10, 0x42, 0x12, 0x40, 0x11, 0x15, 0x01, 0x00, 0xF7))
        assertEquals(60, note(t.process(on(0, 60))))
        assertEquals(63, note(t.process(on(1, 60)))) // 다른 채널은 영향 없음
        // 다시 일반 파트로
        t.process(sysex(0xF0, 0x41, 0x10, 0x42, 0x12, 0x40, 0x11, 0x15, 0x00, 0x00, 0xF7))
        assertEquals(63, note(t.process(on(0, 60))))
    }

    @Test fun gsRhythmPartBlockMapping() {
        val t = Transposer().apply { semitones = 3 }
        // 블록 0x1A = 파트 11 = 채널 idx 10
        t.process(sysex(0xF0, 0x41, 0x10, 0x42, 0x12, 0x40, 0x1A, 0x15, 0x02, 0x00, 0xF7))
        assertEquals(60, note(t.process(on(10, 60))))
        assertEquals(63, note(t.process(on(11, 60))))
    }

    @Test fun xgPartModeSysex() {
        val t = Transposer().apply { semitones = 3 }
        // F0 43 10 4C 08 pp 07 mm F7 (pp=3 → 채널 idx3 이 드럼)
        t.process(sysex(0xF0, 0x43, 0x10, 0x4C, 0x08, 0x03, 0x07, 0x01, 0xF7))
        assertEquals(60, note(t.process(on(3, 60))))
        t.process(sysex(0xF0, 0x43, 0x10, 0x4C, 0x08, 0x03, 0x07, 0x00, 0xF7))
        assertEquals(63, note(t.process(on(3, 60))))
    }

    @Test fun resetSysexClearsDrumAssignments() {
        val t = Transposer().apply { semitones = 3 }
        t.process(sysex(0xF0, 0x41, 0x10, 0x42, 0x12, 0x40, 0x11, 0x15, 0x01, 0x00, 0xF7))
        t.process(cc(4, 0, 127))
        // GM System On → 모두 해제
        t.process(sysex(0xF0, 0x7E, 0x7F, 0x09, 0x01, 0xF7))
        assertEquals(63, note(t.process(on(0, 60))))
        assertEquals(63, note(t.process(on(4, 60))))
        // GS Reset / XG System On 도 마찬가지
        t.process(cc(4, 0, 127))
        t.process(sysex(0xF0, 0x41, 0x10, 0x42, 0x12, 0x40, 0x00, 0x7F, 0x00, 0x41, 0xF7))
        assertEquals(64, note(t.process(on(4, 61))))
        t.process(cc(4, 0, 127))
        t.process(sysex(0xF0, 0x43, 0x10, 0x4C, 0x00, 0x00, 0x7E, 0x00, 0xF7))
        assertEquals(63, note(t.process(on(4, 60))))
        // 채널 10 은 리셋 후에도 여전히 제외
        assertEquals(36, note(t.process(on(9, 36))))
    }

    @Test fun excludedProgramsAreSkipped() {
        val t = Transposer().apply { semitones = 2; excludedPrograms = setOf(47) }
        t.process(pc(0, 47))
        assertEquals(60, note(t.process(on(0, 60))))
        t.process(pc(0, 0))
        assertEquals(62, note(t.process(on(0, 60))))
    }

    @Test fun keyChangeWhileNoteSoundsKeepsOriginalOffsetUntilNoteOff() {
        val t = Transposer().apply { semitones = 2 }
        assertEquals(62, note(t.process(on(0, 60))))
        t.semitones = 0 // 소리 나는 중에 키를 원음으로
        assertEquals(62, note(t.process(off(0, 60)))) // 이미 울린 노트는 기록된 값(62)으로 끝나야 한다
        assertEquals(60, note(t.process(on(0, 60))))  // 새 노트는 새 오프셋
        assertEquals(60, note(t.process(off(0, 60))))
    }

    @Test fun overlappingSameNoteAcrossKeyChangePairsInOrder() {
        val t = Transposer().apply { semitones = 2 }
        assertEquals(62, note(t.process(on(0, 60))))
        t.semitones = -2
        assertEquals(58, note(t.process(on(0, 60)))) // 같은 노트가 겹쳐 울림
        assertEquals(62, note(t.process(off(0, 60))))
        assertEquals(58, note(t.process(off(0, 60))))
    }

    @Test fun velocityZeroNoteOnActsAsNoteOff() {
        val t = Transposer().apply { semitones = 2 }
        assertEquals(62, note(t.process(on(0, 60))))
        t.semitones = 0
        assertEquals(62, note(t.process(on(0, 60, 0)))) // 벨로시티 0 = Off, 기록된 62 로
    }

    @Test fun polyPressureFollowsActiveNote() {
        val t = Transposer().apply { semitones = 2 }
        t.process(on(0, 60))
        val ap = byteArrayOf(0xA0.toByte(), 60, 50)
        assertEquals(62, note(t.process(ap)))
    }

    @Test fun resetStateForgetsActiveNotes() {
        val t = Transposer().apply { semitones = 2 }
        t.process(on(0, 60))
        t.resetState() // 시크/정지 등: 울리던 노트는 이미 꺼졌다
        assertEquals(60, note(t.process(off(0, 60)))) // 기록이 없으므로 그대로
        // 이전 기록이 새 노트의 Off 와 엉키지 않는다
        assertEquals(62, note(t.process(on(0, 60))))
        assertEquals(62, note(t.process(off(0, 60))))
    }

    @Test fun noStuckNotesInRandomSession() {
        val rnd = Random(1234)
        val t = Transposer()
        val sounding = HashMap<Pair<Int, Int>, Int>() // (채널, 실제 보낸 노트) → 개수
        val pending = ArrayList<Pair<Int, Int>>()     // 아직 Off 가 안 온 (채널, 원래 노트)
        repeat(20000) {
            when (rnd.nextInt(5)) {
                0 -> t.semitones = rnd.nextInt(-12, 13)
                1, 2 -> {
                    val ch = rnd.nextInt(16); val n = rnd.nextInt(128)
                    val out = t.process(on(ch, n))
                    val key = ch to note(out)
                    sounding[key] = (sounding[key] ?: 0) + 1
                    pending.add(ch to n)
                }
                else -> if (pending.isNotEmpty()) {
                    val (ch, n) = pending.removeAt(rnd.nextInt(pending.size))
                    val out = t.process(off(ch, n))
                    val key = ch to note(out)
                    val c = sounding[key] ?: 0
                    assertTrue("Off 가 울린 적 없는 노트를 끔: ch=$ch note=${note(out)}", c > 0)
                    sounding[key] = c - 1
                }
            }
        }
        // 남은 Off 를 모두 처리하면 걸린 노트가 없어야 한다 (드럼 채널은 원음 그대로이므로 포함)
        for ((ch, n) in pending) {
            val out = t.process(off(ch, n))
            val key = ch to note(out)
            sounding[key] = (sounding[key] ?: 0) - 1
        }
        // 전조가 같은 음으로 겹치는 경우(같은 채널에서 서로 다른 원음이 같은 실제 음이 되는 경우)도 짝은 맞으므로 0 이어야 한다
        assertTrue(sounding.values.all { it == 0 })
    }
}
