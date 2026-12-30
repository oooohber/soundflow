[CmdletBinding()]
param(
    [string]$ExePath,
    [string]$ApkPath,
    [string]$OutFile = "SHA256SUMS.txt"
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$repoRoot = Split-Path -Parent $PSScriptRoot
$defaultExeDir = Join-Path $repoRoot "desktop\src-tauri\target\x86_64-pc-windows-gnu\release\bundle\nsis"
$defaultApkDir = Join-Path $repoRoot "android\app\build\outputs\apk\release"

function Resolve-LatestArtifact {
    param(
        [string]$Directory,
        [string]$Filter
    )
    if (-not (Test-Path -LiteralPath $Directory -PathType Container)) {
        return $null
    }
    $item = Get-ChildItem -LiteralPath $Directory -Filter $Filter -File -ErrorAction SilentlyContinue |
        Sort-Object -Property LastWriteTimeUtc -Descending |
        Select-Object -First 1
    if ($null -eq $item) {
        return $null
    }
    return $item.FullName
}

$targets = @()

if (-not [string]::IsNullOrWhiteSpace($ExePath)) {
    if (-not (Test-Path -LiteralPath $ExePath -PathType Leaf)) {
        Write-Error "EXE informado nao encontrado: $ExePath"
        exit 1
    }
    $targets += (Resolve-Path -LiteralPath $ExePath).ProviderPath
} else {
    $detectedExe = Resolve-LatestArtifact -Directory $defaultExeDir -Filter "SoundFlow_*_x64-setup.exe"
    if ($null -ne $detectedExe) {
        $targets += $detectedExe
    }
}

if (-not [string]::IsNullOrWhiteSpace($ApkPath)) {
    if (-not (Test-Path -LiteralPath $ApkPath -PathType Leaf)) {
        Write-Error "APK informado nao encontrado: $ApkPath"
        exit 1
    }
    $targets += (Resolve-Path -LiteralPath $ApkPath).ProviderPath
} else {
    $detectedApk = Resolve-LatestArtifact -Directory $defaultApkDir -Filter "SoundFlow-*-release.apk"
    if ($null -ne $detectedApk) {
        $targets += $detectedApk
    }
}

if ($targets.Count -eq 0) {
    Write-Error "Nenhum artefato de release encontrado. Verifique os caminhos padrao ou informe -ExePath / -ApkPath."
    exit 1
}

$lines = @()
foreach ($filePath in $targets) {
    $hash = (Get-FileHash -LiteralPath $filePath -Algorithm SHA256).Hash.ToLowerInvariant()
    $fileName = [System.IO.Path]::GetFileName($filePath)
    $lines += "$hash  $fileName"
}

if ([System.IO.Path]::IsPathRooted($OutFile)) {
    $resolvedOut = $OutFile
} else {
    $resolvedOut = Join-Path (Get-Location).Path $OutFile
}

$outDir = Split-Path -Parent $resolvedOut
if (-not [string]::IsNullOrWhiteSpace($outDir) -and -not (Test-Path -LiteralPath $outDir -PathType Container)) {
    New-Item -ItemType Directory -Path $outDir -Force | Out-Null
}

$content = ($lines -join "`n") + "`n"
$utf8NoBom = New-Object System.Text.UTF8Encoding($false)
[System.IO.File]::WriteAllText($resolvedOut, $content, $utf8NoBom)

Write-Host "Checksums SHA-256 gravados em: $resolvedOut"
foreach ($line in $lines) {
    Write-Host "  $line"
}
