cmake_minimum_required(VERSION 3.22.1)
project("eraysing-native" CXX C)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_C_STANDARD 11)

find_library(log-lib         log)
find_library(aaudio-lib      aaudio)
find_library(android-lib     android)
find_library(jnigraphics-lib jnigraphics)

# ---------------------------------------------------------------------------
# emu88 — dsp56300/gearmulator 88lib (Roland SC/MT 계열) + JNI
# E-rayMIDI_play 에서 가져온 소스 (gearmulator/source 는 upstream 구조 유지)
# ---------------------------------------------------------------------------
set(GEARMULATOR_ROOT ${CMAKE_CURRENT_SOURCE_DIR}/gearmulator)

add_subdirectory(${GEARMULATOR_ROOT}/source ${CMAKE_CURRENT_BINARY_DIR}/gearmulator-min)

add_library(
    gearmulator-jni
    SHARED
    GearmulatorBridge.cpp
    ${GEARMULATOR_ROOT}/GearmulatorEngine.cpp
    ${GEARMULATOR_ROOT}/Lcd88Renderer.cpp
)

target_include_directories(gearmulator-jni PRIVATE
    ${GEARMULATOR_ROOT}
    ${GEARMULATOR_ROOT}/source
)

target_compile_options(gearmulator-jni PRIVATE -O3 -fomit-frame-pointer -flto=thin)
target_link_options(gearmulator-jni PRIVATE -flto=thin)

target_link_libraries(gearmulator-jni
    88lib
    ${log-lib}
    ${aaudio-lib}
    ${jnigraphics-lib}
)

# ---------------------------------------------------------------------------
# s-mu2000 — tarboh/S-MU2000 (YAMAHA MU2000 LLE) + JNI
# 고정 커밋: d44b0891cb9550567db818c269122184be6fe158
# ---------------------------------------------------------------------------
set(SMU2000_ROOT ${CMAKE_CURRENT_SOURCE_DIR}/smu2000)

add_subdirectory(${SMU2000_ROOT}/source ${CMAKE_CURRENT_BINARY_DIR}/smu2000-core)

add_library(
    mu2000-jni
    SHARED
    MU2000Bridge.cpp
    ${SMU2000_ROOT}/MU2000Engine.cpp
    ${SMU2000_ROOT}/Lcd2000Renderer.cpp
)

target_include_directories(mu2000-jni PRIVATE
    ${SMU2000_ROOT}
)

target_compile_options(mu2000-jni PRIVATE -O3 -fomit-frame-pointer)

target_link_libraries(mu2000-jni
    smu2000_core
    ${log-lib}
    ${aaudio-lib}
    ${jnigraphics-lib}
)
