@echo off
rem build_all.bat - native DLLs -> resources -> packaged app folder
rem result: build\compose\binaries\main\app\E-raySing\E-raySing.exe
setlocal
if not defined JAVA_HOME set "JAVA_HOME=C:\Program Files\Eclipse Adoptium\jdk-21.0.12.101-hotspot"
call "%~dp0build_native.bat" || exit /b 1
call "%~dp0prepare_resources.bat" || exit /b 1
pushd "%~dp0"
call gradlew.bat createDistributable --console=plain || (popd & exit /b 1)
popd
endlocal