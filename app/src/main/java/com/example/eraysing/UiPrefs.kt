package com.example.eraysing

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** 화면 표시 관련 설정 (재생 화면의 가사 옵션). 값이 바뀌면 즉시 저장된다. */
class UiPrefs(ctx: Context) {
    private val prefs = ctx.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    companion object {
        const val MIN_LYRIC_SP = 14
        const val MAX_LYRIC_SP = 44
        const val MIN_LYRIC_DELAY = -1000
        const val MAX_LYRIC_DELAY = 3000
        const val MAX_KEY_RANGE = 24 // MidiFilePlayer.MAX_TRANSPOSE 와 같은 값
    }

    var lyricSizeSp by mutableIntStateOf(prefs.getInt("lyricSizeSp", 24).coerceIn(MIN_LYRIC_SP, MAX_LYRIC_SP))
        private set
    var autoScroll by mutableStateOf(prefs.getBoolean("lyricAutoScroll", true))
        private set

    /** 키 조절 범위: 현재 값에서 ±keyRange 반음까지 (기본 12) */
    var keyRange by mutableIntStateOf(prefs.getInt("keyRange", 12).coerceIn(1, MAX_KEY_RANGE))
        private set

    fun updateKeyRange(n: Int) {
        keyRange = n.coerceIn(1, MAX_KEY_RANGE)
        prefs.edit().putInt("keyRange", keyRange).apply()
    }

    fun updateLyricSize(sp: Int) {
        lyricSizeSp = sp.coerceIn(MIN_LYRIC_SP, MAX_LYRIC_SP)
        prefs.edit().putInt("lyricSizeSp", lyricSizeSp).apply()
    }

    /** 노래(재생) 중에는 화면이 꺼지지 않게 한다 */
    var keepScreenOn by mutableStateOf(prefs.getBoolean("keepScreenOn", true))
        private set

    fun updateKeepScreenOn(on: Boolean) {
        keepScreenOn = on
        prefs.edit().putBoolean("keepScreenOn", on).apply()
    }

    /**
     * 글자 칠하기 지연(ms). 재생 위치는 "MIDI 를 엔진에 보낸 시각"이라 실제 소리는 엔진/오디오 버퍼만큼 늦게 나온다.
     * 그만큼 칠하기를 늦춰야 노래와 맞는다. 기기·엔진마다 달라서 재생 화면에서 들으면서 조절한다.
     */
    var lyricDelayMs by mutableIntStateOf(prefs.getInt("lyricDelayMs", 700).coerceIn(MIN_LYRIC_DELAY, MAX_LYRIC_DELAY))
        private set

    fun updateLyricDelay(ms: Int) {
        lyricDelayMs = ms.coerceIn(MIN_LYRIC_DELAY, MAX_LYRIC_DELAY)
        prefs.edit().putInt("lyricDelayMs", lyricDelayMs).apply()
    }

    fun updateAutoScroll(on: Boolean) {
        autoScroll = on
        prefs.edit().putBoolean("lyricAutoScroll", on).apply()
    }
}