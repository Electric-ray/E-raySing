package com.example.eraysing

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.example.eraysing.data.AppDatabase

class ERayApp : Application() {
    val db by lazy { AppDatabase.get(this) }
    val playback by lazy { PlaybackController(this) }
    val queue by lazy { ReservationQueue(this) }
    val playlists by lazy { PlaylistStore(this) }
    val uiPrefs by lazy { UiPrefs(this) }

    /** 열려 있는 메인 화면 (알림의 "닫기"로 앱을 종료할 때 화면도 함께 닫기 위해) */
    var activityRef: java.lang.ref.WeakReference<android.app.Activity>? = null

    /**
     * 앱 완전 종료: 재생 정지 → 연주 엔진(네이티브) 정리 → 재생 서비스·알림 종료 → 화면 닫기 → 프로세스 종료.
     * 예약 목록과 플레이리스트는 바뀔 때마다 이미 저장되어 있어 다음 실행 때 그대로 복원된다.
     */
    fun quit() {
        playback.stop()
        playback.release()
        stopService(android.content.Intent(this, PlaybackService::class.java))
        finishUi()
        // 종료 정리가 끝난 뒤 프로세스를 내린다 (네이티브 오디오 스레드까지 확실히 정리)
        android.os.Handler(android.os.Looper.getMainLooper())
            .postDelayed({ android.os.Process.killProcess(android.os.Process.myPid()) }, 300)
    }

    /** 화면을 닫고 최근 앱 목록에서도 제거 */
    fun finishUi() { activityRef?.get()?.finishAndRemoveTask() }
    internal val libraryCache = com.example.eraysing.ui.LibraryCache()

    /** 스캔이 끝날 때마다 증가 — 목록 화면이 이 값을 키로 다시 로드한다 */
    var dbVersion by mutableIntStateOf(0)

    override fun onCreate() {
        super.onCreate()
        com.example.eraysing.data.Paths.init(this) // 곡/가사 폴더 설정 (가장 먼저)
        queue.init() // 자동 다음 곡 연결 + 저장된 예약 복원
    }
}
