package com.example.nukedsc55

/**
 * IEngine — E-raySing 용 축소판 공통 계약.
 * E-rayMIDI 의 IEngine 에서 RTP-MIDI / USB / LCD 관련 항목을 제거했다.
 * (JNI 함수명이 com.example.nukedsc55.* 로 고정되어 있어 패키지명은 유지한다.)
 */
interface IEngine {

    /** 상태 메시지 콜백 (UI 표시용) */
    var onStatus: ((String) -> Unit)?

    /** 엔진이 초기화되어 재생 가능한 상태인지 */
    val engineRunning: Boolean

    fun getNativeSampleRate(): Int

    /** 원시 MIDI 바이트 1메시지 송출 (채널 메시지 2~3바이트 또는 SysEx 전체) */
    fun dispatchMidi(bytes: ByteArray)

    /** stuck note 방지용 All Notes Off / All Sound Off */
    fun allNotesOff()

    /** 엔진 리셋 (자동 경로에서는 GS Reset 등 전체 리셋을 걸지 않는다) */
    fun resetEngine(hard: Boolean)

    /** 파일 재생(유실 없는 입력원) 중 true — 워치독/재발음 보정 생략 */
    var bypassWatchdogs: Boolean
        get() = false
        @Suppress("UNUSED_PARAMETER")
        set(value) {}

    /** 오디오 출력 스트림만 재오픈 (블루투스/이어폰 경로 변경 대응) */
    fun restartAudio() {}

    /** 엔진 완전 종료 (네이티브 리소스 해제) */
    fun stop()
}
