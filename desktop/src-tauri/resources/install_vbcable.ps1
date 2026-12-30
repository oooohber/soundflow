# Installs the official unmodified VB-CABLE virtual audio driver (www.vb-cable.com)
# only if it is not already installed on this machine.
# Note: VB-CABLE is donationware by Vincent Burel (VB-Audio Software).

$ErrorActionPreference = 'Stop'

function Test-VbCableInstalled {
    $checks = @(
        "$env:ProgramFiles\VB\CABLE\VBCABLE_ControlPanel.exe",
        "$env:SystemRoot\System32\drivers\vbaudio_cable64_win10.sys",
        "$env:SystemRoot\System32\drivers\vbaudio_cable64_win7.sys"
    )
    foreach ($p in $checks) {
        if ($p -and (Test-Path $p)) {
            return $true
        }
    }
    return $false
}

if (Test-VbCableInstalled) {
    Write-Output "VB-CABLE ja esta instalado."
    exit 0
}

[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

$urls = @(
    "https://download.vb-audio.com/Download_CABLE/VBCABLE_Driver_Pack46.zip",
    "https://download.vb-audio.com/Download_CABLE/VBCABLE_Driver_Pack45.zip"
)

$tempRoot = Join-Path $env:TEMP ("SoundFlow_VBCable_" + [Guid]::NewGuid().ToString("N").Substring(0, 8))
$zipPath = Join-Path $tempRoot "VBCABLE_Driver_Pack.zip"
New-Item -ItemType Directory -Force -Path $tempRoot | Out-Null

try {
    $downloaded = $false
    foreach ($u in $urls) {
        try {
            Write-Output "Baixando VB-CABLE oficial de $u ..."
            Invoke-WebRequest -Uri $u -OutFile $zipPath -UseBasicParsing -TimeoutSec 60
            if ((Test-Path $zipPath) -and ((Get-Item $zipPath).Length -gt 500000)) {
                $downloaded = $true
                break
            }
        } catch {
            Write-Warning "Falha ao baixar $u : $($_.Exception.Message)"
        }
    }

    if (-not $downloaded) {
        throw "Nao foi possivel baixar o pacote oficial do VB-CABLE. Verifique sua conexao e tente em Configuracoes ou em https://vb-audio.com/Cable/"
    }

    Write-Output "Extraindo pacote VB-CABLE..."
    Expand-Archive -Path $zipPath -DestinationPath $tempRoot -Force

    $setupExe = Join-Path $tempRoot "VBCABLE_Setup_x64.exe"
    if (-not (Test-Path $setupExe)) {
        $setupExe = Join-Path $tempRoot "VBCABLE_Setup.exe"
    }
    if (-not (Test-Path $setupExe)) {
        throw "Executavel de instalacao do VB-CABLE nao encontrado no pacote."
    }

    $sig = Get-AuthenticodeSignature -FilePath $setupExe
    $subject = if ($sig.SignerCertificate) { $sig.SignerCertificate.Subject } else { "" }
    if ($sig.Status -ne "Valid" -or $subject -notmatch "(?i)(BUREL\s+VINCENT|VINCENT\s+BUREL|VB-AUDIO)") {
        throw "Assinatura digital invalida ou nao reconhecida em $setupExe (Status: $($sig.Status), Assinante: $subject). Instalacao abortada por seguranca."
    }

    Write-Output "Assinatura digital validada ($subject)."
    Write-Output "Instalando driver VB-CABLE (solicitara permissao de administrador)..."
    $proc = Start-Process -FilePath $setupExe -ArgumentList "-i","-h" -WorkingDirectory $tempRoot -Verb RunAs -Wait -PassThru
    if ($proc.ExitCode -ne 0 -and -not (Test-VbCableInstalled)) {
        throw "O instalador do VB-CABLE retornou codigo $($proc.ExitCode)."
    }

    Write-Output "VB-CABLE instalado com sucesso! Reinicie o PC se o dispositivo nao aparecer imediatamente."
    exit 0
} finally {
    Remove-Item -Path $tempRoot -Recurse -Force -ErrorAction SilentlyContinue
}
