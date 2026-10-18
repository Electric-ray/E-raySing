package com.example.eraysing

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.example.nukedsc55.MidiFilePlayer

/**
 * 재생 서비스 (포그라운드, 미디어 재생 타입).
 *
 * - 알림: 곡 제목/가수 + 재생·일시정지 / 다음 / 정지 버튼
 * - MediaSession: 잠금화면/블루투스 이어폰의 재생·일시정지·다음 키 연동
 * - 오디오 포커스: 전화·다른 앱 재생 시 일시정지 (일시적 손실이면 끝난 뒤 자동 재개)
 * - 이어폰 분리(BECOMING_NOISY) 시 일시정지
 * - 출력 장치(블루투스/이어폰)가 바뀌면 오디오 스트림을 다시 연다
 * - 재생 중에는 CPU 가 잠들지 않게 부분 WakeLock 을 잡는다
 *
 * 곡을 재생하면 PlaybackController 가 시작하고, 재생이 끝나 더 이어 재생할 곡이 없으면 스스로 종료한다.
 */
class PlaybackService : Service() {

    companion object {
        const val ACTION_TOGGLE = "com.example.eraysing.action.TOGGLE"
        const val ACTION_NEXT = "com.example.eraysing.action.NEXT"
        const val ACTION_STOP = "com.example.eraysing.action.STOP"
        const val ACTION_QUIT = "com.example.eraysing.action.QUIT"
        private const val CHANNEL_ID = "playback"
        private const val NOTIF_ID = 1
        private const val IDLE_GRACE_MS = 8000L
        /** 안전장치: 해제 경로에 문제가 생겨도 CPU 가 계속 깨어 있지 않도록. 상태가 바뀔 때마다(곡 전환 등) 갱신된다. */
        private const val WAKELOCK_TIMEOUT_MS = 60 * 60 * 1000L

        @Volatile var running = false
            private set

        /** 종료 절차에 들어간 상태. 이때 재생이 시작되면 새로 시작해야 한다 (곧 사라질 서비스에 기대면 안 됨) */
        @Volatile private var stopping = false

        /** 이미 실행 중이면 아무것도 하지 않는다 (백그라운드에서 포그라운드 서비스를 새로 시작하면 안 되므로) */
        fun ensureRunning(ctx: Context) {
            if (running && !stopping) return
            ContextCompat.startForegroundService(ctx, Intent(ctx, PlaybackService::class.java))
        }
    }

    private val app get() = application as ERayApp
    private val pb get() = app.playback
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var session: MediaSession
    private lateinit var audio: AudioManager
    private lateinit var nm: NotificationManager

    private var wakeLock: PowerManager.WakeLock? = null
    private var focusRequest: AudioFocusRequest? = null
    private var focusRequested = false
    private var resumeOnGain = false
    private var noisyRegistered = false
    private var deviceCallbackRegisteredAt = 0L

    private val listener: () -> Unit = { handler.post { refresh() } }
    private val idleCheck = Runnable {
        if (pb.playState == MidiFilePlayer.State.STOPPED && !pb.busy) shutdown() else refresh()
    }
    private val restartAudioRunnable = Runnable { pb.restartAudio() }

    // ───────────── 생명주기 ─────────────

    override fun onCreate() {
        super.onCreate()
        running = true
        stopping = false
        audio = getSystemService(AUDIO_SERVICE) as AudioManager
        nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "재생", NotificationManager.IMPORTANCE_LOW).apply {
                description = "E-raySing 재생 컨트롤"
                setShowBadge(false)
            }
        )
        session = MediaSession(this, "E-raySing").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() { pb.resume() }
                override fun onPause() { pb.pause() }
                override fun onStop() { pb.stop() }
                override fun onSkipToNext() { app.queue.advance() }
                override fun onCustomAction(action: String, extras: Bundle?) {
                    when (action) {
                        ACTION_QUIT -> quitApp()
                        ACTION_STOP -> pb.stop()
                    }
                }
            })
            isActive = true
        }
        pb.addChangeListener(listener)
        deviceCallbackRegisteredAt = SystemClock.elapsedRealtime()
        audio.registerAudioDeviceCallback(deviceCallback, handler)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // startForegroundService() 로 시작되면 곧바로 startForeground() 를 호출해야 한다
        startForeground(NOTIF_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        when (intent?.action) {
            ACTION_TOGGLE -> pb.togglePause()
            ACTION_NEXT -> app.queue.advance()
            ACTION_STOP -> pb.stop()
            ACTION_QUIT -> { quitApp(); return START_NOT_STICKY }
        }
        refresh()
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        running = false
        stopping = false
        handler.removeCallbacksAndMessages(null)
        pb.removeChangeListener(listener)
        runCatching { audio.unregisterAudioDeviceCallback(deviceCallback) }
        setNoisyReceiver(false)
        abandonFocus()
        releaseWakeLock()
        session.isActive = false
        session.release()
        super.onDestroy()
    }

    private fun shutdown() {
        stopping = true
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /**
     * 알림/미디어 컨트롤의 "닫기": 앱을 완전히 종료한다 (ERayApp.quit 참고).
     */
    private fun quitApp() {
        stopping = true
        stopForeground(STOP_FOREGROUND_REMOVE)
        app.quit() // 재생 정지·엔진 정리·서비스 종료·화면 닫기·프로세스 종료
    }

    // ───────────── 상태 반영 ─────────────

    private fun refresh() {
        val state = pb.playState
        val playing = state == MidiFilePlayer.State.PLAYING

        setWakeLock(playing)
        setNoisyReceiver(playing)
        if (playing) requestFocusIfNeeded() else if (state == MidiFilePlayer.State.STOPPED) abandonFocus()
        updateSession(state)

        if (state == MidiFilePlayer.State.STOPPED && !pb.busy) {
            // 곡이 자연 종료되어 다음 예약 곡으로 이어질 순간이면 유지, 아니면 종료.
            val keep = !pb.userStopped && pb.hasNext()
            if (!keep) { shutdown(); return }
            handler.removeCallbacks(idleCheck)
            handler.postDelayed(idleCheck, IDLE_GRACE_MS) // 이어지지 않으면 잠시 뒤 정리
        } else {
            handler.removeCallbacks(idleCheck)
        }
        nm.notify(NOTIF_ID, buildNotification())
    }

    private fun updateSession(state: MidiFilePlayer.State) {
        val playing = state == MidiFilePlayer.State.PLAYING
        val code = when {
            playing -> PlaybackState.STATE_PLAYING
            state == MidiFilePlayer.State.PAUSED -> PlaybackState.STATE_PAUSED
            pb.busy -> PlaybackState.STATE_BUFFERING
            else -> PlaybackState.STATE_STOPPED
        }
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                            PlaybackState.ACTION_STOP or PlaybackState.ACTION_SKIP_TO_NEXT
                )
                // Android 13+ 알림창은 알림에 붙인 버튼이 아니라 이 동작 목록으로 컨트롤을 그린다.
                // 먼저 등록한 것이 우선 표시되므로 "닫기"를 앞에 둔다.
                .addCustomAction(PlaybackState.CustomAction.Builder(ACTION_QUIT, "닫기", R.drawable.ic_close).build())
                .addCustomAction(PlaybackState.CustomAction.Builder(ACTION_STOP, "정지", R.drawable.ic_stop).build())
                .setState(code, pb.positionMs, if (playing) 1f else 0f, SystemClock.elapsedRealtime())
                .build()
        )
        val now = pb.current
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, now?.title ?: "E-raySing")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, now?.singer ?: "")
                .putLong(MediaMetadata.METADATA_KEY_DURATION, pb.durationMs)
                .build()
        )
    }

    private fun buildNotification(): Notification {
        val now = pb.current
        val playing = pb.playState == MidiFilePlayer.State.PLAYING
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        fun action(iconRes: Int, title: String, act: String, req: Int) = Notification.Action.Builder(
            Icon.createWithResource(this, iconRes), title,
            PendingIntent.getService(
                this, req, Intent(this, PlaybackService::class.java).setAction(act),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        ).build()

        val text = when {
            now == null -> "대기 중"
            pb.playState == MidiFilePlayer.State.PAUSED -> "일시정지 · ${now.singer}".trimEnd(' ', '·')
            pb.busy && pb.playState == MidiFilePlayer.State.STOPPED -> "재생 준비 중..."
            else -> now.singer
        }
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(now?.title ?: "E-raySing")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(playing)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(
                action(
                    if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                    if (playing) "일시정지" else "재생", ACTION_TOGGLE, 1
                )
            )
            .addAction(action(android.R.drawable.ic_media_next, "다음", ACTION_NEXT, 2))
            .addAction(action(R.drawable.ic_stop, "정지", ACTION_STOP, 3))
            // 앱 완전 종료: 재생을 멈추고, 엔진을 정리하고, 화면과 프로세스까지 닫는다
            .addAction(action(R.drawable.ic_close, "닫기", ACTION_QUIT, 4))
            // 접힌 알림에는 재생·일시정지 / 다음 / 닫기 (정지는 펼치면 보임)
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 3))
            .build()
    }

    // ───────────── WakeLock ─────────────

    private fun setWakeLock(on: Boolean) {
        if (on) {
            if (wakeLock == null) {
                wakeLock = (getSystemService(POWER_SERVICE) as PowerManager)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "E-raySing:playback")
                    .apply { setReferenceCounted(false) }
            }
            wakeLock?.acquire(WAKELOCK_TIMEOUT_MS) // 이미 잡고 있으면 제한 시간만 새로 시작
        } else releaseWakeLock()
    }

    private fun releaseWakeLock() {
        if (wakeLock?.isHeld == true) wakeLock?.release()
    }

    // ───────────── 오디오 포커스 ─────────────

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> { // 다른 앱이 계속 재생: 일시정지하고 자동 재개는 하지 않는다
                resumeOnGain = false
                focusRequested = false
                pb.pause()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> { // 전화 등 잠깐: 끝나면 이어서 재생
                if (pb.playState == MidiFilePlayer.State.PLAYING) {
                    resumeOnGain = true
                    pb.pause()
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (resumeOnGain) {
                    resumeOnGain = false
                    if (pb.playState == MidiFilePlayer.State.PAUSED) pb.resume()
                }
            }
            // AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK: 그대로 재생
        }
    }

    private fun requestFocusIfNeeded() {
        if (focusRequested) return
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setOnAudioFocusChangeListener(focusListener, handler)
            .build()
        focusRequest = req
        audio.requestAudioFocus(req) // 거부되어도 재생은 계속 (포커스 상태만 추적)
        focusRequested = true
    }

    private fun abandonFocus() {
        focusRequest?.let { audio.abandonAudioFocusRequest(it) }
        focusRequest = null
        focusRequested = false
        resumeOnGain = false
    }

    // ───────────── 이어폰 분리 ─────────────

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { pb.pause() }
    }

    private fun setNoisyReceiver(on: Boolean) {
        if (on == noisyRegistered) return
        if (on) {
            ContextCompat.registerReceiver(
                this, noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED
            )
        } else runCatching { unregisterReceiver(noisyReceiver) }
        noisyRegistered = on
    }

    // ───────────── 출력 장치 변경 (블루투스/이어폰) ─────────────

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<AudioDeviceInfo>) = onRouteChange(addedDevices)
        override fun onAudioDevicesRemoved(removedDevices: Array<AudioDeviceInfo>) = onRouteChange(removedDevices)
    }

    private fun onRouteChange(devices: Array<AudioDeviceInfo>) {
        // 콜백 등록 직후에는 현재 연결된 장치 목록이 한꺼번에 들어오므로 무시한다
        if (SystemClock.elapsedRealtime() - deviceCallbackRegisteredAt < 1500) return
        if (devices.none { it.isSink }) return
        handler.removeCallbacks(restartAudioRunnable)
        handler.postDelayed(restartAudioRunnable, 600) // 연결 직후 경로가 안정될 때까지 잠깐 기다린 뒤 한 번만
    }
}
