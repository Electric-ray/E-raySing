package com.example.nukedsc55

import java.io.File

/**
 * MU2000Engine (Windows) — S-MU2000 래퍼. ROM 폴더는 설정에서 지정한 경로를 받는다.
 * 기대 구조: mu2000_flash.bin, dump/(xv364a0.ic49 …), standin/sin-table.bin, hd44780u_b04.bin
 */
class MU2000Engine(val romDir: String) : IEngine {

    companion object {
        init { NativeLoader.load("mu2000-jni") }
    }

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
        val base = File(romDir)
        val waveDir = File(base, "dump")
        if (!File(base, "mu2000_flash.bin").exists() || !waveDir.isDirectory) return false
        return listOf("xv364a0.ic49", "xv365a0.ic50", "xw848a0.ic53", "xw849a0.ic54")
            .all { File(waveDir, it).exists() }
    }

    fun initEngine(): Boolean {
        if (engineRunning) return true
        if (!isRomAvailable()) {
            onStatus?.invoke("MU2000 ROM 없음: $romDir")
            return false
        }
        val base = File(romDir)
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
                System.err.println("[MU2000Engine] 부팅 완료 ${System.currentTimeMillis() - t0}ms")
                onStatus?.invoke("MU2000 준비됨")
            }
        }.also { it.isDaemon = true }.start()
        return true
    }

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
