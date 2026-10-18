package com.example.nukedsc55

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** 키 조절 초기화 규칙(5.5): 곡 종료 / 정지 / 새 곡 로드 시 반드시 0, 일시정지·시크에서는 유지 */
class PlayerTransposeTest {

    private class FakeEngine : IEngine {
        val sent = CopyOnWriteArrayList<ByteArray>()
        override var onStatus: ((String) -> Unit)? = null
        override val engineRunning = true
        override fun getNativeSampleRate() = 44100
        override fun dispatchMidi(bytes: ByteArray) { sent.add(bytes.copyOf()) }
        override fun allNotesOff() {}
        override fun resetEngine(hard: Boolean) {}
        override fun stop() {}
    }

    private fun shortSong(): MidiSequence {
        val on = byteArrayOf(0x90.toByte(), 60, 100)
        val off = byteArrayOf(0x80.toByte(), 60, 0)
        val drumOn = byteArrayOf(0x99.toByte(), 36, 100)
        return MidiSequence(
            timesUs = longArrayOf(0L, 0L, 100_000L),
            messages = arrayOf(on, drumOn, off),
            durationUs = 200_000L
        )
    }

    private fun noteMessages(e: FakeEngine, status: Int) =
        e.sent.filter { (it[0].toInt() and 0xFF) == status }.map { it[1].toInt() }

    @Test fun setTransposeIsClampedToLimit() {
        val p = MidiFilePlayer({ FakeEngine() })
        p.setTranspose(99); assertEquals(MidiFilePlayer.MAX_TRANSPOSE, p.transpose)
        p.setTranspose(-99); assertEquals(-MidiFilePlayer.MAX_TRANSPOSE, p.transpose)
    }

    @Test fun loadResetsTranspose() {
        val p = MidiFilePlayer({ FakeEngine() })
        p.load(shortSong())
        p.setTranspose(5)
        p.load(shortSong()) // 다른 곡으로 교체
        assertEquals(0, p.transpose)
    }

    @Test fun stopResetsTranspose() {
        val p = MidiFilePlayer({ FakeEngine() })
        p.load(shortSong())
        p.setTranspose(3)
        p.stop()
        assertEquals(0, p.transpose)
    }

    @Test fun pauseAndSeekKeepTranspose() {
        val p = MidiFilePlayer({ FakeEngine() })
        p.load(shortSong())
        p.setTranspose(4)
        p.play()
        p.pause()
        assertEquals(4, p.transpose)
        p.seekTo(0)
        assertEquals(4, p.transpose)
        p.stop()
    }

    @Test fun naturalEndResetsTransposeAndPlaysTransposedNotes() {
        val e = FakeEngine()
        val p = MidiFilePlayer({ e })
        val finished = CountDownLatch(1)
        p.onFinished = { finished.countDown() }
        p.load(shortSong())
        p.setTranspose(2)
        p.play()
        assertTrue("곡이 제때 끝나지 않음", finished.await(5, TimeUnit.SECONDS))

        // 멜로디: Note On/Off 모두 +2 로 짝이 맞고, 드럼(채널 10)은 그대로
        assertEquals(listOf(62), noteMessages(e, 0x90))
        assertEquals(listOf(62), noteMessages(e, 0x80))
        assertEquals(listOf(36), noteMessages(e, 0x99))
        // 곡이 끝났으니 원음으로 복귀
        assertEquals(0, p.transpose)
        assertEquals(MidiFilePlayer.State.STOPPED, p.state)
    }

    @Test fun keyChangedMidSongThenNextSongStartsAtZero() {
        val e = FakeEngine()
        val p = MidiFilePlayer({ e })
        p.load(shortSong())
        p.setTranspose(-3)
        p.play()
        p.stop()
        // 다음 곡
        p.load(shortSong())
        assertEquals(0, p.transpose)
        val fin = CountDownLatch(1)
        p.onFinished = { fin.countDown() }
        p.play()
        assertTrue(fin.await(5, TimeUnit.SECONDS))
        // 두 번째 곡의 Note On 은 원음(60)
        assertEquals(60, noteMessages(e, 0x90).last())
    }
}
