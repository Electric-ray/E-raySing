package com.example.eraysing.data

import com.example.eraysing.Prefs
import java.io.File

/**
 * 사용자가 설정 화면의 폴더 선택 버튼으로 지정하는 위치들.
 * 지정 전에는 비어 있는(존재하지 않는) 경로를 돌려주므로 호출하는 쪽은 isDirectory 로 확인한다.
 *  - midiDir    : MIDI 곡 폴더 (하위 폴더 포함 재귀 스캔)
 *  - lyricsDir  : 가사 폴더 (곡번호.txt, 하위 폴더 포함)
 *  - emu88RomDir  : emu88(gearmulator) ROM 폴더
 *  - mu2000RomDir : s-mu2000 ROM 폴더 (mu2000_flash.bin, dump/, standin/ …)
 */
object Paths {
    private const val KEY_MIDI = "midiDir"
    private const val KEY_LYRICS = "lyricsDir"
    private const val KEY_EMU88 = "emu88RomDir"
    private const val KEY_MU2000 = "mu2000RomDir"

    private val UNSET = File("")

    private fun get(key: String): File? = Prefs.getString(key, null)?.takeIf { it.isNotBlank() }?.let { File(it) }
    private fun set(key: String, dir: File?) {
        Prefs.edit().apply { if (dir == null) remove(key) else putString(key, dir.absolutePath) }.apply()
    }

    fun midiDir(): File = get(KEY_MIDI) ?: UNSET
    fun lyricsDir(): File = get(KEY_LYRICS) ?: UNSET
    fun emu88RomDir(): File = get(KEY_EMU88) ?: UNSET
    fun mu2000RomDir(): File = get(KEY_MU2000) ?: UNSET

    fun isMidiSet() = get(KEY_MIDI) != null
    fun isLyricsSet() = get(KEY_LYRICS) != null
    fun isEmu88RomSet() = get(KEY_EMU88) != null
    fun isMu2000RomSet() = get(KEY_MU2000) != null

    fun setMidiDir(dir: File?) = set(KEY_MIDI, dir)
    fun setLyricsDir(dir: File?) = set(KEY_LYRICS, dir)
    fun setEmu88RomDir(dir: File?) = set(KEY_EMU88, dir)
    fun setMu2000RomDir(dir: File?) = set(KEY_MU2000, dir)
}
