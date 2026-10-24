@echo off
rem build_native.bat - build the Windows JNI DLLs (gearmulator-jni.dll, mu2000-jni.dll) into native-out\
rem usage: build_native.bat [cmake-target]      (no argument = build everything)
rem requires: Visual Studio (C++ tools + bundled CMake/Ninja), LLVM clang, JDK 21 (needs include\jni.h)
rem override locations with the environment variables VS, LLVM, JAVA_HOME if yours differ.
setlocal
if not defined VS set "VS=C:\Program Files\Microsoft Visual Studio\18\Community"
if not defined LLVM set "LLVM=C:\Program Files\LLVM\bin"
if not defined JAVA_HOME set "JAVA_HOME=C:\Program Files\Eclipse Adoptium\jdk-21.0.12.101-hotspot"
set "JAVA_HOME_FWD=%JAVA_HOME:\=/%"
set "CMAKE=%VS%\Common7\IDE\CommonExtensions\Microsoft\CMake\CMake\bin\cmake.exe"
set "NINJA_DIR=%VS%\Common7\IDE\CommonExtensions\Microsoft\CMake\Ninja"

call "%VS%\VC\Auxiliary\Build\vcvars64.bat" >nul || exit /b 1
set "PATH=%LLVM%;%NINJA_DIR%;%PATH%"

set "SRC=%~dp0native"
set "BLD=%~dp0native-build"

"%CMAKE%" -S "%SRC%" -B "%BLD%" -G Ninja -DCMAKE_BUILD_TYPE=Release ^
  -DCMAKE_C_COMPILER=clang -DCMAKE_CXX_COMPILER=clang++ -DJAVA_HOME="%JAVA_HOME_FWD%" || exit /b 1

if "%~1"=="" (
  "%CMAKE%" --build "%BLD%" -j 8
) else (
  "%CMAKE%" --build "%BLD%" -j 8 --target %1
)
endlocal