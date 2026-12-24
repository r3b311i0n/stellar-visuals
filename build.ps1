# Compiles src\ into jars\StellarVisuals.jar with the JDK 17 bundled with the game.
# Usage: powershell -ExecutionPolicy Bypass -File build.ps1
$ErrorActionPreference = 'Stop'

$modDir  = $PSScriptRoot
$modsDir = Split-Path $modDir -Parent
$gameDir = Split-Path $modsDir -Parent
$core    = Join-Path $gameDir 'starsector-core'
$jdkBin  = Join-Path $gameDir 'jre\bin'

# Library folders carry version numbers, so find each jar by name and use the newest.
function Find-LibJar([string]$name) {
    $jar = Get-ChildItem -Path (Join-Path $modsDir "*\jars\$name") |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if (-not $jar) { throw "$name not found under $modsDir" }
    $jar.FullName
}

$classpath = @(
    (Join-Path $core 'starfarer.api.jar')
    (Join-Path $core 'starfarer_obf.jar') # for the trails of fleets and the engine style of missiles, see FleetTrails.java and MissileFlames.java
    (Join-Path $core 'fs.common_obf.jar') # for GLListManager, see RingLight.java
    (Join-Path $core 'lwjgl.jar')
    (Join-Path $core 'lwjgl_util.jar')
    (Join-Path $core 'log4j-1.2.9.jar')
    (Join-Path $core 'json.jar')
    (Join-Path $core 'xstream-1.4.10.jar')
    (Find-LibJar 'LazyLib.jar')
    (Find-LibJar 'MagicLib.jar')
    (Find-LibJar 'Graphics.jar')
    (Find-LibJar 'LunaLib.jar')
) -join ';'

$classes = Join-Path $modDir 'build\classes'
if (Test-Path $classes) { Remove-Item $classes -Recurse -Force }
New-Item -ItemType Directory -Force $classes | Out-Null
$jarDir = Join-Path $modDir 'jars'
New-Item -ItemType Directory -Force $jarDir | Out-Null

$sources = @(Get-ChildItem (Join-Path $modDir 'src') -Recurse -Filter *.java | ForEach-Object { $_.FullName })

# Graphics.jar also contains .java files. Without -sourcepath, javac would compile those and we'd ship GraphicsLib classes.
& (Join-Path $jdkBin 'javac.exe') --release 17 -encoding UTF-8 -Xlint:deprecation -sourcepath (Join-Path $modDir 'src') -implicit:none -cp $classpath -d $classes $sources
if ($LASTEXITCODE -ne 0) { throw "javac failed with exit code $LASTEXITCODE" }

$jarFile = Join-Path $jarDir 'StellarVisuals.jar'
& (Join-Path $jdkBin 'jar.exe') --create --file $jarFile -C $classes .
if ($LASTEXITCODE -ne 0) { throw "jar failed with exit code $LASTEXITCODE (is the game running?)" }

Write-Output "Built $jarFile from $($sources.Count) source file(s)"
