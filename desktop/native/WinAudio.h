// WinAudio.h
// Windows(WASAPI, miniaudio) 오디오 출력 + 락프리 링버퍼.
// Android 쪽 AAudio + AAudioRecover 를 대체한다. 두 엔진 브리지가 공유한다.
//
// 구조는 Android 와 동일하다:
//   렌더 스레드 → StereoRing push → 오디오 콜백은 pop 만 (무거운 연산 금지)
#pragma once

#include <atomic>
#include <cstdint>
#include <cstdio>
#include <cstdarg>
#include <mutex>

namespace eray {

// ---- 로그 (stderr + 디버거). JVM 콘솔/IDE 에서 보인다 --------------------------
void logf(const char* tag, const char* fmt, ...);

// ---- 스테레오 16bit 링버퍼 (생산자 1, 소비자 1) ---------------------------------
class StereoRing {
public:
    static constexpr int FRAMES = 16384;
    struct Frame { int16_t l, r; };

    int size() const {
        return (head_.load(std::memory_order_acquire) -
                tail_.load(std::memory_order_acquire) + FRAMES) % FRAMES;
    }
    void push(int16_t l, int16_t r) {
        int h = head_.load(std::memory_order_relaxed);
        int nh = (h + 1) % FRAMES;
        if (nh == tail_.load(std::memory_order_acquire)) return; // full: drop
        buf_[h] = {l, r};
        head_.store(nh, std::memory_order_release);
    }
    void pushBlock(const int16_t* interleaved, int frames) {
        for (int i = 0; i < frames; ++i) push(interleaved[i * 2], interleaved[i * 2 + 1]);
    }
    bool pop(Frame& f) {
        int t = tail_.load(std::memory_order_relaxed);
        if (t == head_.load(std::memory_order_acquire)) return false;
        f = buf_[t];
        tail_.store((t + 1) % FRAMES, std::memory_order_release);
        return true;
    }
    void reset() {
        head_.store(0, std::memory_order_relaxed);
        tail_.store(0, std::memory_order_relaxed);
    }
private:
    Frame buf_[FRAMES];
    std::atomic<int> head_{0}, tail_{0};
};

// ---- 오디오 출력 (miniaudio / WASAPI shared) ------------------------------------
// 콜백은 링버퍼에서 pop 만 한다. 언더런이면 무음.
class AudioOut {
public:
    AudioOut();
    ~AudioOut();

    // requestedRate: 0 이면 장치 고유 레이트. 그 외 값은 miniaudio 가 장치 레이트로 변환해준다
    // (s-mu2000 은 44100 고정이라 이쪽을 쓴다). 성공하면 true.
    bool open(StereoRing* ring, uint32_t requestedRate);
    bool start();
    void stop();
    void close();
    // 출력 장치가 바뀐 뒤 같은 조건으로 스트림을 다시 연다
    bool restart();
    // 실제로 열린 레이트 (open 성공 후 유효)
    uint32_t sampleRate() const { return rate_; }
    bool isOpen() const { return opened_; }

private:
    struct Impl;
    Impl* impl_ = nullptr;
    StereoRing* ring_ = nullptr;
    uint32_t requested_ = 0;
    uint32_t rate_ = 0;
    bool opened_ = false;
    bool started_ = false;
    std::mutex mtx_;
};

// 렌더 스레드용: 타이머 해상도 1ms, 스레드 우선순위 상향
void enterRealtimeLikeMode();
void leaveRealtimeLikeMode();

} // namespace eray
