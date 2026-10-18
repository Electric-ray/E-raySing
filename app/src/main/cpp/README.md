# 네이티브 소스 (app/src/main/cpp)

E-raySing 의 연주 엔진 두 가지와 JNI 연결부입니다. 업스트림 소스를 가져와 안드로이드용으로 조정한 것이므로
**출처와 수정 내역**을 아래에 남깁니다. 전체 라이선스 고지는 저장소 루트의 `THIRD_PARTY_NOTICES.md` 를 보세요.

```
cpp/
├─ CMakeLists.txt          두 엔진 + JNI 라이브러리 빌드 정의
├─ GearmulatorBridge.cpp   emu88 JNI 브리지        (E-raySing 코드)
├─ MU2000Bridge.cpp        s-mu2000 JNI 브리지     (E-raySing 코드)
├─ AAudioRecover.h         AAudio 스트림 복구      (E-raySing 코드)
├─ gearmulator/            emu88 엔진
│   ├─ source/             업스트림 gearmulator 소스 (아래 수정 목록 참고)
│   ├─ LICENSE.md          GPL-3.0 전문 (업스트림)
│   ├─ GearmulatorEngine.* , Lcd88Renderer.*            (E-raySing 코드)
│   └─ lcd88_back.h , lcd88_font.h                      (Nuked-SC55 프런트엔드에서 복사한 데이터)
└─ smu2000/                s-mu2000 엔진
    ├─ source/             업스트림 S-MU2000 을 안드로이드 빌드용으로 재구성한 소스
    ├─ LICENSE, NOTICE.txt BSD-3-Clause 및 MAME 유래 부분 고지 (업스트림)
    ├─ MU2000Engine.* , Lcd2000Renderer.*              (E-raySing 코드)
    └─ lcd_cgrom_fallback.h                             (lcd88_font.h 와 같은 HD44780 글꼴 표)
```

> ⚠️ ROM 이미지는 이 저장소에 **포함되어 있지 않습니다.** 각자 합법적으로 보유한 기기에서 준비해야 합니다.

## gearmulator (emu88)

- 업스트림: <https://github.com/dsp56300/gearmulator> · 라이선스 **GPL-3.0**
- `source/` 는 업스트림의 `source/` 트리를 가져온 것입니다. 로컬 업스트림 작업 사본(HEAD `6ef301a5f8972b6801f0ea756042931108637b67`)과 비교해
  **아래 7개 파일을 제외한 702개 파일은 내용이 동일**합니다.

| 구분 | 파일 (`source/` 기준) |
| --- | --- |
| 수정 | `CMakeLists.txt` |
| 수정 | `cpu/dsp56300/source/dsp56kBase/CMakeLists.txt` |
| 수정 | `ronaldo/88emu/88lib/c_interface.cpp` |
| 수정 | `ronaldo/88emu/88lib/c_interface.h` |
| 수정 | `ronaldo/88emu/88lib/hardwareDevice.cpp` |
| 수정 | `ronaldo/88emu/88lib/hardwareDevice.h` |
| 추가 | `framework/synthLib/buildconfig.h` |

수정 목적은 안드로이드(NDK) 빌드와 JNI 연동(파일 재생 중심 사용, 오디오 출력 연결)입니다.
GPL-3.0 에 따라 이 파일들은 수정된 버전임을 밝힙니다.

## S-MU2000 (s-mu2000)

- 업스트림: <https://github.com/tarboh/S-MU2000> · 라이선스 **BSD 3-Clause** (MAME 유래 장치 구현은 각 파일 헤더의 BSD-3-Clause)
- 가져온 기준 커밋: `d44b0891cb9550567db818c269122184be6fe158`
- 업스트림은 `src/`, `third_party/` 구조인데, 이 저장소의 `source/` 는 안드로이드 CMake 빌드에 맞게 **재구성하고 일부 수정**한 것입니다.
  `source/` 의 133개 파일 중 53개는 업스트림 파일과 내용이 같고, 나머지 80개는 재구성·수정·추가된 파일입니다
  (예: `CMakeLists.txt`, `mu2000.cpp/.h`, `roms_dir.h`, `compat/paths.h`, `dsp/` 이하 일부).
- 업스트림은 **ROM/웨이브/펌웨어를 배포하지 않으며**, ROM 은 사용자가 자신의 MU2000 에서 직접 추출해야 한다고 명시합니다.
  준비 방법은 업스트림 README 를 따르세요. ROM 을 이슈·릴리스 등 어디에도 올리지 마세요.

## Nuked-SC55 에서 가져온 데이터

- `gearmulator/lcd88_back.h` : SC-55/SC-88 LCD 배경 비트맵 (Nuked-SC55 프런트엔드의 배경에서 복사)
- `gearmulator/lcd88_font.h` : HD44780 5x8 글꼴 표 (Nuked-SC55 프런트엔드 `88emuplayer` 의 표와 동일)
- `smu2000/lcd_cgrom_fallback.h` : 위 글꼴 표와 같은 내용 (ROM 에 글꼴 파일이 없을 때의 대체용)

원 프로젝트: <https://github.com/nukeykt/Nuked-SC55> (nukeykt) — 파일 헤더 기준 **GPL-2.0 이상**.
이 앱의 LCD 렌더러는 화면 표시에 쓰이지 않고 엔진 래퍼가 함께 컴파일할 뿐입니다.

## E-raySing 이 직접 작성한 부분

`GearmulatorBridge.cpp`, `MU2000Bridge.cpp`, `AAudioRecover.h`, `GearmulatorEngine.*`, `MU2000Engine.*`, `Lcd*Renderer.*`,
`CMakeLists.txt` 는 이 프로젝트의 코드이며 저장소 전체와 같은 GPL-3.0 으로 배포됩니다.
(JNI 함수 이름이 Kotlin 패키지 `com.example.nukedsc55` 에 묶여 있어 그 패키지명을 바꾸면 이 브리지 파일의 함수명도 함께 바꿔야 합니다.)
