package com.example.nukedsc55

import android.content.Context
import android.util.Log
import java.io.File

/**
 * GearmulatorEngine — emu88(dsp56300/gearmulator 88lib) 래퍼 (E-raySing 축소판).
 * RTP/USB/LCD/가상패널/워치독 제거. 파일 재생 전용.
 * ROM: Download/rom_gearmulator/ (E-rayMIDI 와 동일 위치를 공유, 내용 기반 자동 인식)
 */
class GearmulatorEngine(val ctx: Context) : IEngine {

    companion object {
        private const val TAG = "GearmulatorEngine"
        init { System.loadLibrary("gearmulator-jni") }
    }

    enum class Model(val cliId: String, val label: String) {
        SC55("sc55", "SC-55"),
        SC55MK2("sc55mk2", "SC-55mk2"),
        SC88("sc88", "SC-88"),
        SC88PRO("sc88pro", "SC-88Pro"),
        SC8820("sc8820", "SC-8820"),
        SC8850("sc8850", "SC-8850"),
        MT32_OLD("mt32old", "MT-32 (구형 기판)"),
        MT32_NEW("mt32new", "MT-32 (신형 기판)"),
        CM32L("cm32l", "CM-32L"),
        CM32P("cm32p", "CM-32P"),
        CM64("cm64", "CM-64"),
    }

    var currentModel: Model = Model.SC55MK2
        private set

    val ROM_DIR: String = File(
        android.os.Environment.getExternalStoragePublicDirectory(
            android.os.Environment.DIRECTORY_DOWNLOADS
        ), "rom_gearmulator"
    ).absolutePath

    external fun nativeInit(romDir: String, deviceCliId: String): Boolean
    external fun nativeStart()
    external fun nativeStop()
    external fun nativeRestartAudio()
    external fun nativeTerm()
    external fun nativeSendMidi(packed: Int)
    external fun nativeSendSysEx(data: ByteArray, len: Int)
    external fun nativeResetSynth()
    external fun nativeIsBootDone(): Boolean
    external fun nativeGetSampleRate(): Int
    external fun nativeAddRomPath(path: String)
    external fun nativeIsDeviceAvailable(deviceCliId: String): Boolean
    external fun nativeDescribeRoms(deviceCliId: String): String

    override var onStatus: ((String) -> Unit)? = null
    @Volatile override var engineRunning = false
    @Volatile override var bypassWatchdogs = true

    override fun restartAudio() { if (engineRunning) nativeRestartAudio() }

    private fun ensureRomPathRegistered() {
        File(ROM_DIR).mkdirs()
        nativeAddRomPath(ROM_DIR)
    }

    fun isModelAvailable(model: Model = currentModel): Boolean {
        ensureRomPathRegistered()
        return nativeIsDeviceAvailable(model.cliId)
    }

    fun getRomHelpText(model: Model = currentModel): String {
        ensureRomPathRegistered()
        return "ROM 폴더: $ROM_DIR/\n" + nativeDescribeRoms(model.cliId)
    }

    fun initEngine(model: Model = Model.SC55MK2): Boolean {
        if (engineRunning) return true
        ensureRomPathRegistered()
        if (!nativeIsDeviceAvailable(model.cliId)) {
            onStatus?.invoke("${model.label} ROM 없음: $ROM_DIR")
            return false
        }
        if (!nativeInit(ROM_DIR, model.cliId)) {
            onStatus?.invoke("${model.label} 초기화 실패")
            return false
        }
        currentModel = model
        nativeStart()
        engineRunning = true
        Thread {
            val t0 = System.currentTimeMillis()
            while (engineRunning && !nativeIsBootDone()) Thread.sleep(100)
            if (engineRunning) {
                Log.i(TAG, "부팅 완료 ${System.currentTimeMillis() - t0}ms (${model.label})")
                onStatus?.invoke("${model.label} 준비됨")
            }
        }.also { it.isDaemon = true }.start()
        return true
    }

    fun isBootDone(): Boolean = engineRunning && nativeIsBootDone()

    override fun dispatchMidi(bytes: ByteArray) {
        if (bytes.isEmpty() || !engineRunning) return
        if (bytes[0] == 0xF0.toByte()) {
            nativeSendSysEx(bytes, bytes.size)
        } else {
            val st = bytes[0].toInt() and 0xFF
            val d1 = bytes.getOrElse(1) { 0 }.toInt() and 0xFF
            val d2 = bytes.getOrElse(2) { 0 }.toInt() and 0xFF
            nativeSendMidi(st or (d1 shl 8) or (d2 shl 16))
        }
    }

    override fun allNotesOff() {
        if (!engineRunning) return
        for (ch in 0..15) {
            nativeSendMidi((0xB0 or ch) or (123 shl 8))
            nativeSendMidi((0xB0 or ch) or (120 shl 8))
        }
    }

    override fun resetEngine(hard: Boolean) { if (engineRunning) nativeResetSynth() }

    override fun getNativeSampleRate(): Int = if (engineRunning) nativeGetSampleRate() else 0

    override fun stop() {
        if (engineRunning) {
            engineRunning = false
            nativeStop(); nativeTerm()
        }
    }
}
