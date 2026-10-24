package com.example.eraysing

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.example.eraysing.data.AppDatabase

/** Android 의 Application 대응. 화면들이 같은 이름(db, playback, queue, playlists, uiPrefs)으로 접근한다. */
class ERayApp {
    init { CrashLog.install() }
    val db by lazy { AppDatabase.get() }
    val playback by lazy { PlaybackController() }
    val queue by lazy { ReservationQueue(this) }
    val playlists by lazy { PlaylistStore(this) }
    val uiPrefs by lazy { UiPrefs() }
    internal val libraryCache = com.example.eraysing.ui.LibraryCache()

    /** 스캔이 끝날 때마다 증가 — 목록 화면이 이 값을 키로 다시 로드한다 */
    var dbVersion by mutableIntStateOf(0)

    /** 창을 닫을 때 호출하는 앱 종료 콜백 (Main 이 연결) */
    var exitApp: () -> Unit = {}

    fun init() {
        queue.init() // 자동 다음 곡 연결 + 저장된 예약 복원
    }

    /** 재생 정지 → 엔진(네이티브) 정리 → 앱 종료. 예약/플레이리스트는 바뀔 때마다 저장돼 있다. */
    fun quit() {
        playback.stop()
        playback.release()
        exitApp()
    }
}
