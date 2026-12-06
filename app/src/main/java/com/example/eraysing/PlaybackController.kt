package com.example.eraysing

import android.content.Context
import android.os.Process
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.eraysing.data.OkmFile
import com.example.eraysing.data.QueueRow
import com.example.eraysing.data.SyncedLyrics
import com.example.eraysing.data.Song
import com.example.nukedsc55.GearmulatorEngine
import com.example.nukedsc55.IEngine
import com.example.nukedsc55.MU2000Engine
import com.example.nukedsc55.MidiFilePlayer
import com.example.nukedsc55.SmfParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 엔진 + 플레이어를 묶은 앱 전역 재생 제어기. UI는 이 객체의 상태만 읽는다.
 * (이후 M4 예약 큐, M6 키 조절, M7 포그라운드 서비스가 이 객체를 공유한다)
 */
class PlaybackController(ctx: Context) {

    enum class EngineKind(val label: String) { EMU88("emu88"), SMU2000("s-mu2000") }

    private companion object {
        /** 정지 상태로 이 시간이 지나면 연주 엔진을 내려 CPU/배터리를 아낀다 (다음 재생 때 자동으로 다시 시작) */
        const val IDLE_ENGINE_RELEASE_MS = 3 * 60_000L
    }

    private val prefs = ctx.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val appCtx = ctx.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val startMutex = Mutex()
    @Volatile private var engine: IEngine? = null
    private var playJob: Job? = null
    private var idleJob: Job? = null

    var engineKind by mutableStateOf(
        runCatching { EngineKind.valueOf(prefs.getString("engine", null) ?: "") }.getOrDefault(EngineKind.EMU88)
    )
        private set
    /** emu88(gearmulator) 에서 사용할 기기 모델. ROM 이 있는 모델만 실제로 시작된다. */
    var gearModel by mutableStateOf(
        runCatching { GearmulatorEngine.Model.valueOf(prefs.getString("gearModel", null) ?: "") }
            .getOrDefault(GearmulatorEngine.Model.SC55MK2)
    )
        private set

    /** 화면 표시용 엔진 이름 (예: "emu88 · SC-88Pro", "s-mu2000") */
    fun engineName(kind: EngineKind = engineKind): String =
        if (kind == EngineKind.EMU88) "emu88 · ${gearModel.label}" else kind.label

    var engineReady by mutableStateOf(false); private set
    var status by mutableStateOf("엔진 꺼짐 (곡을 재생하면 자동으로 시작됩니다)"); private set

    /** 현재 로드된 곡 (라이브러리 곡, 예약 항목, 직접 선택한 파일 모두 동일하게 표현) */
    var current by mutableStateOf<NowPlaying?>(null); private set

    /** 곡을 읽고 엔진을 준비하는 중 (이때는 playState 가 아직 STOPPED 여도 "대기 중"이 아니다) */
    var busy by mutableStateOf(false); private set
    private var playToken = 0

    /** 사용자가 정지를 눌렀거나 재생 시작에 실패해 더 이상 자동으로 이어 재생하지 않는 상태 (서비스 종료 판단용) */
    @Volatile var userStopped = false; private set

    /** 예약 큐에 다음 곡이 있는지 (ReservationQueue 가 연결) */
    @Volatile var hasNext: () -> Boolean = { false }

    // 재생 서비스(알림/MediaSession)가 상태 변화를 받아 갱신하기 위한 리스너
    private val changeListeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()
    fun addChangeListener(l: () -> Unit) { changeListeners.add(l) }
    fun removeChangeListener(l: () -> Unit) { changeListeners.remove(l) }
    private fun fireChanged() { changeListeners.forEach { it() } }

    /** 키 조절량(반음). 곡이 로드/정지/종료되면 플레이어가 0으로 되돌리고 이 값도 따라간다. */
    var transpose by mutableIntStateOf(0); private set
    var playState by mutableStateOf(MidiFilePlayer.State.STOPPED); private set

    /** 곡이 자연 종료됐을 때 (M4 예약 큐의 다음 곡 재생에 사용). 메인 스레드에서 호출. */
    var onTrackFinished: (() -> Unit)? = null

    val player = MidiFilePlayer(
        engineProvider = { engine },
        threadInit = { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
    ).also { p ->
        p.onStateChanged = { playState = p.state; transpose = p.transpose; fireChanged(); scheduleIdleRelease() }
        p.onFinished = { scope.launch { resetTranspose(); onTrackFinished?.invoke() } } // 곡 종료 시 원음 복귀(2차 보장)
    }

    val positionMs: Long get() = player.positionMs
    val durationMs: Long get() = player.durationMs

    // ───────────── 엔진 ─────────────

    fun selectEngine(k: EngineKind) {
        if (k == engineKind) return
        engineKind = k
        prefs.edit().putString("engine", k.name).apply()
        player.stop()
        stopEngine()
    }

    /** emu88 모델 변경. emu88 이 선택된 상태면 새 모델로 엔진을 다시 시작한다. */
    fun selectGearModel(m: GearmulatorEngine.Model) {
        if (m == gearModel) return
        gearModel = m
        prefs.edit().putString("gearModel", m.name).apply()
        if (engineKind == EngineKind.EMU88) restartEngine()
    }

    /** ROM 이 갖춰져 있어 시작 가능한 emu88 모델 목록 */
    suspend fun availableGearModels(): Set<GearmulatorEngine.Model> = withContext(Dispatchers.Default) {
        val g = (engine as? GearmulatorEngine) ?: GearmulatorEngine(appCtx)
        GearmulatorEngine.Model.values().filter { runCatching { g.isModelAvailable(it) }.getOrDefault(false) }.toSet()
    }

    private fun stopEngine() {
        engine?.stop(); engine = null
        engineReady = false
        status = "엔진 꺼짐"
    }

    /** 엔진이 준비될 때까지(부팅 완료 포함) 보장. 이미 준비되어 있으면 즉시 true. */
    suspend fun ensureEngine(): Boolean = startMutex.withLock {
        if (engineReady) return@withLock true
        val kind = engineKind
        val model = gearModel
        val name = engineName(kind)
        status = "$name 초기화 중..."
        val e: IEngine = when (kind) {
            EngineKind.EMU88 -> GearmulatorEngine(appCtx)
            EngineKind.SMU2000 -> MU2000Engine(appCtx)
        }
        e.onStatus = { msg -> status = msg }
        val ok = withContext(Dispatchers.Default) {
            when (e) {
                is GearmulatorEngine -> e.initEngine(model)
                is MU2000Engine -> e.initEngine()
                else -> false
            }
        }
        if (!ok) {
            status = "$name 초기화 실패 — ROM 확인 (Download/rom_gearmulator, rom_mu2000)"
            return@withLock false
        }
        // 부팅이 끝나기 전에 보낸 MIDI는 무시되므로 완료까지 대기 (최대 30초)
        val booted = withContext(Dispatchers.Default) {
            var n = 0
            while (n < 300) {
                val done = when (e) {
                    is GearmulatorEngine -> e.isBootDone()
                    is MU2000Engine -> e.isBootDone()
                    else -> true
                }
                if (done) return@withContext true
                delay(100); n++
            }
            false
        }
        if (!booted) {
            e.stop()
            status = "엔진 부팅 시간 초과"
            return@withLock false
        }
        engine = e
        engineReady = true
        status = "$name 준비 완료 (${e.getNativeSampleRate()}Hz)"
        true
    }

    /** 설정 화면의 "엔진 시작": 재시작 */
    fun restartEngine() {
        scope.launch {
            player.stop()
            stopEngine()
            ensureEngine()
        }
    }

    /** E-rayMIDI 의 "기기 초기화"와 동일: 재생 정지 + 엔진 리셋 */
    fun resetDevice() {
        player.stop()
        val e = engine
        if (e != null) { e.resetEngine(true); status = "기기 초기화됨" }
        else status = "엔진이 시작되지 않았습니다"
    }

    /** 정지 상태로 오래 두면 엔진을 내린다. 일시정지는 위치를 유지해야 하므로 대상이 아니다. */
    private fun scheduleIdleRelease() {
        scope.launch {
            idleJob?.cancel()
            if (playState != MidiFilePlayer.State.STOPPED || busy || !engineReady) return@launch
            idleJob = launch {
                delay(IDLE_ENGINE_RELEASE_MS)
                if (playState == MidiFilePlayer.State.STOPPED && !busy && engineReady) {
                    stopEngine()
                    status = "대기 중 — 엔진 절전 (다음 재생 때 자동으로 다시 시작됩니다)"
                }
            }
        }
    }

    // ───────────── 재생 ─────────────

    /** 가장 최근 요청만 유효하게 하고, 준비 중(busy) 상태를 정확히 관리한다 */
    private fun launchPlay(block: suspend () -> Unit) {
        val my = ++playToken
        idleJob?.cancel() // 재생 요청이 오면 절전 해제 예약 취소
        busy = true
        userStopped = false
        playJob?.cancel()
        playJob = scope.launch {
            try { block() } finally { if (my == playToken) busy = false }
        }
    }

    /** 라이브러리 곡 바로 재생 */
    fun play(song: Song) = launchPlay {
        val bytes = withContext(Dispatchers.IO) { runCatching { File(song.path).readBytes() }.getOrNull() }
        if (bytes == null) { resetTranspose(); status = "파일을 읽을 수 없습니다: ${song.title}"; return@launchPlay }
        startBytes(bytes, NowPlaying(song.title, song.singer, song.songNo))
    }

    /** 예약 항목 재생. 읽기/해석에 실패하면 다음 예약 곡으로 넘어간다. */
    fun playEntry(e: QueueRow) = launchPlay {
        val f = File(e.path)
        val bytes = withContext(Dispatchers.IO) { runCatching { f.readBytes() }.getOrNull() }
        if (e.isTempCopy) withContext(Dispatchers.IO) { f.delete() } // 읽은 뒤에는 임시 복사본 불필요
        if (bytes == null) {
            resetTranspose()
            status = "파일을 읽을 수 없습니다: ${e.title}"
            onTrackFinished?.invoke()
            return@launchPlay
        }
        startBytes(bytes, NowPlaying(e.title, e.singer, e.songNo))
    }

    private suspend fun startBytes(bytes: ByteArray, now: NowPlaying) {
        if (!ensureEngine()) { userStopped = true; fireChanged(); return }
        // .okm/.okw 는 XOR 로 가린 SMF + 내장 가사. 시그니처로 판별하므로 임시 복사본(.mid)도 처리된다.
        val okm = if (OkmFile.isOkm(bytes)) withContext(Dispatchers.Default) { OkmFile.parse(bytes) } else null
        if (OkmFile.isOkm(bytes) && okm == null) {
            resetTranspose()
            status = "OKM 해석 실패: ${now.title}"
            onTrackFinished?.invoke()
            return
        }
        val smfBytes = okm?.smf ?: bytes
        val seq = withContext(Dispatchers.Default) { runCatching { SmfParser.parse(smfBytes) }.getOrNull() }
        if (seq == null) {
            resetTranspose()
            status = "MIDI 해석 실패: ${now.title}"
            onTrackFinished?.invoke()
            return
        }
        resetTranspose() // 새 곡을 올리기 전에 반드시 원음으로
        player.load(seq)
        current = if (okm != null) now.copy(
            // 제목을 못 얻은 곡(곡번호·가수 없음)은 파일 안의 제목으로 대신한다
            title = if (now.songNo == null && now.singer.isEmpty() && okm.title.isNotBlank()) okm.title else now.title,
            embeddedLyrics = okm.lyrics.ifBlank { null }, syncedLyrics = okm.synced
        ) else now
        player.play()
        fireChanged()
        PlaybackService.ensureRunning(appCtx) // 백그라운드/화면 꺼짐에서도 재생이 이어지도록 포그라운드 서비스 시작
    }

    fun notify(msg: String) { status = msg }
    // ───────────── 키 조절 ─────────────

    /** 한 단계(반음)씩 올리거나 내린다. 범위는 ±range. */
    fun adjustTranspose(delta: Int, range: Int) {
        applyTranspose((player.transpose + delta).coerceIn(-range, range))
    }

    fun applyTranspose(semitones: Int) {
        player.setTranspose(semitones)
        transpose = player.transpose
    }

    /** 원음으로 복귀 */
    fun resetTranspose() {
        player.resetTranspose()
        transpose = player.transpose
    }

    /** 설정에서 범위를 줄였을 때 현재 값이 범위 밖이면 맞춘다 */
    fun clampTranspose(range: Int) {
        if (player.transpose !in -range..range) applyTranspose(player.transpose.coerceIn(-range, range))
    }

    fun togglePause() {
        when (player.state) {
            MidiFilePlayer.State.PLAYING -> player.pause()
            MidiFilePlayer.State.PAUSED, MidiFilePlayer.State.STOPPED -> resume()
        }
    }
    fun stop() { userStopped = true; player.stop() }

    fun pause() { player.pause() }

    /**
     * 일시정지 상태면 그 자리부터, 정지 상태면 처음부터 재생한다.
     * 엔진이 절전으로 내려가 있으면 먼저 다시 시작하고, 정지 후 다시 재생하는 경우에도
     * 알림/백그라운드 재생이 되도록 재생 서비스를 (필요하면) 시작한다.
     */
    fun resume() {
        if (current == null) return // 불러온 곡이 없으면 할 일 없음
        if (engineReady) { startPlayer(); return }
        launchPlay {
            if (ensureEngine()) {
                startPlayer()
            } else {
                userStopped = true
            }
        }
    }

    private fun startPlayer() {
        userStopped = false
        player.play()
        PlaybackService.ensureRunning(appCtx)
    }

    /** 블루투스/이어폰 등 출력 경로가 바뀌었을 때 오디오 스트림을 다시 연다 */
    fun restartAudio() { engine?.restartAudio() }

    fun seekTo(ms: Long) { player.seekTo(ms) }

    fun release() {
        player.stop()
        stopEngine()
    }
}

/** 지금 재생 중인 곡의 표시 정보. songNo 로 가사 파일(곡번호.txt)을 연결한다. */
data class NowPlaying(
    val title: String,
    val singer: String,
    val songNo: Int?,
    /** .okm/.okw 파일에 들어 있던 가사. 가사 폴더에 곡번호.txt 가 없을 때 대신 보여 준다. */
    val embeddedLyrics: String? = null,
    /** 위 내장 가사에 글자 단위 시각이 붙어 있으면(.okm 가사 싱크) 곡 진행에 맞춰 칠할 수 있다. */
    val syncedLyrics: SyncedLyrics? = null
)