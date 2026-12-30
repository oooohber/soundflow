import React, { useState } from "react";
import {
  AlignLeft,
  AudioLines,
  ExternalLink,
  Layers,
  Music2,
  Pause,
  Play,
  QrCode,
  Settings,
  SkipBack,
  SkipForward,
  Sliders,
  SlidersHorizontal,
  Sparkles,
} from "lucide-react";
import { BRAND } from "../config/brand";
import { LatencyBreakdown, MediaState } from "../types/mixer";
import { SoundFlowLogo } from "./SoundFlowLogo";

interface TopBarProps {
  sampleRate: number;
  latencyMs: number;
  busLatencyMs: number;
  latencyBreakdown?: LatencyBreakdown;
  online: boolean;
  media: MediaState;
  connectedClients: number;
  activePersonaName?: string | null;
  lyricsOpen?: boolean;
  lyricsWindowOpen?: boolean;
  openAppsCount?: number;
  sfxCount?: number;
  activeView?: "mixer" | "apps" | "sfx";
  onSelectView?: (view: "mixer" | "apps" | "sfx") => void;
  onMediaAction: (action: "previous" | "play_pause" | "next") => void;
  onToggleLyrics: () => void;
  onOpenLyricsWindow?: () => void;
  onOpenAppMixer?: () => void;
  onOpenAppRouter: () => void;
  onOpenPersonas: () => void;
  onOpenQr: () => void;
  onOpenSettings: () => void;
}

export const TopBar: React.FC<TopBarProps> = ({
  sampleRate,
  latencyMs,
  busLatencyMs,
  latencyBreakdown,
  online,
  media,
  connectedClients,
  activePersonaName,
  lyricsOpen = false,
  lyricsWindowOpen = false,
  openAppsCount = 0,
  sfxCount = 0,
  activeView = "mixer",
  onSelectView,
  onMediaAction,
  onToggleLyrics,
  onOpenLyricsWindow,
  onOpenAppMixer,
  onOpenAppRouter,
  onOpenPersonas,
  onOpenQr,
  onOpenSettings,
}) => {
  const [latencyPopover, setLatencyPopover] = useState<"hw" | "bus" | null>(null);

  const engineMs = latencyBreakdown?.engine_ms ?? 5.0;
  const hwOutMs = latencyBreakdown?.hw_output_ms ?? Math.max(0, latencyMs - engineMs);
  const busOutMs = latencyBreakdown?.bus_output_ms ?? Math.max(0, busLatencyMs - engineMs);

  return (
    <header className="h-14 px-4 bg-transparent flex items-center justify-between gap-3 shrink-0 relative z-30">
      {/* Brand (click to return to main Mixer view) */}
      <button
        type="button"
        onClick={() => onSelectView?.("mixer")}
        className="flex items-center gap-2.5 min-w-0 shrink-0 rounded-xl pr-1.5 transition-[opacity,transform] duration-150 ease-sf-out hover:opacity-90 active:scale-[0.98] cursor-pointer"
        title="Voltar ao Mixer principal"
      >
        <SoundFlowLogo size={32} className="shrink-0" />
        <div className="flex items-baseline gap-2 min-w-0">
          <span className="font-semibold tracking-tight text-[13px] text-sf-text truncate">
            {BRAND.name}
          </span>
          <span className="hidden xl:inline text-[10px] font-medium tracking-wider text-sf-text-dim uppercase">
            {BRAND.badge}
          </span>
        </div>
      </button>

      {/* Unified Borderless Media Controller Pill */}
      <div className="flex items-center gap-2.5 pl-1.5 pr-2 py-1 rounded-full bg-sf-glass hover:bg-sf-glass-hover transition-[background-color] duration-150 ease-sf-out max-w-[390px] min-w-[200px] flex-1 mx-2">
        {media.thumbnail_b64 ? (
          <img
            src={media.thumbnail_b64}
            alt=""
            className="w-8 h-8 rounded-full object-cover shrink-0 shadow-[0_2px_10px_rgba(0,0,0,0.4)]"
          />
        ) : (
          <div className="w-8 h-8 rounded-full bg-sf-glass-active flex items-center justify-center shrink-0">
            <Music2 className="w-3.5 h-3.5 text-sf-text-muted" />
          </div>
        )}

        <div
          className="flex-1 min-w-0 cursor-pointer"
          onClick={onToggleLyrics}
          title="Abrir letra sincronizada"
        >
          <div className="flex items-center gap-1.5 min-w-0">
            {media.available && media.source_label && (
              <span
                className="px-1.5 py-[1px] rounded-full text-[9px] font-semibold tracking-wide shrink-0"
                style={{
                  backgroundColor: media.source_label.toLowerCase().includes("spotify")
                    ? "rgba(29,185,84,0.18)"
                    : media.source_label.toLowerCase().includes("yt")
                      ? "rgba(255,77,106,0.18)"
                      : "rgb(var(--sf-secondary-rgb) / 0.18)",
                  color: media.source_label.toLowerCase().includes("spotify")
                    ? "#1DB954"
                    : media.source_label.toLowerCase().includes("yt")
                      ? "#FF4D6A"
                      : "var(--sf-secondary)",
                }}
              >
                {media.source_label.toUpperCase()}
              </span>
            )}
            <div className="text-[11px] font-medium text-sf-text truncate leading-tight">
              {media.available && media.title ? media.title : "Spotify / YouTube Music"}
            </div>
          </div>
          <div className="text-[10px] text-sf-text-muted truncate leading-tight mt-0.5">
            {media.available && media.artist ? media.artist : "Aguardando reprodução"}
          </div>
        </div>

        <div className="flex items-center gap-0.5 shrink-0">
          <button
            onClick={onToggleLyrics}
            className={`px-2.5 py-1 rounded-full flex items-center gap-1 text-[10px] font-semibold tracking-wide transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.96] mr-0.5 ${
              lyricsOpen
                ? "bg-sf-secondary text-sf-secondary-fg"
                : "bg-sf-glass-hover hover:bg-sf-glass-active text-sf-secondary"
            }`}
            title="Ver Letra Sincronizada + Tradução"
          >
            <AlignLeft className="w-3 h-3" />
            <span>LETRA</span>
          </button>
          {onOpenLyricsWindow && (
            <button
              onClick={onOpenLyricsWindow}
              className={`w-7 h-7 rounded-full flex items-center justify-center transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.94] mr-0.5 ${
                lyricsWindowOpen
                  ? "bg-sf-secondary/20 text-sf-secondary"
                  : "hover:bg-sf-glass-active text-sf-text-muted hover:text-sf-secondary"
              }`}
              title="Abrir letra em janela separada"
            >
              <ExternalLink className="w-3 h-3" />
            </button>
          )}
          <button
            onClick={() => onMediaAction("previous")}
            className="w-7 h-7 rounded-full flex items-center justify-center hover:bg-sf-glass-active text-sf-text-muted hover:text-sf-text transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.94]"
            title="Previous Track"
          >
            <SkipBack className="w-3.5 h-3.5" />
          </button>
          <button
            onClick={() => onMediaAction("play_pause")}
            className="w-7 h-7 rounded-full flex items-center justify-center bg-sf-accent/15 hover:bg-sf-accent/25 text-sf-accent transition-[background-color,transform] duration-150 ease-sf-out active:scale-[0.94]"
            title="Play / Pause"
          >
            {media.is_playing ? (
              <Pause className="w-3.5 h-3.5" />
            ) : (
              <Play className="w-3.5 h-3.5 ml-[1px]" />
            )}
          </button>
          <button
            onClick={() => onMediaAction("next")}
            className="w-7 h-7 rounded-full flex items-center justify-center hover:bg-sf-glass-active text-sf-text-muted hover:text-sf-text transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.94]"
            title="Next Track"
          >
            <SkipForward className="w-3.5 h-3.5" />
          </button>
        </div>
      </div>

      {/* Telemetry & Fluid Borderless Action Pills */}
      <div className="flex items-center gap-2 shrink-0 relative">
        <div className="hidden xl:flex items-center gap-1 text-[10px] font-mono sf-tabular text-sf-text-muted mr-1">
          <span className="font-medium tracking-wide">WASAPI LL</span>
          <span className="text-sf-text-dim px-0.5">·</span>
          <span>{(sampleRate / 1000).toFixed(0)} KHZ</span>
          <span className="text-sf-text-dim px-0.5">·</span>

          <button
            onClick={() => setLatencyPopover((v) => (v === "hw" ? null : "hw"))}
            className={`px-2 py-0.5 rounded-full transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.96] ${
              latencyPopover === "hw"
                ? "bg-sf-glass-active text-sf-text"
                : "hover:bg-sf-glass-hover hover:text-sf-text"
            }`}
            title="Click for HW Path Latency breakdown"
          >
            HW {latencyMs.toFixed(1)} MS
          </button>

          <span className="text-sf-text-dim">·</span>

          <button
            onClick={() => setLatencyPopover((v) => (v === "bus" ? null : "bus"))}
            className={`px-2 py-0.5 rounded-full transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.96] ${
              latencyPopover === "bus"
                ? "bg-sf-glass-active text-sf-secondary"
                : "hover:bg-sf-glass-hover hover:text-sf-secondary"
            }`}
            title="Click for Bus Path Latency breakdown"
          >
            BUS {busLatencyMs.toFixed(1)} MS
          </button>
        </div>

        {/* Click-outside backdrop for latency popover */}
        {latencyPopover && (
          <div
            className="fixed inset-0 z-40"
            onClick={() => setLatencyPopover(null)}
            aria-hidden="true"
          />
        )}

        {/* Latency Breakdown Popover */}
        {latencyPopover && (
          <div className="absolute top-full right-36 mt-2.5 w-72 sf-fluid-panel rounded-2xl p-4 z-50 text-[11px]">
            <div className="text-[10px] tracking-[0.12em] uppercase text-sf-text font-semibold mb-3">
              {latencyPopover === "hw" ? "HW Path Latency" : "Bus Path Latency"}
            </div>

            <div className="space-y-1.5 font-mono sf-tabular">
              <div className="flex justify-between text-sf-text font-semibold">
                <span className="font-sans font-medium text-sf-text-muted">Total</span>
                <span>
                  {(latencyPopover === "hw" ? latencyMs : busLatencyMs).toFixed(1)} ms
                </span>
              </div>
              <div className="flex justify-between text-sf-text-muted">
                <span className="font-sans text-sf-text-dim">{BRAND.name} Engine</span>
                <span className="text-sf-text">{engineMs.toFixed(1)} ms</span>
              </div>
              <div className="flex justify-between text-sf-text-muted">
                <span className="font-sans text-sf-text-dim">
                  {latencyPopover === "hw" ? "Audio Output" : "Bus Output"}
                </span>
                <span className="text-sf-text">
                  {(latencyPopover === "hw" ? hwOutMs : busOutMs).toFixed(1)} ms
                </span>
              </div>
            </div>

            <div className="h-px bg-sf-rim my-3" />

            <div className="space-y-1.5 max-h-40 overflow-y-auto sf-no-scrollbar">
              {(latencyPopover === "hw"
                ? latencyBreakdown?.hw_devices ?? []
                : latencyBreakdown?.bus_devices ?? []
              ).map((dev) => (
                <div key={dev.id} className="flex justify-between gap-2">
                  <span className="text-sf-text-muted truncate" title={dev.device_name}>
                    {dev.name}
                  </span>
                  <span className="text-sf-text font-mono sf-tabular shrink-0">
                    {dev.total_ms.toFixed(1)} ms
                  </span>
                </div>
              ))}
            </div>
          </div>
        )}

        {/* Online LED */}
        <div
          className="flex items-center gap-1.5 px-2 py-1 text-[10px] font-semibold tracking-wider"
          title={online ? "Engine online" : "Engine offline"}
        >
          <span
            className={`w-1.5 h-1.5 rounded-full ${
              online
                ? "bg-sf-ok shadow-[0_0_8px_rgb(var(--sf-ok-rgb)/0.65)]"
                : "bg-sf-danger"
            }`}
          />
          <span className={online ? "text-sf-ok" : "text-sf-danger"}>
            {online ? "ONLINE" : "OFFLINE"}
          </span>
        </div>

        <button
          onClick={onOpenPersonas}
          className="flex items-center gap-1.5 px-2.5 py-1.5 rounded-full bg-sf-tertiary/10 hover:bg-sf-tertiary/20 text-sf-tertiary transition-[background-color,transform] duration-150 ease-sf-out active:scale-[0.96] max-w-[156px]"
          title="Save & Load User Personas"
        >
          <Sparkles className="w-3.5 h-3.5 shrink-0" />
          <span className="text-[10px] font-semibold tracking-wide truncate">
            {activePersonaName ? activePersonaName : "PERSONA"}
          </span>
        </button>

        <div
          className="flex items-center gap-0.5 bg-sf-glass rounded-full p-0.5 shrink-0"
          role="tablist"
          aria-label="Visualizações do SoundFlow"
        >
          <button
            type="button"
            role="tab"
            aria-selected={activeView === "mixer"}
            onClick={() => onSelectView?.("mixer")}
            className={`flex items-center gap-1 px-2.5 py-1 rounded-full whitespace-nowrap transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.97] ${
              activeView === "mixer"
                ? "bg-sf-accent text-sf-accent-fg shadow-[0_2px_12px_rgb(var(--sf-accent-rgb)/0.28)]"
                : "text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-hover"
            }`}
            title="Mixer principal de canais e barramentos"
          >
            <SlidersHorizontal
              className={`w-3 h-3 shrink-0 ${
                activeView === "mixer" ? "text-sf-accent-fg" : "text-sf-accent"
              }`}
            />
            <span className="text-[10px] font-semibold tracking-wide">MIXER</span>
          </button>

          <button
            type="button"
            role="tab"
            aria-selected={activeView === "apps"}
            onClick={() => {
              if (onSelectView) {
                onSelectView(activeView === "apps" ? "mixer" : "apps");
              } else {
                onOpenAppMixer?.();
              }
            }}
            className={`flex items-center gap-1 px-2.5 py-1 rounded-full whitespace-nowrap transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.97] ${
              activeView === "apps"
                ? "bg-sf-accent text-sf-accent-fg shadow-[0_2px_12px_rgb(var(--sf-accent-rgb)/0.28)]"
                : "text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-hover"
            }`}
            title={
              activeView === "apps"
                ? "Voltar ao Mixer principal"
                : "Mixer de Apps — Faders verticais por aplicativo"
            }
          >
            <Sliders
              className={`w-3 h-3 shrink-0 ${
                activeView === "apps" ? "text-sf-accent-fg" : "text-sf-accent"
              }`}
            />
            <span className="text-[10px] font-semibold tracking-wide">APPS</span>
            {openAppsCount > 0 && (
              <span
                className={`px-1.5 py-[1px] rounded-full text-[9px] font-mono sf-tabular font-bold ${
                  activeView === "apps"
                    ? "bg-sf-bg/25 text-sf-accent-fg"
                    : "bg-sf-accent/20 text-sf-accent"
                }`}
              >
                {openAppsCount}
              </span>
            )}
          </button>

          <button
            type="button"
            role="tab"
            aria-selected={activeView === "sfx"}
            onClick={() => onSelectView?.(activeView === "sfx" ? "mixer" : "sfx")}
            className={`flex items-center gap-1 px-2.5 py-1 rounded-full whitespace-nowrap transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.97] ${
              activeView === "sfx"
                ? "bg-sf-accent text-sf-accent-fg shadow-[0_2px_12px_rgb(var(--sf-accent-rgb)/0.28)]"
                : "text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-hover"
            }`}
            title={
              activeView === "sfx"
                ? "Voltar ao Mixer principal"
                : "Soundboard / SFX — Disparar efeitos sonoros"
            }
          >
            <AudioLines
              className={`w-3 h-3 shrink-0 ${
                activeView === "sfx" ? "text-sf-accent-fg" : "text-sf-accent"
              }`}
            />
            <span className="text-[10px] font-semibold tracking-wide">SFX</span>
            {sfxCount > 0 && (
              <span
                className={`px-1.5 py-[1px] rounded-full text-[9px] font-mono sf-tabular font-bold ${
                  activeView === "sfx"
                    ? "bg-sf-bg/25 text-sf-accent-fg"
                    : "bg-sf-accent/20 text-sf-accent"
                }`}
              >
                {sfxCount}
              </span>
            )}
          </button>
        </div>

        <button
          onClick={onOpenAppRouter}
          className="flex items-center gap-1.5 px-2.5 py-1.5 rounded-full bg-sf-secondary/10 hover:bg-sf-secondary/20 text-sf-text transition-[background-color,transform] duration-150 ease-sf-out active:scale-[0.96]"
          title="App Routing — Route Windows Apps to Input Channels"
        >
          <Layers className="w-3.5 h-3.5 text-sf-secondary shrink-0" />
          <span className="text-[10px] font-semibold tracking-wide">ROUTING</span>
        </button>

        <button
          onClick={onOpenQr}
          className="flex items-center gap-1.5 px-2.5 py-1.5 rounded-full bg-sf-glass hover:bg-sf-glass-hover text-sf-text transition-[background-color,transform] duration-150 ease-sf-out active:scale-[0.96]"
          title="Connect Android App"
        >
          <QrCode className="w-3.5 h-3.5 text-sf-secondary shrink-0" />
          <span className="text-[10px] font-semibold tracking-wide">ANDROID</span>
          {connectedClients > 0 && (
            <span className="px-1.5 py-[1px] rounded-full bg-sf-ok/20 text-sf-ok text-[9px] font-mono sf-tabular font-bold">
              {connectedClients}
            </span>
          )}
        </button>

        <button
          onClick={onOpenSettings}
          className="w-8 h-8 rounded-full bg-sf-glass hover:bg-sf-glass-hover text-sf-text-muted hover:text-sf-text flex items-center justify-center transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.94]"
          title="Settings"
        >
          <Settings className="w-4 h-4" />
        </button>
      </div>
    </header>
  );
};
