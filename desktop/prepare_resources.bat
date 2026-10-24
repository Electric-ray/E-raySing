@echo off
rem prepare_resources.bat - copy native DLLs + the VC++ runtime into resources\windows-x64 (bundled by jpackage)
setlocal
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0prepare_resources.ps1" || exit /b 1
endlocal