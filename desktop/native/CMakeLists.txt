cmake_minimum_required(VERSION 3.22)
project(eraysing-native-win CXX C)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_C_STANDARD 11)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# upstream 소스는 C++17 스타일(u8string 이 std::string)을 가정한다 → C++20 의 char8_t 를 끈다.
# 이식 소스 경고는 소음이라 줄인다.
add_compile_definitions(_CRT_SECURE_NO_WARNINGS _SILENCE_ALL_CXX20_DEPRECATION_WARNINGS NOMINMAX)
set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -fno-char8_t -w")
set(CMAKE_C_FLAGS   "${CMAKE_C_FLAGS} -w")

# Android 앱과 같은 소스를 그대로 참조한다 (복사하지 않음).
set(ANDROID_CPP ${CMAKE_CURRENT_SOURCE_DIR}/../../app/src/main/cpp)
get_filename_component(ANDROID_CPP "${ANDROID_CPP}" ABSOLUTE)

# JAVA_HOME(-DJAVA_HOME=...) 의 include 를 직접 사용 (FindJNI 는 Windows 경로에서 오동작)
if(NOT JAVA_HOME)
    set(JAVA_HOME "$ENV{JAVA_HOME}")
endif()
file(TO_CMAKE_PATH "${JAVA_HOME}" JAVA_HOME)
if(NOT EXISTS "${JAVA_HOME}/include/jni.h")
    message(FATAL_ERROR "jni.h not found. Pass -DJAVA_HOME=<JDK 21 path>")
endif()
set(JNI_INCLUDE_DIRS "${JAVA_HOME}/include" "${JAVA_HOME}/include/win32")

# 결과물(.dll)은 desktop/native-out 에 모은다 — Gradle/실행 스크립트가 여기서 로드한다.
set(OUT_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../native-out)
set(CMAKE_RUNTIME_OUTPUT_DIRECTORY ${OUT_DIR})
set(CMAKE_LIBRARY_OUTPUT_DIRECTORY ${OUT_DIR})
foreach(cfg RELEASE RELWITHDEBINFO DEBUG MINSIZEREL)
    set(CMAKE_RUNTIME_OUTPUT_DIRECTORY_${cfg} ${OUT_DIR})
    set(CMAKE_LIBRARY_OUTPUT_DIRECTORY_${cfg} ${OUT_DIR})
endforeach()

# 공통 오디오 출력 (miniaudio / WASAPI)
add_library(winaudio STATIC WinAudio.cpp)
target_include_directories(winaudio PUBLIC ${CMAKE_CURRENT_SOURCE_DIR})
target_link_libraries(winaudio PUBLIC winmm ole32)

# ---------------------------------------------------------------------------
# emu88 — gearmulator 88lib
# ---------------------------------------------------------------------------
# 일부 서브프로젝트가 POSIX 용 "dl" 을 무조건 링크한다 → Windows 에는 없으므로 빈 INTERFACE 타깃으로 대체
if(WIN32 AND NOT TARGET dl)
    add_library(dl INTERFACE)
endif()

set(GEARMULATOR_ROOT ${ANDROID_CPP}/gearmulator)
add_subdirectory(${GEARMULATOR_ROOT}/source ${CMAKE_CURRENT_BINARY_DIR}/gearmulator-min)

# Android 앱에는 Superluminal(Windows 전용 프로파일러) SDK 가 포함돼 있지 않다.
# upstream CMake 가 WIN32 에서 켜는 DSP56K_USE_SUPERLUMINAL_PROFILING_API 를 끈다 (공유 소스는 수정하지 않음).
if(TARGET dsp56kBase)
    get_target_property(_dspDefs dsp56kBase COMPILE_DEFINITIONS)
    if(_dspDefs)
        list(REMOVE_ITEM _dspDefs DSP56K_USE_SUPERLUMINAL_PROFILING_API)
        set_target_properties(dsp56kBase PROPERTIES COMPILE_DEFINITIONS "${_dspDefs}")
    endif()
endif()

add_library(gearmulator-jni SHARED
    GearmulatorBridgeWin.cpp
    ${GEARMULATOR_ROOT}/GearmulatorEngine.cpp
    ${GEARMULATOR_ROOT}/Lcd88Renderer.cpp
)
target_include_directories(gearmulator-jni PRIVATE
    ${GEARMULATOR_ROOT} ${GEARMULATOR_ROOT}/source ${ANDROID_CPP} ${JNI_INCLUDE_DIRS})
target_link_libraries(gearmulator-jni PRIVATE 88lib winaudio)
set_target_properties(gearmulator-jni PROPERTIES PREFIX "")

# ---------------------------------------------------------------------------
# s-mu2000 — tarboh/S-MU2000
# ---------------------------------------------------------------------------
set(SMU2000_ROOT ${ANDROID_CPP}/smu2000)
add_subdirectory(${SMU2000_ROOT}/source ${CMAKE_CURRENT_BINARY_DIR}/smu2000-core)

add_library(mu2000-jni SHARED
    MU2000BridgeWin.cpp
    ${SMU2000_ROOT}/MU2000Engine.cpp
    ${SMU2000_ROOT}/Lcd2000Renderer.cpp
)
target_include_directories(mu2000-jni PRIVATE ${SMU2000_ROOT} ${ANDROID_CPP} ${JNI_INCLUDE_DIRS})
target_link_libraries(mu2000-jni PRIVATE smu2000_core winaudio)
set_target_properties(mu2000-jni PROPERTIES PREFIX "")
