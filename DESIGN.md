# SoundFlow Visual Identity 3.2 — Fluid Borderless Studio

Single source of truth for **SoundFlow Desktop (v0.9.0, Tauri v2)** and **SoundFlow Remote (Android v0.9.0)**.

Evolved from real-world studio & mobile feedback:
- **Zero box-inside-box clutter:** borderless tonal separation (`glass`, `glass-hover`, `glass-active`, optional hairline `rim` on floating panels/modals only). No heavy boxed cards or redundant nested borders.
- **One continuous atmosphere:** subtle album-art ambient tint flows calmly behind the workspace (full immersion on Lyrics in both PC and Android, restrained calibrated top wash on Desktop mixer & mobile tabs so the user's chosen OKLCH palette stays primary).
- **Clean typography & tabular telemetry:** Sans-Serif for human labels (`SoundFlow`, channel names, deck pad labels); `tabular-nums` / monospace **only** for live telemetry (`-4.5 dB`, `15.0 ms`, `LUFS`, `1:24`).
- **Live PC → Mobile ThemeSync:** OKLCH palette resolved on Desktop is broadcast via WebSocket (`ThemeSync`) to every connected Android client and cached locally in `SharedPreferences`.

---

## 1. Tonal Surface & Fluid Glass System

| Role | CSS Token (Desktop) | Android Token | Default Value | Usage |
| --- | --- | --- | --- | --- |
| Void Canvas | `--sf-bg` | `StudioColors.Bg` | `#0B0D11` | Deepest backdrop beneath ambient gradient |
| Translucent Glass | `--sf-glass` | `StudioColors.Glass` | `rgba(255,255,255,0.045)` | Borderless strips, deck tiles, media bar, pills |
| Glass Hover | `--sf-glass-hover` | `StudioColors.GlassHover` | `rgba(255,255,255,0.08)` | Hover/secondary fluid pills & surfaces |
| Glass Active | `--sf-glass-active` | `StudioColors.GlassActive` | `rgba(255,255,255,0.12)` | Selected neutral controls |
| Hairline Rim | `--sf-rim` | `StudioColors.SubtleRim` | `rgba(255,255,255,0.065)` | Subtle `0.5–1px` inner rim on floating docks/modals only |
| Modal / Dock Base | `--sf-panel` | `StudioColors.Panel` | `#0F1217` | Translucent floating dock, popovers & dialogs |
| Recessed Well | `--sf-input` | `StudioColors.Input` | `#080A0D` | Fader trough & borderless inputs |
| Primary Text | `--sf-text` | `StudioColors.Text` | `#E8EDF4` | Titles, active lyrics, channel names |
| Secondary Text | `--sf-text-muted` | `StudioColors.Muted` | `#8C96A6` | Artists, units, inactive tabs |
| Dim Text | `--sf-text-dim` | `StudioColors.Dim` | `#5D6777` | Scale ticks, subtle hints |

> On `bgTone = "tinted"`, Desktop blends a subtle accent hue into `--sf-glass` and `--sf-rim` so glass layers harmonize organically with the adaptive canvas.

---

## 2. Semantic Accent Roles & `ThemeSync` Contract

| Role | Desktop (`UiThemeSnapshot`) | Android (`RemoteThemePalette` → `StudioColors`) | Default Hex | Meaning |
| --- | --- | --- | --- | --- |
| Primary | `accent` / `accent_fg` | `Mint` / `AccentFg` | `#2DD4A0` / `#070A0D` | HW outputs, active FX, play state |
| Secondary | `secondary` / `secondary_fg` | `Cyan` / `SecondaryFg` | `#4FA8D8` / `#070A0D` | Virtual Buses, routing, translation cue |
| Tertiary | `tertiary` / `tertiary_fg` | `Purple` / `TertiaryFg` | `#9089E8` / `#070A0D` | Personas, compressor FX, presets |
| Status OK | `ok` | — | `#34D399` | Online LED, healthy audio |
| Warning | `warn` | `Amber` | `#F0A83C` | Solo, GR, `-6 dB` to `0 dB` meter zone |
| Danger | `danger` | `Danger` | `#E8535B` | Mute, clipping (`0 dB+`), destructive actions |

### WebSocket `ThemeSync` Payload (`event: "ThemeSync"`)
Desktop resolves its OKLCH palette (8 presets, custom color, harmony, bg tone, intensity, WCAG foreground contrast) in `themeEngine.ts` and invokes `set_ui_theme_snapshot`. Rust stores `UiThemeSnapshot` on `SharedApp`, emits it immediately after `AuthOk`, and broadcasts live updates on every change. Android caches the last snapshot in `SharedPreferences` (`remote_theme_palette_v1`) and smoothly crossfades `StudioColors` (`480ms EaseInOut`).

---

## 3. Unified Motion Language (GPU Only)

| Token | Curve / Duration | Used For |
| --- | --- | --- |
| `EaseOut` | `cubic-bezier(0.23, 1.0, 0.32, 1.0)` | Taps, active pills, drawer toggles, hover transitions |
| `EaseInOut` | `cubic-bezier(0.42, 0.0, 0.20, 1.0)` | Lyric focus, auto-scroll, ambient & `ThemeSync` crossfades |
| Press | `110ms` | Tactile scale (`0.94–0.97`) + subtle haptic (mobile) |
| Fast UI | `180ms` | Pills, tabs, option trays, modal transitions |
| Lyric Focus | `400ms` | `opacity`, `transform`, active left accent indicator |
| Lyric Scroll | `540ms` | Smooth centered auto-scroll (pauses on manual scroll) |
| Ambient / Theme | `480ms` | Album-art wash & live `ThemeSync` palette transitions |

---

## 4. Platform Parity (Android v0.9.0 & Desktop v0.9.0)

| Surface | SoundFlow Desktop (PC v0.9.0) | SoundFlow Remote (Android v0.9.0) |
| --- | --- | --- |
| Atmosphere | Unified translucent bar + restrained album-art top wash | Shared living album-art ambient wash behind system bars (`y = 0`) |
| Mixer Strips | Borderless `sf-glass` columns, clean selects, single scrollable `HW+BUS` row | Borderless `Glass` strips, tall relative faders, single scrollable `HW+BUS` row |
| Apps Mixer | Dedicated vertical-fader `APPS` tab for live Windows audio sessions | Dedicated `Apps` tab with live session meters & mute/volume |
| Soundboard / SFX | Dedicated `SFX` tab (`SfxView.tsx`) backed by real `InputSource::Soundboard` channel (fader, mute, solo, DSP Rack, sub-mix, VU, HW/BUS routing) | Virtual synced `SFX` page inside Audio Deck + custom `PLAY_SFX` / `STOP_ALL_SFX` pads & macros referencing `clip.id` |
| DSP Rack | Modal rack with 9 real-time effects & sidechain routing | Dedicated `DspRackScreen` (portrait/landscape) with live `commit=false` slider edits |
| Sub-Mix | `Mix Geral · HW · BUS` fluid pills adjusting independent `route_gains` | Same `Mix Geral · HW · BUS` pills synced via `SetChannelRouteGain` |
| Fader / VU | Stereo VU with smooth peak-hold caps, `tabular-nums` ticks, magnetic feel | Full-height relative drag, `0 dB` magnetic snap, peak-hold dots |
| Lyrics | Dynamic ambient cover, `.sf-lyrics-mask`, `Ambos` smaller translation, collapsible drawer, manual-scroll pause + `Sincronizar`, 1-click Clean Mode | Identical visual hierarchy, `BlendMode.DstIn` mask, landscape hero art + drawer, 1-tap Fullscreen, monotonic clock sync (`-3s..+3s` offset) |
| Audio Deck | — (companion control) | Multi-page `HorizontalPager` (zero DnD conflict), live dB & meter activity, Home Screen Widget (2–4 pinned pads, fast-path SFX), synced `SFX` page |
| Auto-Update | GitHub Releases API (`oooohber/soundflow`, HTTPS + mandatory SHA-256) with optional custom JSON fallback | GitHub Releases API (`oooohber/soundflow`, HTTPS + mandatory SHA-256) with optional custom JSON fallback |
| Screen Care | Right-click `RightClickCat` easter egg preserved | `keepScreenOn` pill + OLED auto-dim (`OFF / 2m / 3m / 5m`) with tap-to-wake veil |
| Modals / FX | Translucent `sf-fluid-panel` + `sf-glass` cards, zero redundant borders | Clean borderless dialogs following live `ThemeSync` palette |

---

## 5. Soundboard / SFX & Deck Sync Contract

- **Real Input Channel (`InputSource::Soundboard`):** Desktop decodes imported audio (`.mp3`, `.wav`, `.ogg`, `.flac`, `.m4a`, `.aac`, ≤25 MB) off-thread via `symphonia` into 48 kHz stereo `f32` cache stored in `%APPDATA%\SoundFlow\sfx\<clip_id>.<ext>`. The 5 ms audio thread renders a single shared SFX block via non-blocking `try_lock()` and injects it into every channel configured as `Soundboard` — zero added WASAPI latency and never overwritten by `Auto-Patch`.
- **Stable Clip IDs (`clip.id`):** Every `SfxClip` carries a short readable ID (`sfx-<8hex>`) synced inside `MixerConfig.sfx_clips` via `StateSync`.
- **Desktop `SfxView`:** Fluid borderless pad grid displaying semantic accent (`mint` / `cyan` / `purple` / `amber` / `danger`), clip name, copyable `clip.id` (`sf-tabular`), duration, trim dB, inline edit/delete, drag-and-drop import, `Parar todos`, and live SFX channel mini-strip (or 1-click `Criar Canal SFX`).
- **Android Deck Sync:** Whenever `config.sfxClips` is non-empty, `AudioDeckScreen` appends a synced virtual `SFX` page (`Parar` pill + `+` "Fixar no Deck" button that creates a custom `PLAY_SFX` pad on page 1). Both direct pads, **Macros**, and **Home Screen Widget** actions (`WidgetCommandDispatcher` stateless fast path) reference clips by `targetId = clip.id` and dispatch `TriggerSfx` / `StopAllSfx` over HMAC-authenticated WebSocket.
