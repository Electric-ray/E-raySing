# Copies the JNI DLLs and the Visual C++ runtime DLLs next to each other so a packaged app runs
# on a PC without Visual Studio / VC++ Redistributable installed.
$ErrorActionPreference = 'Stop'
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$vs = if ($env:VS) { $env:VS } else { 'C:\Program Files\Microsoft Visual Studio\18\Community' }
$out = Join-Path $here 'resources\windows-x64'
New-Item -ItemType Directory -Force $out | Out-Null

foreach ($n in 'gearmulator-jni.dll', 'mu2000-jni.dll') {
    $f = Join-Path $here "native-out\$n"
    if (-not (Test-Path $f)) { throw "$n not found - run build_native.bat first" }
    Copy-Item $f $out -Force
}

# prefer the desktop (non-onecore) CRT folder
$crt = Get-ChildItem (Join-Path $vs 'VC\Redist\MSVC') -Recurse -Directory -Filter 'Microsoft.VC*.CRT' |
    Where-Object { $_.FullName -match '\\x64\\' } |
    Sort-Object @{ Expression = { $_.FullName -match 'onecore' } }, FullName | Select-Object -First 1
if (-not $crt) { throw "VC++ runtime (Microsoft.VC*.CRT) not found under $vs" }
Copy-Item (Join-Path $crt.FullName '*.dll') $out -Force
"resources ready: $out  (CRT from $($crt.FullName))"