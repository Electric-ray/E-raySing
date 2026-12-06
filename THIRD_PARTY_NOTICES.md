# 서드파티 고지 (Third-Party Notices)

E-raySing 은 아래 오픈소스를 포함하거나 사용합니다. **각 구성요소의 저작권과 라이선스는 해당 권리자에게 있습니다.**
이 문서는 고지 목록이며, 라이선스 전문은 각 위치의 원문 파일을 따릅니다.

## 1. 저장소 자체

| 대상 | 라이선스 |
| --- | --- |
| E-raySing 앱 코드 (Kotlin, JNI 브리지, 문서) | **GPL-3.0** — 저장소 루트 `LICENSE` |

GPL-3.0 인 gearmulator 코어가 앱에 함께 링크되어 배포되므로, 앱 전체를 GPL-3.0 으로 배포합니다.

## 2. 소스에 포함된 구성요소 (`app/src/main/cpp/`)

수정·재구성 내역은 [`app/src/main/cpp/README.md`](app/src/main/cpp/README.md) 에 있습니다.

### emu88 엔진 — gearmulator

| 구성요소 | 라이선스 | 위치 | 비고 |
| --- | --- | --- | --- |
| [gearmulator](https://github.com/dsp56300/gearmulator) (dsp56300) | GPL-3.0 | `gearmulator/source/`, 전문: `gearmulator/LICENSE.md` | 7개 파일 수정·추가 |
| Nuked-SC55 파생 코드 ([nukeykt](https://github.com/nukeykt/Nuked-SC55)) | GPL-2.0 이상 | `gearmulator/source/ronaldo/` 의 일부 (파일 헤더에 표기) | gearmulator 에 포함된 파생물 |
| Nuked-SC55 프런트엔드 데이터 | GPL-2.0 이상 | `gearmulator/lcd88_back.h`, `lcd88_font.h` | LCD 배경·글꼴 표 복사 |
| libresample | BSD / LGPL (이중, 선택) | `gearmulator/source/3rdparty/libresample/` | `LICENSE-BSD.txt`, `LICENSE-LGPL.txt` |
| AsmJit | zlib | `gearmulator/source/cpu/dsp56300/source/asmjit/` | `LICENSE.md` |
| Musashi (MC68000 에뮬레이터, Karl Stenerud) | MIT 계열 허가 문구 | `gearmulator/source/cpu/mc68k/Musashi/` | `readme.txt` 의 라이선스 문구 |
| Intel ITT Notify (VTune SDK) | BSD-3-Clause / GPL (이중) | `gearmulator/source/cpu/dsp56300/source/vtuneSdk/` | `LICENSE.BSD`, `LICENSE.GPL` |
| sse2neon | MIT | `gearmulator/source/framework/baseLib/sse2neon.h` | 파일 헤더 |
| RCP/R36 재생 코드 (rcm2smf 기반) | MIT | `gearmulator/source/framework/synthLib/midi/rcp*.cpp` | 파일 헤더 |

### s-mu2000 엔진 — S-MU2000

| 구성요소 | 라이선스 | 위치 | 비고 |
| --- | --- | --- | --- |
| [S-MU2000](https://github.com/tarboh/S-MU2000) (tarboh) | BSD 3-Clause | `smu2000/source/`, `smu2000/LICENSE` | 커밋 `d44b0891…` 기준, 재구성·수정 |
| MAME 유래 장치 구현 (swp30, sh7042, hd44780 등) | BSD 3-Clause (각 파일 헤더) | `smu2000/source/mame/` | 상세: `smu2000/NOTICE.txt` |

S-MU2000 의 BSD-3-Clause 조건에 따라 저작권 고지와 조건, 면책 조항을 `smu2000/LICENSE`, `smu2000/NOTICE.txt` 로 함께 배포합니다.
MAME 전체는 GPL 이지만, S-MU2000 은 BSD-3-Clause 헤더가 붙은 개별 장치 구현만 사용하며 MAME 자체를 링크하지 않는다고 밝히고 있습니다(`NOTICE.txt`).

## 3. Gradle 의존성 (빌드 시 내려받음)

| 구성요소 | 라이선스 |
| --- | --- |
| Jetpack Compose (UI, Material 3), AndroidX Core / Activity / Room | Apache-2.0 |
| Kotlin 표준 라이브러리, kotlinx.coroutines | Apache-2.0 |
| JUnit 4 (테스트 전용) | EPL-1.0 |

## 4. 포함되지 않은 것 (사용자가 준비)

- **ROM 이미지**(Roland SC/MT/CM 계열, Yamaha MU2000 등): 각 제조사의 저작물이며 이 저장소 어디에도 포함되지 않습니다.
  S-MU2000 업스트림은 ROM 을 사용자가 **자신의 기기에서 직접 추출**해야 하며, 재배포(GitHub 포함)하지 말라고 명시합니다.
- **MIDI 반주 파일, 가사 파일**: 해당 권리자의 저작물입니다. 이 프로젝트는 데이터를 제공하지 않으며, 합법적으로 보유한 자료만 사용하세요.

Roland, Yamaha 및 각 제품명은 해당 회사의 상표입니다. 이 프로젝트는 어떤 제조사와도 제휴·후원 관계가 없습니다.

## 3. Windows 데스크톱 판 (`desktop/`)

| 구성요소 | 라이선스 | 위치 | 비고 |
| --- | --- | --- | --- |
| [miniaudio](https://github.com/mackron/miniaudio) 0.11.22 (David Reid) | Public Domain / MIT-0 (택일) | `desktop/native/third_party/miniaudio.h` | WASAPI 오디오 출력. 헤더 끝의 라이선스 문구 참고 |
| [Compose Multiplatform](https://github.com/JetBrains/compose-multiplatform) (JetBrains) | Apache-2.0 | Gradle 의존성 | 화면 |
| Kotlin / kotlinx.coroutines | Apache-2.0 | Gradle 의존성 | |
| [sqlite-jdbc](https://github.com/xerial/sqlite-jdbc) (Xerial) | Apache-2.0 (SQLite 자체는 퍼블릭 도메인) | Gradle 의존성 | 곡 인덱스 DB |
| Eclipse Temurin / OpenJDK 런타임 | GPL-2.0 + Classpath Exception | 배포 폴더의 `runtime/` (빌드 시 생성) | jpackage 로 포함 |
| Microsoft Visual C++ 런타임 DLL | Microsoft 재배포 가능 파일 (Visual Studio 라이선스 조건) | 배포 폴더의 `app/resources/` (빌드 시 생성) | `msvcp140.dll` 등 |

데스크톱 판의 JNI 브리지(`desktop/native/*.cpp`)는 저장소 라이선스(GPL-3.0)를 따릅니다.

## JMPlayer 포맷 분석 기록 (.OKA/.OKM/.OKW)

- 작성: JJOME (GitHub jihodaya) — https://github.com/jihodaya/jmplayer
- 포맷 문서(docs/formats/oka-okm-okw.md): CC BY 4.0 — 컨테이너 구조(0xA8 XOR, 헤더 오프셋, 가사 싱크/텍스트 블록)를 참고했다.
- 소스 코드(okafilehandler.cpp의 Johab 조합형 디코더 표): MIT License — `data/OkmFile.kt`에 Kotlin으로 옮겼다.
