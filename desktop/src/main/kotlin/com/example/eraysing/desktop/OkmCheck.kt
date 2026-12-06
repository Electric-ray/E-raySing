package com.example.eraysing.desktop

import com.example.eraysing.ERayApp
import com.example.eraysing.PlaybackController
import com.example.eraysing.data.OkmFile
import com.example.eraysing.data.QueueRow
import com.example.nukedsc55.MidiFilePlayer
import com.example.nukedsc55.SmfParser
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * OKM/OKW 지원 점검 (화면 없음).
 *   gradlew checkOkm -Pengine=smu2000|emu88 -Pdir=<.okm/.okw 폴더>
 * 1) 폴더의 모든 .okm/.okw 를 OkmFile → SmfParser 로 해석해 통계를 낸다.
 * 2) 몇 곡은 실제 엔진으로 재생하고 내장 가사, 키 조절, 정지 시 원음 복귀를 확인한다.
 */
fun main(args: Array<String>): Unit = runBlocking {
    val engine = args.getOrNull(0) ?: "smu2000"
    val dirArg = args.getOrNull(1).orEmpty()
    if (dirArg.isBlank()) { println("사용법: gradlew checkOkm -Pengine=smu2000|emu88 -Pdir=<.okm/.okw 폴더>"); return@runBlocking }
    val dir = File(dirArg)
    val files = dir.listFiles { f -> f.extension.lowercase() in setOf("okm", "okw") }!!.sortedBy { it.name }
    println("== 대상: ${files.size}개 (${dir})")

    var sigFail = 0; var parseFail = 0; var smfFail = 0; var withLyrics = 0; var opl = 0; var noSync = 0
    val failed = ArrayList<String>()
    val sampleOk = ArrayList<Pair<File, OkmFile.Content>>()
    for (f in files) {
        val b = f.readBytes()
        if (!OkmFile.isOkm(b)) { sigFail++; failed += "${f.name}: 시그니처 아님"; continue }
        val c = OkmFile.parse(b)
        if (c == null) { parseFail++; failed += "${f.name}: OkmFile.parse 실패"; continue }
        val seq = runCatching { SmfParser.parse(c.smf) }.getOrNull()
        if (seq == null) { smfFail++; failed += "${f.name}: SmfParser 실패"; continue }
        if (c.lyrics.isNotBlank()) withLyrics++
        if (c.sync.isEmpty()) noSync++
        if (c.hasOplInstruments) { opl++; failed += "${f.name}: 악기 블록 있음(OPL 가능성)" }
        if (c.lyrics.isNotBlank() && sampleOk.size < 400) sampleOk += f to c
    }
    println("== 해석: 정상 ${files.size - sigFail - parseFail - smfFail}, 시그니처 아님 $sigFail, 컨테이너 실패 $parseFail, SMF 실패 $smfFail")
    println("== 가사 있음 $withLyrics, 싱크 없음 $noSync, 악기 블록 있음 $opl")
    failed.forEach { println("   ! $it") }

    println("== 샘플 가사/제목")
    // 글자 단위 가사 싱크 점검
    val ratios = ArrayList<Double>(); var overDur = 0; var syncedCnt = 0; var untimedLines = 0; var allLines = 0; var nonMono = 0
    for (f in files) {
        val c = runCatching { OkmFile.parse(f.readBytes()) }.getOrNull() ?: continue
        val sl = c.synced ?: continue
        syncedCnt++
        val dur = runCatching { SmfParser.parse(c.smf).durationUs / 1000 }.getOrDefault(0L)
        val lastMs = sl.lines.flatMap { it.charMs.toList() }.maxOrNull() ?: 0L
        if (dur > 0) { ratios += lastMs.toDouble() / dur; if (lastMs > dur) overDur++ }
        for (ln in sl.lines) {
            if (ln.text.isEmpty()) continue
            allLines++
            if (ln.startMs < 0) untimedLines++
            for (k in 1 until ln.charMs.size) if (ln.charMs[k] < ln.charMs[k - 1]) { nonMono++; break }
        }
    }
    ratios.sort()
    if (ratios.isNotEmpty()) println("== 마지막 글자 시각/곡 길이: 중앙값 ${"%.2f".format(ratios[ratios.size / 2])}, 최소 ${"%.2f".format(ratios.first())}, 최대 ${"%.2f".format(ratios.last())}, 곡 길이 초과 ${overDur}곡")
    println("== 글자 싱크 가사: ${syncedCnt}곡, 줄 ${allLines}개 중 시각 없는 줄 $untimedLines, 시각 역전 줄 $nonMono")
    sampleOk.firstOrNull()?.first?.let { f ->
        val sl = OkmFile.parse(f.readBytes())?.synced
        sl?.lines?.take(6)?.forEachIndexed { i, ln ->
            println("   줄$i '${ln.text}' 시작=${ln.startMs}ms 글자별=${ln.charMs.joinToString(",")}")
        }
        println("   활성 줄: 0ms→${sl?.activeLine(0)}, 5000ms→${sl?.activeLine(5000)}, 30000ms→${sl?.activeLine(30000)}")
    }
    val peeked = files.map { it to OkmFile.peekTitle(it) }
    println("== 내장 제목 추출(peekTitle): ${peeked.count { it.second != null }}/${files.size}  예) " +
        peeked.filter { it.second != null }.take(6).joinToString(", ") { "${it.first.name}→${it.second}" })
    sampleOk.take(3).forEach { (f, c) ->
        println("   [${f.name}] 제목='${c.title}' 멜로디ch=${c.melodyChannel} 싱크=${c.sync.size}")
        println("      " + c.lyrics.lines().take(4).joinToString(" / "))
    }

    // 실제 재생
    val app = ERayApp()
    app.init()
    val pb = app.playback
    if (engine == "smu2000") pb.selectEngine(PlaybackController.EngineKind.SMU2000)
    val picks = sampleOk.take(2).map { it.first }
    var n = 0L
    for (f in picks) {
        println("== 재생: ${f.name} (${pb.engineName()})")
        pb.playEntry(QueueRow(++n, 0, f.absolutePath, null, f.nameWithoutExtension, "", false))
        var w = 0
        while (pb.playState != MidiFilePlayer.State.PLAYING && w < 600) { Thread.sleep(100); w++ }
        println("   상태 ${pb.playState}, 길이 ${pb.durationMs / 1000}s, 내장가사=${pb.current?.embeddedLyrics?.lines()?.size ?: 0}줄, status=${pb.status}")
        Thread.sleep(3000)
        println("   위치 ${pb.positionMs / 1000}s (3초 뒤 진행 확인)")
        pb.adjustTranspose(+3, 12); println("   키 +3 → ${pb.transpose}")
        Thread.sleep(2500)
        pb.stop(); Thread.sleep(500)
        println("   정지 후 키=${pb.transpose} (0 이어야 함), 상태=${pb.playState}")
    }
    app.quit()
    println("== 점검 끝")
    kotlin.system.exitProcess(0)
}
