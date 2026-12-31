param(
    [Parameter(Mandatory = $true)]
    [string]$Tag,
    [string]$Notes = "",
    [string]$Repo = "oooohber/soundflow",
    [string]$ExePath = "",
    [string]$ApkPath = ""
)

$ErrorActionPreference = "Stop"

$repoRoot = Split-Path -Parent $PSScriptRoot
$checksumScript = Join-Path $PSScriptRoot "generate_release_checksums.ps1"

if (-not (Test-Path -LiteralPath $checksumScript)) {
    throw "Script nao encontrado: $checksumScript"
}

if ([string]::IsNullOrWhiteSpace($ExePath)) {
    $nsisDir = Join-Path $repoRoot "desktop\src-tauri\target\x86_64-pc-windows-gnu\release\bundle\nsis"
    if (Test-Path -LiteralPath $nsisDir) {
        $latestExe = Get-ChildItem -LiteralPath $nsisDir -Filter "SoundFlow_*_x64-setup.exe" -File |
            Sort-Object LastWriteTime -Descending |
            Select-Object -First 1
        if ($null -ne $latestExe) {
            $ExePath = $latestExe.FullName
        }
    }
}

if ([string]::IsNullOrWhiteSpace($ApkPath)) {
    $apkDir = Join-Path $repoRoot "android\app\build\outputs\apk\release"
    if (Test-Path -LiteralPath $apkDir) {
        $latestApk = Get-ChildItem -LiteralPath $apkDir -Filter "SoundFlow-*-release.apk" -File |
            Sort-Object LastWriteTime -Descending |
            Select-Object -First 1
        if ($null -ne $latestApk) {
            $ApkPath = $latestApk.FullName
        }
    }
}

$assets = @()
if (-not [string]::IsNullOrWhiteSpace($ExePath)) {
    if (-not (Test-Path -LiteralPath $ExePath)) {
        throw "Instalador Windows nao encontrado: $ExePath"
    }
    $assets += (Resolve-Path -LiteralPath $ExePath).Path
}
if (-not [string]::IsNullOrWhiteSpace($ApkPath)) {
    if (-not (Test-Path -LiteralPath $ApkPath)) {
        throw "APK Android nao encontrado: $ApkPath"
    }
    $assets += (Resolve-Path -LiteralPath $ApkPath).Path
}

if ($assets.Count -eq 0) {
    throw "Nenhum artefato (.exe ou .apk) encontrado para publicar."
}

$tempDir = Join-Path ([System.IO.Path]::GetTempPath()) ("soundflow-release-" + [System.Guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Path $tempDir -Force | Out-Null
$sumsPath = Join-Path $tempDir "SHA256SUMS.txt"

try {
    $checksumArgs = @{
        OutFile = $sumsPath
    }
    if (-not [string]::IsNullOrWhiteSpace($ExePath)) {
        $checksumArgs.ExePath = (Resolve-Path -LiteralPath $ExePath).Path
    }
    if (-not [string]::IsNullOrWhiteSpace($ApkPath)) {
        $checksumArgs.ApkPath = (Resolve-Path -LiteralPath $ApkPath).Path
    }
    & $checksumScript @checksumArgs
    if (-not (Test-Path -LiteralPath $sumsPath)) {
        throw "Falha ao gerar SHA256SUMS.txt"
    }

    $ghExe = $null
    $ghCmd = Get-Command gh -ErrorAction SilentlyContinue
    if ($null -ne $ghCmd) {
        $ghExe = $ghCmd.Source
    } else {
        $pluginGh = Join-Path $env:USERPROFILE ".gemini\config\plugins\github\skills\github\scripts\gh.cmd"
        if (Test-Path -LiteralPath $pluginGh) {
            $ghExe = $pluginGh
        }
    }

    if ([string]::IsNullOrWhiteSpace($ghExe)) {
        throw "GitHub CLI (gh) nao encontrado no PATH nem no plugin GitHub."
    }

    $title = "SoundFlow $Tag"
    if ([string]::IsNullOrWhiteSpace($Notes)) {
        $Notes = "Release $Tag do SoundFlow (Desktop Windows + Android Remote)."
    }

    $ghArgs = @("release", "create", $Tag)
    $ghArgs += $assets
    $ghArgs += @($sumsPath, "--repo", $Repo, "--title", $title, "--notes", $Notes)

    Write-Host "Publicando $title em $Repo..."
    & $ghExe @ghArgs
    if ($LASTEXITCODE -ne 0) {
        throw "gh release create falhou (exit $LASTEXITCODE)"
    }
    Write-Host "Release publicada com sucesso: https://github.com/$Repo/releases/tag/$Tag"
} finally {
    if (Test-Path -LiteralPath $tempDir) {
        Remove-Item -LiteralPath $tempDir -Recurse -Force -ErrorAction SilentlyContinue
    }
}
