package com.example.nukedsc55

import android.content.Context
import android.util.Log
import java.io.File

/**
 * MU2000Engine — S-MU2000(YAMAHA MU2000 LLE) 엔진 래퍼 (E-raySing 축소판).
 * RTP/USB/LCD/워치독 제거. 파일 재생 전용.
 * ROM: Download/rom_mu2000/ (E-rayMIDI 와 동일 위치를 공유)
 */
class MU2000Engine(val ctx: Context) : IEngine {

    companion object {
        private const val TAG = "MU2000Engine"
        init { System.loadLibrary("mu2000-jni") }
    }

    val ROM_DIR: String = File(
        android.os.Environment.getExternalStoragePublicDirectory(
            android.os.Environment.DIRECTORY_DOWNLOADS
        ), "rom_mu2000"
    ).absolutePath

    external fun nativeInit(programPath: String, waveDir: String, sintabPath: String, lcdFontPath: String): Boolean
    external fun nativeStart()
    external fun nativeStop()
    external fun nativeRestartAudio()
    external fun nativeTerm()
    external fun nativeSendMidi(data: ByteArray, len: Int)
    external fun nativeAllSoundOff()
    external fun nativeIsBootDone(): Boolean
    external fun nativeGetSampleRate(): Int
    external fun nativeGetLastError(): String

    override var onStatus: ((String) -> Unit)? = null
    @Volatile override var engineRunning = false
    @Volatile override var bypassWatchdogs = true

    override fun restartAudio() { if (engineRunning) nativeRestartAudio() }

    fun isRomAvailable(): Boolean {
        val base = File(ROM_DIR)
        val waveDir = File(base, "dump")
        if (!File(base, "mu2000_flash.bin").exists() || !waveDir.isDirectory) return false
        return listOf("xv364a0.ic49", "xv365a0.ic50", "xw848a0.ic53", "xw849a0.ic54")
            .all { File(waveDir, it).exists() }
    }

    fun initEngine(): Boolean {
        if (engineRunning) return true
        if (!isRomAvailable()) {
            onStatus?.invoke("MU2000 ROM 없음: $ROM_DIR")
            return false
        }
        val base = File(ROM_DIR)
        val waveDir = File(base, "dump")
        val sintab = File(base, "standin/sin-table.bin")
        val font = listOf(File(base, "hd44780u_b04.bin"), File(base, "standin/hd44780u_b04.bin"),
            File(waveDir, "hd44780u_b04.bin")).firstOrNull { it.isFile && it.length() == 0x1000L }
        val ok = nativeInit(
            File(base, "mu2000_flash.bin").absolutePath, waveDir.absolutePath,
            if (sintab.exists()) sintab.absolutePath else "", font?.absolutePath ?: ""
        )
        if (!ok) { onStatus?.invoke("MU2000 초기화 실패: ${nativeGetLastError()}"); return false }
        nativeStart()
        engineRunning = true
        Thread {
            val t0 = System.currentTimeMillis()
            while (engineRunning && !nativeIsBootDone()) Thread.sleep(50)
            if (engineRunning) {
                Log.i(TAG, "부팅 완료 ${System.currentTimeMillis() - t0}ms")
                onStatus?.invoke("MU2000 준비됨")
            }
        }.also { it.isDaemon = true }.start()
        return true
    }

    /** 부팅이 끝나기 전에 보낸 MIDI는 무시되므로 재생 시작 전에 확인한다 */
    fun isBootDone(): Boolean = engineRunning && nativeIsBootDone()

    override fun dispatchMidi(bytes: ByteArray) {
        if (bytes.isEmpty() || !engineRunning) return
        nativeSendMidi(bytes, bytes.size)
    }

    override fun allNotesOff() { if (engineRunning) nativeAllSoundOff() }

    override fun resetEngine(hard: Boolean) { if (engineRunning) nativeAllSoundOff() }

    override fun getNativeSampleRate(): Int = if (engineRunning) nativeGetSampleRate() else 0

    override fun stop() {
        if (engineRunning) {
            engineRunning = false
            nativeStop(); nativeTerm()
        }
    }
}
