// GearmulatorBridgeWin.cpp
// JNI bridge (Windows): 88emu (dsp56300/gearmulator 88lib) + miniaudio(WASAPI)
//
// Android 의 GearmulatorBridge.cpp 와 같은 구조/같은 JNI 함수 이름이다 (Kotlin 래퍼 재사용).
//   MIDI 이벤트  : Kotlin 스레드 → 큐(뮤텍스) → 렌더 스레드에서 드레인
//   오디오 렌더  : 렌더 스레드가 renderInt16() → 링버퍼 push
//   오디오 콜백  : 링버퍼 pop 만
// 88lib 의 emu88_context 는 스레드 세이프하지 않으므로 MIDI 드레인과 렌더는 같은 스레드에서 한다.
// LCD/패널 관련 JNI 는 데스크톱 버전에서 쓰지 않으므로 제외했다.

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
#include "gearmulator/GearmulatorEngine.h"

#define TAG "GearmulatorBridge"
#define LOGI(...) eray::logf(TAG, __VA_ARGS__)
#define LOGE(...) eray::logf(TAG, __VA_ARGS__)

using erayMidi::GearmulatorEngine;

struct MidiEv {
    bool isSysex;
    uint32_t packed;
    std::shared_ptr<std::vector<uint8_t>> sysex;
};
static std::deque<MidiEv>    g_evQ;
static std::mutex            g_evMtx;

static void drainMidiQueue(GearmulatorEngine& engine) {
    std::deque<MidiEv> local;
    {
        std::lock_guard<std::mutex> lk(g_evMtx);
        local.swap(g_evQ);
    }
    for (const MidiEv& ev : local) {
        if (ev.isSysex && ev.sysex) {
            engine.sendSysEx(ev.sysex->data(), ev.sysex->size());
        } else {
            engine.sendMidi(ev.packed & 0xFF, (ev.packed >> 8) & 0xFF, (ev.packed >> 16) & 0xFF);
        }
    }
}

static std::unique_ptr<GearmulatorEngine> s_engine;
static eray::StereoRing  s_ring;
static eray::AudioOut    s_audio;
static std::thread       s_renderThread;
static std::atomic<bool> s_renderThreadRunning{false};
static std::atomic<bool> s_bootDone{false};
static std::atomic<bool> s_running{false};
static bool              s_initialized = false;
static uint32_t          s_actualRate = 48000;
static constexpr int     kRenderChunk = 256;

static void renderLoop() {
    eray::enterRealtimeLikeMode();
    LOGI("render thread: opening synth (device=%s)...", s_engine->deviceName());
    if (!s_engine->init()) {
        LOGE("render thread: emu88_open_synth 실패 (ROM 누락/손상 가능성)");
        eray::leaveRealtimeLikeMode();
        return;
    }
    LOGI("render thread: 부팅 완료. 디바이스 네이티브 레이트=%u Hz, 출력=%u Hz",
         s_engine->actualSampleRate(), s_actualRate);
    s_bootDone.store(true, std::memory_order_release);

    std::vector<int16_t> buf(kRenderChunk * 2);
    constexpr int kHighWater = (eray::StereoRing::FRAMES * 3) / 4;
    while (s_renderThreadRunning.load(std::memory_order_relaxed)) {
        while (s_ring.size() >= kHighWater && s_renderThreadRunning.load(std::memory_order_relaxed)) {
            std::this_thread::sleep_for(std::chrono::milliseconds(1));
        }
        drainMidiQueue(*s_engine);
        s_engine->renderInt16(buf.data(), kRenderChunk);
        s_ring.pushBlock(buf.data(), kRenderChunk);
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
Java_com_example_nukedsc55_GearmulatorEngine_nativeInit(JNIEnv* env, jobject, jstring jRomDir, jstring jDeviceCliId)
{
    std::string romDir = toStd(env, jRomDir);
    std::string deviceCliId = toStd(env, jDeviceCliId);

    emu88_device_id deviceId;
    if (!erayMidi::resolveDeviceId(deviceCliId, &deviceId)) {
        LOGE("nativeInit: 알 수 없는 device id '%s'", deviceCliId.c_str());
        return JNI_FALSE;
    }
    s_engine = std::make_unique<GearmulatorEngine>(deviceId);
    s_engine->addRomPath(romDir);
    LOGI("nativeInit: device=%s romDir=%s", s_engine->deviceName(), romDir.c_str());
    s_initialized = true;
    s_bootDone.store(false);
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_example_nukedsc55_GearmulatorEngine_nativeStart(JNIEnv*, jobject)
{
    if (!s_initialized || !s_engine || s_running.load()) return;
    // 장치 고유 레이트로 연다. 88lib 가 필요하면 내부에서 리샘플링한다.
    if (!s_audio.open(&s_ring, 0)) { LOGE("오디오 장치 열기 실패"); return; }
    s_actualRate = s_audio.sampleRate();
    s_engine->setOutputSampleRate((double)s_actualRate);

    s_ring.reset();
    s_running = true;
    s_bootDone.store(false);
    s_renderThreadRunning = true;
    s_renderThread = std::thread(renderLoop);
    s_audio.start();
    LOGI("nativeStart: WASAPI @ %u Hz, 렌더 스레드 시작", s_actualRate);
}

JNIEXPORT void JNICALL
Java_com_example_nukedsc55_GearmulatorEngine_nativeRestartAudio(JNIEnv*, jobject)
{
    if (s_running.load()) s_audio.restart();
}

JNIEXPORT void JNICALL
Java_com_example_nukedsc55_GearmulatorEngine_nativeStop(JNIEnv*, jobject)
{
    if (!s_running.load()) return;
    stopThreadAndAudio();
}

JNIEXPORT void JNICALL
Java_com_example_nukedsc55_GearmulatorEngine_nativeTerm(JNIEnv*, jobject)
{
    if (!s_initialized) return;
    if (s_running.load()) stopThreadAndAudio();
    s_audio.close();
    if (s_engine) s_engine->shutdown();
    s_engine.reset();
    { std::lock_guard<std::mutex> lk(g_evMtx); g_evQ.clear(); }
    s_ring.reset();
    s_initialized = false;
    s_bootDone.store(false);
    LOGI("nativeTerm");
}

JNIEXPORT void JNICALL
Java_com_example_nukedsc55_GearmulatorEngine_nativeSendMidi(JNIEnv*, jobject, jint packed)
{
    if (!s_initialized) return;
    std::lock_guard<std::mutex> lk(g_evMtx);
    g_evQ.push_back({false, (uint32_t)packed, nullptr});
}

JNIEXPORT void JNICALL
Java_com_example_nukedsc55_GearmulatorEngine_nativeSendSysEx(JNIEnv* env, jobject, jbyteArray data, jint len)
{
    if (!s_initialized || len <= 0) return;
    jbyte* buf = env->GetByteArrayElements(data, nullptr);
    auto v = std::make_shared<std::vector<uint8_t>>((uint8_t*)buf, (uint8_t*)buf + len);
    env->ReleaseByteArrayElements(data, buf, JNI_ABORT);
    std::lock_guard<std::mutex> lk(g_evMtx);
    g_evQ.push_back({true, 0, v});
}

JNIEXPORT void JNICALL
Java_com_example_nukedsc55_GearmulatorEngine_nativeResetSynth(JNIEnv*, jobject)
{
    { std::lock_guard<std::mutex> lk(g_evMtx); g_evQ.clear(); }
    if (!s_initialized || !s_bootDone.load() || !s_engine) return;
    s_engine->reset();
}

JNIEXPORT jboolean JNICALL
Java_com_example_nukedsc55_GearmulatorEngine_nativeIsBootDone(JNIEnv*, jobject)
{
    return s_bootDone.load() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_example_nukedsc55_GearmulatorEngine_nativeGetSampleRate(JNIEnv*, jobject)
{
    return (jint)s_actualRate;
}

// ---- ROM 유틸 (프로세스 전역) --------------------------------------------------
JNIEXPORT void JNICALL
Java_com_example_nukedsc55_GearmulatorEngine_nativeAddRomPath(JNIEnv* env, jobject, jstring jPath)
{
    std::string p = toStd(env, jPath);
    emu88_add_rom_path(p.c_str());
}

JNIEXPORT jboolean JNICALL
Java_com_example_nukedsc55_GearmulatorEngine_nativeIsDeviceAvailable(JNIEnv* env, jobject, jstring jDeviceCliId)
{
    std::string id = toStd(env, jDeviceCliId);
    emu88_device_id deviceId;
    if (!erayMidi::resolveDeviceId(id, &deviceId)) return JNI_FALSE;
    return emu88_is_device_available(deviceId) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_example_nukedsc55_GearmulatorEngine_nativeDescribeRoms(JNIEnv* env, jobject, jstring jDeviceCliId)
{
    std::string id = toStd(env, jDeviceCliId);
    emu88_device_id deviceId;
    if (!erayMidi::resolveDeviceId(id, &deviceId)) return env->NewStringUTF("(알 수 없는 device id)");
    size_t needed = emu88_describe_device_roms(deviceId, nullptr, 0);
    std::vector<char> buf(needed + 1, 0);
    emu88_describe_device_roms(deviceId, buf.data(), buf.size());
    return env->NewStringUTF(buf.data());
}

JNIEXPORT void JNICALL
Java_com_example_nukedsc55_GearmulatorEngine_nativeRescanRoms(JNIEnv*, jobject)
{
    emu88_rescan_roms();
}

JNIEXPORT jstring JNICALL
Java_com_example_nukedsc55_GearmulatorEngine_nativeGetVersion(JNIEnv* env, jobject)
{
    return env->NewStringUTF(emu88_get_library_version_string());
}

} // extern "C"
