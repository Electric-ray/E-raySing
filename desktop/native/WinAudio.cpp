// WinAudio.cpp — miniaudio(WASAPI) 구현. miniaudio 구현부는 이 파일에서만 컴파일한다.
#define MA_NO_DECODING
#define MA_NO_ENCODING
#define MA_NO_GENERATION
#define MA_NO_RESOURCE_MANAGER
#define MA_NO_NODE_GRAPH
#define MA_NO_ENGINE
#define MINIAUDIO_IMPLEMENTATION
#include "third_party/miniaudio.h"

#include "WinAudio.h"

#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#include <windows.h>
#include <mmsystem.h>

namespace eray {

void logf(const char* tag, const char* fmt, ...) {
    char msg[768];
    va_list ap;
    va_start(ap, fmt);
    vsnprintf(msg, sizeof(msg), fmt, ap);
    va_end(ap);
    char line[840];
    snprintf(line, sizeof(line), "[%s] %s\n", tag, msg);
    fputs(line, stderr);
    fflush(stderr);
    OutputDebugStringA(line);
}

struct AudioOut::Impl {
    ma_device device{};
    bool initialized = false;
};

static void dataCallback(ma_device* dev, void* out, const void*, ma_uint32 frames) {
    auto* ring = static_cast<StereoRing*>(dev->pUserData);
    auto* o = static_cast<int16_t*>(out);
    for (ma_uint32 i = 0; i < frames; ++i) {
        StereoRing::Frame f{};
        if (!ring->pop(f)) f = {0, 0}; // 언더런: 무음
        o[i * 2 + 0] = f.l;
        o[i * 2 + 1] = f.r;
    }
}

AudioOut::AudioOut() : impl_(new Impl) {}
AudioOut::~AudioOut() { close(); delete impl_; }

bool AudioOut::open(StereoRing* ring, uint32_t requestedRate) {
    std::lock_guard<std::mutex> lk(mtx_);
    if (opened_) return true;
    ring_ = ring;
    requested_ = requestedRate;

    ma_device_config cfg = ma_device_config_init(ma_device_type_playback);
    cfg.playback.format = ma_format_s16;
    cfg.playback.channels = 2;
    cfg.sampleRate = requestedRate;                 // 0 = 장치 기본
    cfg.dataCallback = dataCallback;
    cfg.pUserData = ring;
    cfg.performanceProfile = ma_performance_profile_low_latency;
    cfg.periodSizeInMilliseconds = 10;
    cfg.periods = 3;
    cfg.noPreSilencedOutputBuffer = MA_TRUE;
    cfg.noClip = MA_TRUE;

    ma_result r = ma_device_init(nullptr, &cfg, &impl_->device);
    if (r != MA_SUCCESS) {
        logf("WinAudio", "ma_device_init 실패: %s", ma_result_description(r));
        return false;
    }
    impl_->initialized = true;
    rate_ = impl_->device.sampleRate;
    opened_ = true;
    logf("WinAudio", "열림: %u Hz (요청 %u), 백엔드=%s", rate_, requestedRate,
         ma_get_backend_name(impl_->device.pContext->backend));
    return true;
}

bool AudioOut::start() {
    std::lock_guard<std::mutex> lk(mtx_);
    if (!opened_) return false;
    if (started_) return true;
    ma_result r = ma_device_start(&impl_->device);
    if (r != MA_SUCCESS) {
        logf("WinAudio", "ma_device_start 실패: %s", ma_result_description(r));
        return false;
    }
    started_ = true;
    return true;
}

void AudioOut::stop() {
    std::lock_guard<std::mutex> lk(mtx_);
    if (opened_ && started_) { ma_device_stop(&impl_->device); started_ = false; }
}

void AudioOut::close() {
    std::lock_guard<std::mutex> lk(mtx_);
    if (impl_->initialized) {
        ma_device_uninit(&impl_->device);
        impl_->initialized = false;
    }
    opened_ = false;
    started_ = false;
}

bool AudioOut::restart() {
    StereoRing* ring = ring_;
    uint32_t req = requested_;
    bool wasStarted;
    { std::lock_guard<std::mutex> lk(mtx_); wasStarted = started_; }
    close();
    if (!open(ring, req)) return false;
    return wasStarted ? start() : true;
}

void enterRealtimeLikeMode() {
    timeBeginPeriod(1);
    SetThreadPriority(GetCurrentThread(), THREAD_PRIORITY_HIGHEST);
}
void leaveRealtimeLikeMode() { timeEndPeriod(1); }

} // namespace eray
