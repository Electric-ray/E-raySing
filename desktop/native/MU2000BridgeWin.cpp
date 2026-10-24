// MU2000BridgeWin.cpp
// JNI bridge (Windows): S-MU2000 (tarboh/S-MU2000, SH7042+SWP30x2 LLE) + miniaudio(WASAPI)
//
// Android 의 MU2000Bridge.cpp 와 같은 구조/JNI 이름. LCD 관련 JNI 는 제외.
// 출력은 44100Hz 고정(내부 리샘플러 없음) → miniaudio 에 44100 을 요청하면
// WASAPI 공유 모드에서 장치 레이트로 변환해주므로 피치가 정확하다.

#include <jni.h>

#include <thread>
#include <atomic>
#include <mutex>
#include <deque>
#include <vector>
#include <memory>
#include <chrono>
#include <string>
#include <cstring>
#include <cstdint>

#include "WinAudio.h"
#include "smu2000/MU2000Engine.h"

#define TAG "MU2000Bridge"
#define LOGI(...) eray::logf(TAG, __VA_ARGS__)
#define LOGE(...) eray::logf(TAG, __VA_ARGS__)

using erayMidi::MU2000Engine;

static std::deque<uint8_t> g_midiQ;
static std::mutex          g_midiMtx;

static void drainMidiQueue(MU2000Engine& engine) {
    std::deque<uint8_t> local;
    {
        std::lock_guard<std::mutex> lk(g_midiMtx);
        local.swap(g_midiQ);
    }
    for (uint8_t b : local) engine.midiInByte(b);
}

static std::unique_ptr<MU2000Engine> s_engine;
static eray::StereoRing  s_ring;
static eray::AudioOut    s_audio;
static std::thread       s_renderThread;
static std::atomic<bool> s_renderThreadRunning{false};
static std::atomic<bool> s_bootDone{false};
static std::atomic<bool> s_running{false};
static bool              s_initialized = false;
static uint32_t          s_actualRate = 44100;

static std::string s_programPath, s_waveDir, s_sintabPath, s_lcdFontPath;

static void renderLoop() {
    eray::enterRealtimeLikeMode();
    if (!s_engine->loadProgram(s_programPath)) {
        LOGE("프로그램 ROM 로딩 실패: %s (%s)", s_programPath.c_str(), s_engine->lastError());
        eray::leaveRealtimeLikeMode();
        return;
    }
    if (!s_engine->loadWave(s_waveDir)) {
        LOGE("웨이브 ROM 로딩 실패: %s (%s)", s_waveDir.c_str(), s_engine->lastError());
        eray::leaveRealtimeLikeMode();
        return;
    }
    if (!s_sintabPath.empty() && !s_engine->loadSintab(s_sintabPath)) {
        LOGE("sintab 로딩 실패(치명적이지 않음, 계속 진행): %s", s_engine->lastError());
    }
    s_engine->loadLcdFont(s_lcdFontPath); // 비어 있어도 내장 대체 폰트가 설치된다
    s_engine->setThreaded(false);
    s_engine->reset();
    LOGI("render thread: reset 완료, 부팅+렌더 루프 시작");

    while (s_renderThreadRunning.load(std::memory_order_relaxed)) {
        drainMidiQueue(*s_engine);

        int16_t l, r;
        s_engine->renderSample(l, r);
        s_ring.push(l, r);

        if (!s_bootDone.load(std::memory_order_relaxed) && s_engine->isBootReady()) {
            s_bootDone.store(true, std::memory_order_release);
            LOGI("render thread: 부팅 완료 (midi_ready)");
        }
        if (s_ring.size() >= (eray::StereoRing::FRAMES * 3) / 4) {
            std::this_thread::sleep_for(std::chrono::milliseconds(1));
        }
    }
    eray::leaveRealtimeLikeMode();
}

static std::string toStd(JNIEnv* env, jstring js) {
    if (!js) return "";
    const char* c = env->GetStringUTFChars(js, nullptr);
    std::string s(c);
    env->ReleaseStringUTFChars(js, c);
    return s;
}

static void stopThreadAndAudio() {
    s_running = false;
    s_renderThreadRunning = false;
    s_audio.stop();
    if (s_renderThread.joinable()) s_renderThread.join();
}

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_example_nukedsc55_MU2000Engine_nativeInit(
        JNIEnv* env, jobject, jstring jProgramPath, jstring jWaveDir,
        jstring jSintabPath, jstring jLcdFontPath)
{
    s_programPath = toStd(env, jProgramPath);
    s_waveDir     = toStd(env, jWaveDir);
    s_sintabPath  = toStd(env, jSintabPath);
    s_lcdFontPath = toStd(env, jLcdFontPath);

    s_engine = std::make_unique<MU2000Engine>();
    s_initialized = true;
    s_bootDone.store(false);
    LOGI("nativeInit: program=%s wave=%s", s_programPath.c_str(), s_waveDir.c_str());
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_example_nukedsc55_MU2000Engine_nativeStart(JNIEnv*, jobject)
{
    if (!s_initialized || !s_engine || s_running.load()) return;
    if (!s_audio.open(&s_ring, 44100)) { LOGE("오디오 장치 열기 실패"); return; }
    s_actualRate = 44100; // 엔진 출력 레이트(장치 변환은 miniaudio 가 처리)

    s_ring.reset();
    s_running = true;
    s_bootDone.store(false);
    s_renderThreadRunning = true;
    s_renderThread = std::thread(renderLoop);
    s_audio.start();
    LOGI("nativeStart: WASAPI (요청 44100Hz, 장치 %u Hz), 렌더 스레드 시작", s_audio.sampleRate());
}

JNIEXPORT void JNICALL
Java_com_example_nukedsc55_MU2000Engine_nativeRestartAudio(JNIEnv*, jobject)
{
    if (s_running.load()) s_audio.restart();
}

JNIEXPORT void JNICALL
Java_com_example_nukedsc55_MU2000Engine_nativeStop(JNIEnv*, jobject)
{
    if (!s_running.load()) return;
    stopThreadAndAudio();
}

JNIEXPORT void JNICALL
Java_com_example_nukedsc55_MU2000Engine_nativeTerm(JNIEnv*, jobject)
{
    if (!s_initialized) return;
    if (s_running.load()) stopThreadAndAudio();
    s_audio.close();
    s_engine.reset();
    { std::lock_guard<std::mutex> lk(g_midiMtx); g_midiQ.clear(); }
    s_ring.reset();
    s_initialized = false;
    s_bootDone.store(false);
    LOGI("nativeTerm");
}

JNIEXPORT void JNICALL
Java_com_example_nukedsc55_MU2000Engine_nativeSendMidi(JNIEnv* env, jobject, jbyteArray data, jint len)
{
    if (!s_initialized || len <= 0) return;
    jbyte* buf = env->GetByteArrayElements(data, nullptr);
    {
        std::lock_guard<std::mutex> lk(g_midiMtx);
        for (jint i = 0; i < len; ++i) g_midiQ.push_back(static_cast<uint8_t>(buf[i]));
    }
    env->ReleaseByteArrayElements(data, buf, JNI_ABORT);
}

JNIEXPORT void JNICALL
Java_com_example_nukedsc55_MU2000Engine_nativeAllSoundOff(JNIEnv*, jobject)
{
    if (!s_initialized) return;
    std::lock_guard<std::mutex> lk(g_midiMtx);
    for (int ch = 0; ch < 16; ++ch) {
        g_midiQ.push_back(0xB0 | ch); g_midiQ.push_back(120); g_midiQ.push_back(0); // All Sound Off
        g_midiQ.push_back(0xB0 | ch); g_midiQ.push_back(123); g_midiQ.push_back(0); // All Notes Off
    }
}

JNIEXPORT jboolean JNICALL
Java_com_example_nukedsc55_MU2000Engine_nativeIsBootDone(JNIEnv*, jobject)
{
    return s_bootDone.load() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_example_nukedsc55_MU2000Engine_nativeGetSampleRate(JNIEnv*, jobject)
{
    return (jint)s_actualRate;
}

JNIEXPORT jstring JNICALL
Java_com_example_nukedsc55_MU2000Engine_nativeGetLastError(JNIEnv* env, jobject)
{
    if (!s_engine) return env->NewStringUTF("");
    return env->NewStringUTF(s_engine->lastError());
}

} // extern "C"
