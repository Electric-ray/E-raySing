package com.example.eraysing.desktop

import com.example.eraysing.ERayApp
import com.example.eraysing.PlaybackController
import com.example.eraysing.data.Paths
import com.example.eraysing.data.SongScanner
import com.example.nukedsc55.MidiFilePlayer
import kotlinx.coroutines.runBlocking

/**
 * 화면 없이 실제 앱 클래스들을 점검한다 (스캔 → 검색 → 재생 → 키 조절 → 예약 자동 진행).
 *   gradlew checkApp -Pengine=emu88|smu2000
 * 설정(%APPDATA%\E-raySing)에 지정된 폴더를 그대로 사용한다.
 */
fun main(args: Array<String>): Unit = runBlocking {
    val engine = args.getOrNull(0) ?: "emu88"
    val app = ERayApp()
    app.init()
    val dao = app.db.songDao()

    println("== 설정: midi=${Paths.midiDir()} lyrics=${Paths.lyricsDir()} emu88=${Paths.emu88RomDir()} mu2000=${Paths.mu2000RomDir()}")

    // 1) 스캔
    if (dao.count() == 0) {
        println("== 스캔 시작")
        val r = SongScanner(dao).scan { p -> if (p.count % 10000 == 0) println("   ${p.phase} ${p.count}") }
        println("== 스캔 완료: 전체 ${r.total}곡, 신규 ${r.added}, 파싱실패 ${r.parseFailed}, ${r.elapsedMs}ms")
    } else println("== 기존 인덱스 ${dao.count()}곡 사용")

    // 2) 검색 3종
    val byTitle = dao.searchTitle("blue water", 5)
    println("== 제목검색 'blue water': ${byTitle.map { it.title + "/" + it.singer + "/" + it.songNo }}")
    val cho = dao.searchTitle("ㅅㄴㅇ", 3)
    println("== 초성검색 'ㅅㄴㅇ': ${cho.map { it.title }}")
    val singers = dao.singers()
    println("== 가수 수 ${singers.size}, 상위: ${singers.sortedByDescending { it.cnt }.take(3)}")
    val first = byTitle.firstOrNull() ?: dao.allSongs().first()
    println("== 곡번호검색 ${first.songNo}: ${first.songNo?.let { dao.byNumber(it).map { s -> s.title } }}")

    // 3) 재생 + 키 조절
    val pb = app.playback
    if (engine == "smu2000") pb.selectEngine(PlaybackController.EngineKind.SMU2000)
    println("== 재생: ${first.title} (${pb.engineName()})")
    pb.play(first)
    var waited = 0
    while (pb.playState != MidiFilePlayer.State.PLAYING && waited < 600) { Thread.sleep(100); waited++ }
    println("== 상태 ${pb.playState}, 엔진 ${pb.status}")
    Thread.sleep(3000)
    pb.adjustTranspose(+2, 12); println("== 키 +2 → ${pb.transpose}")
    Thread.sleep(2500)
    pb.adjustTranspose(-5, 12); println("== 키 -5 → ${pb.transpose}")
    Thread.sleep(2500)

    // 4) 예약: 두 번째 곡을 예약하고 '다음'으로 넘어가면 키가 0 으로 돌아와야 한다
    val second = dao.allSongs().firstOrNull { it.path != first.path }!!
    val pos = app.queue.addSong(second)
    println("== 예약 ${pos}번째: ${second.title}")
    app.queue.advance()
    Thread.sleep(2500)
    println("== 다음 곡으로 전환 후 키=${pb.transpose} (0 이어야 함), now=${pb.current?.title}, 상태=${pb.playState}")
    pb.stop()
    Thread.sleep(500)
    println("== 정지 후 키=${pb.transpose} (0 이어야 함), 상태=${pb.playState}")
    app.quit()
    println("== 점검 끝")
    kotlin.system.exitProcess(0)
}
