# E-raySing — Windows 데스크톱 판

Android 앱과 같은 연주 엔진(emu88, s-mu2000)과 같은 앱 로직을 Windows 11(x64)에서 쓰는 버전입니다.
Android 앱(`app/`)은 건드리지 않고, 이 폴더가 따로 빌드됩니다.

## 구성

| 부분 | 내용 |
| --- | --- |
| `native/` | JNI DLL 빌드(CMake). `app/src/main/cpp` 의 엔진 소스를 **복사 없이 그대로 참조**하고, Windows 용 오디오 출력(miniaudio, WASAPI)과 JNI 브리지만 새로 둠 |
| `src/main/kotlin/com/example/nukedsc55/` | 엔진 래퍼(ROM 경로를 설정에서 주입받음), DLL 로더. `SmfParser`·`MidiFilePlayer`·`Transposer`·`IEngine` 은 Android 소스를 빌드 때마다 동기화해서 사용(`build.gradle.kts` 의 `syncShared`) |
| `src/main/kotlin/com/example/eraysing/` | 앱 로직·화면. Android 판을 Compose Desktop 으로 옮긴 것. DB 는 Room 대신 SQLite(JDBC), 설정은 `%APPDATA%\E-raySing\settings.properties` |

사용자 데이터(설정, 곡 DB, 예약/플레이리스트)는 `%APPDATA%\E-raySing` 에 저장됩니다. 예외는 같은 폴더의 `error.log` 에 남습니다.

## 준비물 (빌드 PC)

- Windows 11 x64
- Visual Studio 2022 이상 (C++ 데스크톱 개발 — MSVC, CMake, Ninja 포함)
- LLVM clang (`C:\Program Files\LLVM`)
- JDK 21 (`include\jni.h` 가 있는 전체 JDK, 예: Temurin 21)

경로가 다르면 환경변수 `VS`, `LLVM`, `JAVA_HOME` 으로 지정합니다 (기본값은 `build_native.bat` 참고).

## 빌드

```
cd desktop
build_all.bat
```

순서: 네이티브 DLL 빌드(`build_native.bat`) → DLL 과 VC++ 런타임을 `resources\windows-x64` 로 복사(`prepare_resources.bat`) → `gradlew createDistributable`.

결과: `build\compose\binaries\main\app\E-raySing\E-raySing.exe`
**폴더 전체**를 옮기면 설치 없이 다른 PC 에서 실행됩니다 (Java·VC++ 런타임 포함, 약 180MB).

개발 중에는 `set JAVA_HOME=<JDK 21>` 후 `gradlew run` 으로 바로 실행할 수 있습니다.

## 처음 실행하면

ROM 과 MIDI 파일은 저장소에 없습니다. 설정 탭의 **폴더 선택** 버튼으로 아래 4곳을 지정합니다.

1. 곡(MIDI) 폴더 — 지정 후 "폴더 스캔 / 새로고침"
2. 가사 폴더 (선택)
3. emu88 ROM 폴더
4. s-mu2000 ROM 폴더 (`mu2000_flash.bin`, `dump/`, `standin/` …)

ROM 폴더 경로는 영문/숫자 경로를 권장합니다 (엔진이 경로를 UTF-8 로 받아 한글 경로는 검증하지 않았습니다).

## 점검 (화면 없이)

```
gradlew checkApp -Pengine=emu88      (또는 smu2000)
```

설정에 지정된 폴더로 스캔 → 검색 → 재생 → 키 조절 → 예약 자동 전환 → 키 0 복귀를 순서대로 확인합니다.

## Android 판과 다른 점

- 뒤로 가기는 **Esc** 키
- 포그라운드 서비스·알림·화면 켜짐 유지·저장소 권한은 없음
- 화면은 휴대폰 세로 레이아웃을 그대로 사용 (기본 창 480×900)
- 오디오는 WASAPI 공유 모드. s-mu2000 은 44100Hz 로 렌더하고 장치 레이트로 변환됨