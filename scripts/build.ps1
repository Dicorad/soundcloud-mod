param(
    [string]$Config = "config.properties"
)

$ErrorActionPreference = "Stop"

function Read-Properties {
    param([string]$Path)
    $result = @{}
    foreach ($raw in Get-Content -LiteralPath $Path) {
        $line = $raw.Trim()
        if (-not $line -or $line.StartsWith("#") -or $line.StartsWith("!")) { continue }
        if ($line -notmatch '^([A-Za-z0-9_.-]+)\s*=\s*(.*)$') { continue }
        $result[$matches[1]] = $matches[2].Trim()
    }
    return $result
}

function Assert-Value {
    param([string]$Key)
    if (-not $cfg.ContainsKey($Key) -or [string]::IsNullOrWhiteSpace($cfg[$Key]) -or $cfg[$Key] -like "REPLACE_*") {
        throw "Заполните '$Key' в $ConfigPath"
    }
    return $cfg[$Key]
}

$root = Split-Path -Parent $PSScriptRoot
$ConfigPath = if ([System.IO.Path]::IsPathRooted($Config)) { $Config } else { Join-Path $root $Config }
$cfg = Read-Properties -Path $ConfigPath

$pythonExe = if ($cfg.ContainsKey("python_exe") -and $cfg["python_exe"]) { $cfg["python_exe"] } else { "python" }
$treeName = if ($cfg.ContainsKey("source_tree") -and $cfg["source_tree"]) { $cfg["source_tree"] } else { "sc_ui_src" }
$tree = Join-Path $root $treeName

$apktool = Assert-Value "apktool.jar"
$zipalign = Assert-Value "zipalign.exe"
$apksigner = Assert-Value "apksigner.jar"
$keystore = Assert-Value "keystore"
$alias = Assert-Value "keystore_alias"
$storePass = Assert-Value "keystore_storepass"
$keyPass = Assert-Value "keystore_keypass"

$unsigned = Join-Path $root "sc_ui_unsigned.apk"
$aligned = Join-Path $root "sc_ui_aligned.apk"
$signed = Join-Path $root "SoundCloud_DicoradMod.apk"

if (-not (Test-Path -LiteralPath $tree -PathType Container)) {
    throw "Не найдено дерево исходников: $tree"
}

Write-Host "[1/4] Применение конфига к $tree"
& $pythonExe (Join-Path $PSScriptRoot "apply_config.py") --tree $tree --config $ConfigPath
if ($LASTEXITCODE -ne 0) { throw "apply_config.py завершился с кодом $LASTEXITCODE" }

Write-Host "[2/4] Сборка apktool"
$buildCache = Join-Path $tree "build"
if (Test-Path -LiteralPath $buildCache) {
    Remove-Item -LiteralPath $buildCache -Recurse -Force
}
& java -jar $apktool b $tree -o $unsigned
if ($LASTEXITCODE -ne 0) { throw "apktool завершился с кодом $LASTEXITCODE" }

Write-Host "[3/4] Выравнивание и подпись"
& $zipalign -p -f 4 $unsigned $aligned
if ($LASTEXITCODE -ne 0) { throw "zipalign завершился с кодом $LASTEXITCODE" }

& java -jar $apksigner sign `
    --ks $keystore `
    --ks-key-alias $alias `
    --ks-pass ("pass:" + $storePass) `
    --key-pass ("pass:" + $keyPass) `
    --v1-signing-enabled false `
    --v2-signing-enabled true `
    --v3-signing-enabled false `
    --min-sdk-version 26 `
    --out $signed `
    $aligned
if ($LASTEXITCODE -ne 0) { throw "apksigner завершился с кодом $LASTEXITCODE" }

if ($cfg.ContainsKey("adb.exe") -and $cfg.ContainsKey("device_serial") -and
    $cfg["adb.exe"] -and $cfg["device_serial"] -and $cfg["device_serial"] -notlike "REPLACE_*") {
    Write-Host "[4/4] Установка на устройство"
    & $cfg["adb.exe"] -s $cfg["device_serial"] install -r $signed
    if ($LASTEXITCODE -ne 0) { throw "adb install завершился с кодом $LASTEXITCODE" }
} else {
    Write-Host "[4/4] adb пропущен: не заданы adb.exe/device_serial"
}

Write-Host "Готово: $signed"
