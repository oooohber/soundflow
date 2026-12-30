# SoundFlow

Mixer de áudio de baixa latência para Windows (**Tauri v2 + React + Rust WASAPI**) com controle remoto para **Android** (**Jetpack Compose**).

## Recursos principais

- **Motor WASAPI de baixa latência** em modo usuário (sem drivers de kernel não assinados — seguro para anti-cheat).
- **Roteamento por app e por canal** com canais `HW OUT`, `BUS` virtuais (VB-CABLE), sub-mix independente (`route_gains`) e aba **Apps Mixer**.
- **Rack DSP completo (9 efeitos):** Gain, Noise Suppression, Gate, Compressor, Limiter, De-Esser, EQ paramétrico de 8 filtros, Saturator e Reverb — editáveis ao vivo no PC e no Android.
- **Soundboard / SFX** integrado como canal real de input (`InputSource::Soundboard`) no PC e sincronizado na aba **Deck** do Android por `clip.id` (com suporte a Macros e Widget na tela inicial).
- **Player & Letras sincronizadas** (Spotify / YouTube Music) com tradução, ambiente dinâmico da capa e sincronização em tempo real PC ↔ Android.
- **Tema OKLCH sincronizado (`ThemeSync`)** em tempo real do PC para o celular.
- **Atualizações automáticas via GitHub Releases** (`oooohber/soundflow`) com verificação obrigatória de HTTPS e SHA-256.

## Downloads e Atualizações

Baixe sempre a versão mais recente na página de [Releases do GitHub](https://github.com/oooohber/soundflow/releases/latest):

- **Windows:** `SoundFlow_<versão>_x64-setup.exe`
- **Android:** `SoundFlow-<versão>-release.apk`
- **Checksums:** `SHA256SUMS.txt`

Tanto o app Desktop quanto o app Android já vêm configurados para consultar `oooohber/soundflow` automaticamente em **Configurações → Atualizações (GitHub Releases)**.

## Publicar uma nova release

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\publish_release.ps1 -Tag "v0.9.1" -Notes "Correções e melhorias"
```

O script gera o `SHA256SUMS.txt` via `scripts/generate_release_checksums.ps1` e publica o `.exe`, o `.apk` e o `SHA256SUMS.txt` na release do GitHub usando `gh`.

## Segurança

- Chaves de assinatura Android (`*.jks`, `android/keystore.properties`) e `android/local.properties` ficam fora do repositório (`.gitignore`).
- Conexão PC ↔ Android autenticada por challenge-response **HMAC-SHA256**.
- Atualizações exigem **HTTPS** e validação obrigatória de hash **SHA-256**.
