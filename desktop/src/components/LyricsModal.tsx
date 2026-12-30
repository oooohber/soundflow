import React, { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { invoke } from "@tauri-apps/api/core";
import {
  ArrowDownLeft,
  ChevronDown,
  ExternalLink,
  Languages,
  Maximize2,
  Minimize2,
  Music2,
  Pause,
  Pin,
  Play,
  RefreshCw,
  SkipBack,
  SkipForward,
  X,
} from "lucide-react";
import { LyricsPayload, MediaState } from "../types/mixer";
import { AlbumAmbientPalette, extractAlbumAmbient } from "../utils/albumAmbient";

interface LyricsModalProps {
  media: MediaState;
  mode?: "modal" | "window";
  alwaysOnTop?: boolean;
  onMediaAction: (action: "play_pause" | "next" | "previous") => void;
  onSeek: (positionMs: number) => void;
  onClose?: () => void;
  onPopOut?: () => void;
  onDock?: () => void;
  onToggleAlwaysOnTop?: () => void;
}

type DisplayMode = "dual" | "translation" | "original";
type FontScalePreset = "P" | "M" | "G";

const LANGUAGES: Array<{ code: string; short: string; label: string }> = [
  { code: "pt", short: "PT", label: "PT-BR" },
  { code: "en", short: "EN", label: "EN" },
  { code: "es", short: "ES", label: "ES" },
  { code: "fr", short: "FR", label: "FR" },
  { code: "de", short: "DE", label: "DE" },
  { code: "ja", short: "JA", label: "JA" },
];

const DISPLAY_MODES: Array<{ value: DisplayMode; label: string }> = [
  { value: "dual", label: "Ambos" },
  { value: "original", label: "Original" },
  { value: "translation", label: "Tradução" },
];

const FONT_SCALES: Array<{ key: FontScalePreset; factor: number }> = [
  { key: "P", factor: 0.85 },
  { key: "M", factor: 1.0 },
  { key: "G", factor: 1.15 },
];

const FONT_SCALE_STORAGE_KEY = "soundflow_lyrics_font_scale";

function parseFontScale(raw: string | null): FontScalePreset {
  if (raw === "P" || raw === "M" || raw === "G") return raw;
  const num = Number(raw);
  if (!Number.isNaN(num)) {
    if (num <= 0.92) return "P";
    if (num >= 1.08) return "G";
  }
  return "M";
}

function getScaleFactor(preset: FontScalePreset): number {
  return FONT_SCALES.find((s) => s.key === preset)?.factor ?? 1.0;
}

function fmtTime(ms: number): string {
  const totalSec = Math.max(0, Math.floor(ms / 1000));
  const m = Math.floor(totalSec / 60);
  const s = totalSec % 60;
  return `${m}:${s.toString().padStart(2, "0")}`;
}

function hexToRgba(hex: string | null | undefined, alpha: number): string | null {
  if (!hex) return null;
  const cleaned = hex.replace("#", "").trim();
  if (cleaned.length !== 6) return null;
  const r = parseInt(cleaned.slice(0, 2), 16);
  const g = parseInt(cleaned.slice(2, 4), 16);
  const b = parseInt(cleaned.slice(4, 6), 16);
  if ([r, g, b].some((n) => Number.isNaN(n))) return null;
  return `rgba(${r}, ${g}, ${b}, ${alpha})`;
}

function sourceBadgeStyle(label?: string): { text: string; bg: string; fg: string } {
  const l = (label ?? "").toLowerCase();
  if (l.includes("spotify")) {
    return { text: "SPOTIFY", bg: "rgba(29,185,84,0.16)", fg: "#1DB954" };
  }
  if (l.includes("yt") || l.includes("youtube")) {
    return { text: "YT MUSIC", bg: "rgba(255,77,106,0.16)", fg: "#FF4D6A" };
  }
  return {
    text: (label || "MEDIA").toUpperCase(),
    bg: "rgb(var(--sf-secondary-rgb) / 0.14)",
    fg: "var(--sf-secondary)",
  };
}

function optionsSummary(translateOn: boolean, lang: string, mode: DisplayMode): string {
  if (!translateOn || mode === "original") return "Original";
  const short = LANGUAGES.find((l) => l.code === lang)?.short ?? lang.toUpperCase();
  return mode === "translation" ? `${short} · Trad.` : `${short} · Ambos`;
}

interface AmbientLayer {
  id: number;
  gradient: string;
  halo: string;
}

function buildAmbientGradient(palette: AlbumAmbientPalette | null): { gradient: string; halo: string } {
  if (!palette) {
    return {
      gradient:
        "linear-gradient(180deg, rgb(var(--sf-accent-rgb) / 0.09) 0%, rgb(var(--sf-panel-rgb) / 0.38) 48%, var(--sf-bg) 100%)",
      halo: "radial-gradient(circle, rgb(var(--sf-accent-rgb) / 0.18) 0%, transparent 72%)",
    };
  }
  const haloTint = hexToRgba(palette.accentHex, 0.28) ?? palette.topRgba;
  return {
    gradient: `linear-gradient(180deg, ${palette.topRgba} 0%, ${palette.midRgba} 46%, var(--sf-bg) 100%)`,
    halo: `radial-gradient(circle, ${haloTint} 0%, ${palette.midRgba} 42%, transparent 74%)`,
  };
}

export const LyricsModal: React.FC<LyricsModalProps> = ({
  media,
  mode = "modal",
  alwaysOnTop = false,
  onMediaAction,
  onSeek,
  onClose,
  onPopOut,
  onDock,
  onToggleAlwaysOnTop,
}) => {
  const isWindow = mode === "window";

  // Persisted preferences (100% compatible with existing localStorage keys)
  const [translateOn, setTranslateOn] = useState<boolean>(() => {
    try {
      const saved = localStorage.getItem("soundflow_lyrics_translate");
      return saved !== "false";
    } catch {
      return true;
    }
  });
  const [targetLang, setTargetLang] = useState<string>(() => {
    try {
      return localStorage.getItem("soundflow_lyrics_lang") || "pt";
    } catch {
      return "pt";
    }
  });
  const [displayMode, setDisplayMode] = useState<DisplayMode>(() => {
    try {
      const saved = localStorage.getItem("soundflow_lyrics_display_mode");
      if (saved === "dual" || saved === "translation" || saved === "original") {
        return saved;
      }
    } catch {
      // ignore
    }
    return "dual";
  });
  const [fontScale, setFontScale] = useState<FontScalePreset>(() => {
    try {
      return parseFontScale(localStorage.getItem(FONT_SCALE_STORAGE_KEY));
    } catch {
      return "M";
    }
  });

  const [optionsOpen, setOptionsOpen] = useState(false);
  const [cleanMode, setCleanMode] = useState(false);
  const [lyrics, setLyrics] = useState<LyricsPayload | null>(null);
  const [loading, setLoading] = useState(false);
  const [refreshNonce, setRefreshNonce] = useState(0);
  const [nowMs, setNowMs] = useState<number>(() => Date.now());
  const [manualScrollPaused, setManualScrollPaused] = useState(false);

  // Scrubber drag preview
  const [isSeeking, setIsSeeking] = useState(false);
  const [seekPreviewMs, setSeekPreviewMs] = useState(0);

  // Dynamic album ambient crossfade layers
  const [ambient, setAmbient] = useState<AlbumAmbientPalette | null>(null);
  const [ambientLayers, setAmbientLayers] = useState<[AmbientLayer, AmbientLayer]>([
    { id: 0, ...buildAmbientGradient(null) },
    { id: 1, ...buildAmbientGradient(null) },
  ]);
  const [activeAmbientSlot, setActiveAmbientSlot] = useState<0 | 1>(0);
  const ambientSlotRef = useRef<0 | 1>(0);
  const ambientKeyRef = useRef<string>("__init__");

  const crossfadeAmbient = useCallback((palette: AlbumAmbientPalette | null) => {
    const nextSlot: 0 | 1 = ambientSlotRef.current === 0 ? 1 : 0;
    ambientSlotRef.current = nextSlot;
    const nextStyle = buildAmbientGradient(palette);
    setAmbientLayers((layers) => {
      const copy: [AmbientLayer, AmbientLayer] = [layers[0], layers[1]];
      copy[nextSlot] = { id: layers[nextSlot].id + 2, ...nextStyle };
      return copy;
    });
    setActiveAmbientSlot(nextSlot);
  }, []);

  const scrollContainerRef = useRef<HTMLDivElement | null>(null);
  const activeLineRef = useRef<HTMLDivElement | null>(null);
  const lastScrolledIdxRef = useRef<number>(-1);
  const lastScrollTopRef = useRef<number>(0);
  const programmaticScrollUntilRef = useRef<number>(0);
  const lastTrackKeyRef = useRef<string>("");

  // Persist settings
  useEffect(() => {
    try {
      localStorage.setItem("soundflow_lyrics_translate", String(translateOn));
      localStorage.setItem("soundflow_lyrics_lang", targetLang);
      localStorage.setItem("soundflow_lyrics_display_mode", displayMode);
      localStorage.setItem(FONT_SCALE_STORAGE_KEY, fontScale);
    } catch {
      // ignore
    }
  }, [translateOn, targetLang, displayMode, fontScale]);

  // Escape exits Clean Mode first, or closes modal
  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape") {
        if (cleanMode) {
          setCleanMode(false);
        } else if (!isWindow && onClose) {
          onClose();
        }
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [cleanMode, isWindow, onClose]);

  // Smooth 150ms local position ticker
  useEffect(() => {
    const id = window.setInterval(() => setNowMs(Date.now()), 150);
    return () => window.clearInterval(id);
  }, []);

  // Extract album ambient palette and crossfade background layers smoothly
  useEffect(() => {
    let cancelled = false;
    const key = media.thumbnail_b64 ?? "";
    if (!key) {
      if (ambientKeyRef.current !== "__none__") {
        ambientKeyRef.current = "__none__";
        setAmbient(null);
        crossfadeAmbient(null);
      }
      return;
    }

    extractAlbumAmbient(key).then((palette) => {
      if (cancelled) return;
      const sig = palette ? palette.topRgba : "__fallback__";
      if (ambientKeyRef.current === sig) return;
      ambientKeyRef.current = sig;
      setAmbient(palette);
      crossfadeAmbient(palette);
    });

    return () => {
      cancelled = true;
    };
  }, [media.thumbnail_b64, crossfadeAmbient]);

  // Fetch lyrics when track or translation setting changes
  useEffect(() => {
    if (!media.title.trim()) {
      setLyrics(null);
      setManualScrollPaused(false);
      return;
    }
    let cancelled = false;
    setLoading(true);
    invoke<LyricsPayload>("get_lyrics", {
      title: media.title,
      artist: media.artist,
      album: media.album || null,
      durationMs: media.duration_ms && media.duration_ms > 0 ? media.duration_ms : null,
      targetLang: translateOn ? targetLang : null,
    })
      .then((res) => {
        if (!cancelled) {
          setLyrics(res);
          lastScrolledIdxRef.current = -1;
          if (res.track_key && res.track_key !== lastTrackKeyRef.current) {
            lastTrackKeyRef.current = res.track_key;
            setManualScrollPaused(false);
          }
        }
      })
      .catch(() => {
        if (!cancelled) {
          setLyrics({
            track_key: "",
            title: media.title,
            artist: media.artist,
            synced: false,
            instrumental: false,
            provider: "",
            target_lang: translateOn ? targetLang : null,
            lines: [],
            error: "Erro ao buscar letra.",
          });
        }
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });

    return () => {
      cancelled = true;
    };
  }, [
    media.title,
    media.artist,
    media.album,
    media.duration_ms,
    translateOn,
    targetLang,
    refreshNonce,
  ]);

  const livePosMs = useMemo(() => {
    const base = media.position_ms ?? 0;
    const updated = media.position_updated_at_ms ?? nowMs;
    const interp = media.is_playing ? base + Math.max(0, nowMs - updated) : base;
    if (media.duration_ms && media.duration_ms > 0) {
      return Math.min(media.duration_ms, Math.max(0, interp));
    }
    return Math.max(0, interp);
  }, [media.position_ms, media.position_updated_at_ms, media.is_playing, media.duration_ms, nowMs]);

  const displayedPosMs = isSeeking ? seekPreviewMs : livePosMs;

  const activeIdx = useMemo(() => {
    if (!lyrics || !lyrics.synced || lyrics.lines.length === 0) return -1;
    let found = -1;
    for (let i = 0; i < lyrics.lines.length; i++) {
      const t = lyrics.lines[i].time_ms;
      if (t !== null && t <= livePosMs + 180) {
        found = i;
      } else if (t !== null && t > livePosMs + 180) {
        break;
      }
    }
    return found;
  }, [lyrics, livePosMs]);

  const scrollToActiveLine = useCallback((behavior: ScrollBehavior = "smooth") => {
    if (!activeLineRef.current) return;
    programmaticScrollUntilRef.current = Date.now() + 750;
    activeLineRef.current.scrollIntoView({ behavior, block: "center" });
  }, []);

  // Auto-scroll when active line advances (unless paused by manual scroll)
  useEffect(() => {
    if (manualScrollPaused || activeIdx < 0) return;
    if (activeIdx !== lastScrolledIdxRef.current) {
      lastScrolledIdxRef.current = activeIdx;
      scrollToActiveLine("smooth");
    }
  }, [activeIdx, manualScrollPaused, scrollToActiveLine]);

  // Also re-center smoothly when toggling clean mode
  useEffect(() => {
    if (manualScrollPaused || activeIdx < 0) return;
    const t = window.setTimeout(() => scrollToActiveLine("smooth"), 220);
    return () => window.clearTimeout(t);
  }, [cleanMode, activeIdx, manualScrollPaused, scrollToActiveLine]);

  const handleManualPauseTrigger = useCallback(() => {
    if (lyrics?.synced) {
      setManualScrollPaused(true);
    }
  }, [lyrics?.synced]);

  const handleContainerScroll = useCallback(
    (e: React.UIEvent<HTMLDivElement>) => {
      const top = e.currentTarget.scrollTop;
      const delta = Math.abs(top - lastScrollTopRef.current);
      lastScrollTopRef.current = top;
      if (Date.now() > programmaticScrollUntilRef.current && delta > 4 && lyrics?.synced) {
        setManualScrollPaused(true);
      }
    },
    [lyrics?.synced]
  );

  const handleResync = useCallback(
    (e: React.MouseEvent) => {
      e.stopPropagation();
      setManualScrollPaused(false);
      lastScrolledIdxRef.current = activeIdx;
      scrollToActiveLine("smooth");
    },
    [activeIdx, scrollToActiveLine]
  );

  const handleSelectLanguage = useCallback(
    (code: string | null) => {
      if (code === null) {
        setTranslateOn(false);
        setDisplayMode("original");
      } else {
        setTranslateOn(true);
        setTargetLang(code);
        setDisplayMode((prev) => (prev === "original" ? "dual" : prev));
      }
    },
    []
  );

  const handleSelectDisplayMode = useCallback(
    (nextMode: DisplayMode) => {
      setDisplayMode(nextMode);
      if ((nextMode === "dual" || nextMode === "translation") && !translateOn) {
        setTranslateOn(true);
      }
    },
    [translateOn]
  );

  const badge = sourceBadgeStyle(media.source_label);
  const scaleFactor = getScaleFactor(fontScale);
  const durationMs = media.duration_ms ?? 0;
  const progressPct =
    durationMs > 0 ? Math.max(0, Math.min(100, (displayedPosMs / durationMs) * 100)) : 0;

  const activeAccentCss = ambient?.accentHex ?? "var(--sf-accent)";
  const playPillBg =
    hexToRgba(ambient?.accentHex, 0.24) ?? "rgb(var(--sf-accent-rgb) / 0.24)";
  const activeChipBg =
    hexToRgba(ambient?.accentHex, 0.22) ?? "rgb(var(--sf-accent-rgb) / 0.22)";

  const translationUnavailable =
    translateOn &&
    !loading &&
    lyrics !== null &&
    lyrics.lines.length > 0 &&
    lyrics.lines.every((l) => !l.translation?.trim());

  const seekFromClientX = useCallback(
    (el: HTMLDivElement, clientX: number): number => {
      const rect = el.getBoundingClientRect();
      const pct = Math.max(0, Math.min(1, (clientX - rect.left) / Math.max(1, rect.width)));
      return Math.round(pct * durationMs);
    },
    [durationMs]
  );

  const renderScrubber = () => {
    if (durationMs <= 0) return null;
    return (
      <div className="w-full space-y-1.5" onClick={(e) => e.stopPropagation()}>
        <div
          role="slider"
          aria-label="Posição da reprodução"
          aria-valuemin={0}
          aria-valuemax={durationMs}
          aria-valuenow={displayedPosMs}
          tabIndex={0}
          onPointerDown={(e) => {
            e.currentTarget.setPointerCapture(e.pointerId);
            setIsSeeking(true);
            setSeekPreviewMs(seekFromClientX(e.currentTarget, e.clientX));
          }}
          onPointerMove={(e) => {
            if (!isSeeking) return;
            setSeekPreviewMs(seekFromClientX(e.currentTarget, e.clientX));
          }}
          onPointerUp={(e) => {
            if (!isSeeking) return;
            const target = seekFromClientX(e.currentTarget, e.clientX);
            setIsSeeking(false);
            onSeek(target);
          }}
          onPointerCancel={() => setIsSeeking(false)}
          onKeyDown={(e) => {
            if (e.key === "ArrowLeft") {
              e.preventDefault();
              onSeek(Math.max(0, livePosMs - 5000));
            } else if (e.key === "ArrowRight") {
              e.preventDefault();
              onSeek(Math.min(durationMs, livePosMs + 5000));
            }
          }}
          className="relative h-4 flex items-center cursor-pointer group touch-none focus:outline-none"
        >
          <div className="w-full h-1 rounded-full bg-white/[0.14] overflow-hidden">
            <div
              className="h-full rounded-full"
              style={{
                width: `${progressPct}%`,
                backgroundColor: activeAccentCss,
                transition: isSeeking ? "none" : "width 140ms linear",
              }}
            />
          </div>
          <div
            className="w-2.5 h-2.5 rounded-full bg-white shadow-md absolute -ml-[5px] opacity-0 group-hover:opacity-100 transition-opacity duration-150"
            style={{
              left: `${progressPct}%`,
              opacity: isSeeking ? 1 : undefined,
            }}
          />
        </div>
        <div className="flex items-center justify-between text-[10px] font-mono sf-tabular text-sf-text-muted/85">
          <span>{fmtTime(displayedPosMs)}</span>
          <span>{fmtTime(durationMs)}</span>
        </div>
      </div>
    );
  };

  const renderTransport = (size: "lg" | "sm") => {
    const playDim = size === "lg" ? "w-12 h-12" : "w-11 h-11";
    const skipDim = size === "lg" ? "w-9 h-9" : "w-8 h-8";
    const iconDim = size === "lg" ? "w-5 h-5" : "w-4 h-4";
    return (
      <div
        className="flex items-center justify-center gap-4"
        onClick={(e) => e.stopPropagation()}
      >
        <button
          type="button"
          onClick={() => onMediaAction("previous")}
          className={`${skipDim} rounded-full flex items-center justify-center text-sf-text/85 hover:text-sf-text hover:bg-sf-glass-hover active:scale-[0.94] transition-[transform,background-color,color] duration-150 ease-sf-out`}
          title="Anterior"
        >
          <SkipBack className="w-4 h-4" />
        </button>
        <button
          type="button"
          onClick={() => onMediaAction("play_pause")}
          style={{ backgroundColor: playPillBg, color: activeAccentCss }}
          className={`${playDim} rounded-full flex items-center justify-center hover:brightness-110 active:scale-[0.94] transition-[transform,filter] duration-150 ease-sf-out`}
          title={media.is_playing ? "Pausar" : "Reproduzir"}
        >
          {media.is_playing ? (
            <Pause className={iconDim} fill="currentColor" />
          ) : (
            <Play className={`${iconDim} ml-0.5`} fill="currentColor" />
          )}
        </button>
        <button
          type="button"
          onClick={() => onMediaAction("next")}
          className={`${skipDim} rounded-full flex items-center justify-center text-sf-text/85 hover:text-sf-text hover:bg-sf-glass-hover active:scale-[0.94] transition-[transform,background-color,color] duration-150 ease-sf-out`}
          title="Próxima"
        >
          <SkipForward className="w-4 h-4" />
        </button>
      </div>
    );
  };

  const renderOptionsTrigger = () => (
    <button
      type="button"
      onClick={(e) => {
        e.stopPropagation();
        setOptionsOpen((v) => !v);
      }}
      style={optionsOpen ? { backgroundColor: activeChipBg } : undefined}
      className={`px-2.5 py-1.5 rounded-full flex items-center gap-1.5 text-[11px] font-medium active:scale-[0.96] transition-[transform,background-color,color] duration-150 ease-sf-out ${
        optionsOpen
          ? "text-sf-text"
          : "bg-sf-glass text-sf-text/85 hover:bg-sf-glass-hover hover:text-sf-text"
      }`}
      title="Opções de idioma, exibição e tamanho"
    >
      <Languages
        className="w-3.5 h-3.5"
        style={{ color: optionsOpen ? activeAccentCss : undefined }}
      />
      <span>{optionsSummary(translateOn, targetLang, displayMode)}</span>
      <ChevronDown
        className={`w-3 h-3 text-sf-text-muted transition-transform duration-200 ease-sf-out ${
          optionsOpen ? "rotate-180" : ""
        }`}
      />
    </button>
  );

  const renderOptionsDrawerContent = (compact: boolean) => (
    <div
      className={`rounded-2xl bg-[#080a0d]/45 backdrop-blur-md ${
        compact ? "p-3 space-y-3" : "p-3.5 space-y-3"
      }`}
      style={{ boxShadow: "inset 0 0 0 1px var(--sf-rim)" }}
      onClick={(e) => e.stopPropagation()}
    >
      <div className="space-y-1.5">
        <div className="text-[10px] font-semibold tracking-wider uppercase text-sf-text-muted">
          Idioma
        </div>
        <div className="flex flex-wrap gap-1.5">
          {LANGUAGES.map((l) => {
            const active = translateOn && targetLang === l.code;
            return (
              <button
                key={l.code}
                type="button"
                onClick={() => handleSelectLanguage(l.code)}
                style={active ? { backgroundColor: activeChipBg } : undefined}
                className={`px-2.5 py-1 rounded-full text-[10.5px] font-medium active:scale-[0.96] transition-[transform,background-color,color] duration-150 ease-sf-out ${
                  active
                    ? "text-sf-text font-semibold"
                    : "bg-sf-glass text-sf-text-muted hover:bg-sf-glass-hover hover:text-sf-text"
                }`}
              >
                {l.label}
              </button>
            );
          })}
          <button
            type="button"
            onClick={() => handleSelectLanguage(null)}
            style={!translateOn ? { backgroundColor: activeChipBg } : undefined}
            className={`px-2.5 py-1 rounded-full text-[10.5px] font-medium active:scale-[0.96] transition-[transform,background-color,color] duration-150 ease-sf-out ${
              !translateOn
                ? "text-sf-text font-semibold"
                : "bg-sf-glass text-sf-text-muted hover:bg-sf-glass-hover hover:text-sf-text"
            }`}
          >
            OFF
          </button>
        </div>
      </div>

      <div className="space-y-1.5">
        <div className="text-[10px] font-semibold tracking-wider uppercase text-sf-text-muted">
          Exibição
        </div>
        <div className="flex flex-wrap gap-1.5">
          {DISPLAY_MODES.map((m) => {
            const active = displayMode === m.value;
            return (
              <button
                key={m.value}
                type="button"
                onClick={() => handleSelectDisplayMode(m.value)}
                style={active ? { backgroundColor: activeChipBg } : undefined}
                className={`px-2.5 py-1 rounded-full text-[10.5px] font-medium active:scale-[0.96] transition-[transform,background-color,color] duration-150 ease-sf-out ${
                  active
                    ? "text-sf-text font-semibold"
                    : "bg-sf-glass text-sf-text-muted hover:bg-sf-glass-hover hover:text-sf-text"
                }`}
              >
                {m.label}
              </button>
            );
          })}
        </div>
        {translationUnavailable && (
          <p className="text-[10px] text-sf-text-dim leading-snug pt-0.5">
            Tradução indisponível ou faixa já está nesse idioma.
          </p>
        )}
      </div>

      <div className="space-y-1.5">
        <div className="text-[10px] font-semibold tracking-wider uppercase text-sf-text-muted">
          Tamanho
        </div>
        <div className="flex gap-1.5">
          {FONT_SCALES.map((s) => {
            const active = fontScale === s.key;
            return (
              <button
                key={s.key}
                type="button"
                onClick={() => setFontScale(s.key)}
                style={active ? { backgroundColor: activeChipBg } : undefined}
                className={`px-3 py-1 rounded-full text-[10.5px] font-medium active:scale-[0.96] transition-[transform,background-color,color] duration-150 ease-sf-out ${
                  active
                    ? "text-sf-text font-semibold"
                    : "bg-sf-glass text-sf-text-muted hover:bg-sf-glass-hover hover:text-sf-text"
                }`}
              >
                {s.key}
              </button>
            );
          })}
        </div>
      </div>
    </div>
  );

  const activeLayer = ambientLayers[activeAmbientSlot];

  const lyricsBody = (
    <div
      ref={scrollContainerRef}
      onWheel={handleManualPauseTrigger}
      onTouchMove={handleManualPauseTrigger}
      onScroll={handleContainerScroll}
      onClick={() => setCleanMode((v) => !v)}
      title={cleanMode ? "Clique para mostrar controles" : "Clique em um espaço vazio para modo limpo"}
      className={`relative flex-1 min-h-0 overflow-y-auto sf-lyrics-mask sf-no-scrollbar select-none ${
        cleanMode ? "px-8 sm:px-14" : "px-5 sm:px-8 md:px-10"
      }`}
      style={{
        transition: "padding 260ms var(--sf-ease-out)",
      }}
    >
      {loading ? (
        <div className="h-full flex flex-col justify-center max-w-2xl mx-auto gap-6 py-12">
          {[0.78, 0.56, 0.86, 0.62, 0.48].map((w, i) => (
            <div key={i} className="space-y-2.5">
              <div
                className="h-5 rounded-md bg-white/15 animate-pulse"
                style={{ width: `${w * 100}%`, animationDelay: `${i * 90}ms` }}
              />
              <div
                className="h-3 rounded-md bg-white/10 animate-pulse"
                style={{ width: `${Math.max(30, w * 65)}%`, animationDelay: `${i * 90 + 60}ms` }}
              />
            </div>
          ))}
        </div>
      ) : !media.title.trim() ? (
        <div className="h-full flex flex-col items-center justify-center gap-3 text-center px-6">
          <div className="w-16 h-16 rounded-full bg-sf-glass flex items-center justify-center">
            <Music2 className="w-7 h-7 text-sf-text-muted/70" />
          </div>
          <div className="text-base font-semibold text-sf-text">Nenhuma música tocando</div>
          <div className="text-xs text-sf-text-muted max-w-xs">
            Reproduza uma faixa no Spotify ou YouTube Music para acompanhar a letra sincronizada.
          </div>
        </div>
      ) : lyrics?.instrumental ? (
        <div className="h-full flex flex-col items-center justify-center gap-4">
          <div className="flex items-end gap-1.5 h-8">
            {[0.45, 0.88, 0.6, 0.96].map((h, i) => (
              <div
                key={i}
                className="w-1.5 rounded-full motion-safe:animate-pulse"
                style={{
                  height: `${Math.round(h * 100)}%`,
                  backgroundColor: activeAccentCss,
                  animationDelay: `${i * 140}ms`,
                }}
              />
            ))}
          </div>
          <span className="text-base font-semibold text-sf-text">Faixa instrumental</span>
        </div>
      ) : lyrics?.error || !lyrics || lyrics.lines.length === 0 ? (
        <div className="h-full flex flex-col items-center justify-center gap-4 text-center px-6">
          <span className="text-sm text-sf-text-muted max-w-sm">
            {lyrics?.error || "Letra não encontrada para esta faixa."}
          </span>
          <button
            type="button"
            onClick={(e) => {
              e.stopPropagation();
              setRefreshNonce((n) => n + 1);
            }}
            style={{ backgroundColor: activeChipBg }}
            className="px-4 py-2 rounded-full text-xs font-semibold text-sf-text flex items-center gap-1.5 hover:brightness-110 active:scale-[0.96] transition-[transform,filter] duration-150 ease-sf-out"
          >
            <RefreshCw className="w-3.5 h-3.5" style={{ color: activeAccentCss }} />
            Tentar novamente
          </button>
        </div>
      ) : (
        <div
          className={`mx-auto py-[26vh] ${
            cleanMode ? "max-w-3xl space-y-6" : "max-w-2xl space-y-5"
          }`}
          style={{ transition: "max-width 260ms var(--sf-ease-out)" }}
        >
          {lyrics.lines.map((line, idx) => {
            const isActive = lyrics.synced && idx === activeIdx;
            const isPast = lyrics.synced && activeIdx >= 0 && idx < activeIdx;
            const distAhead = lyrics.synced && activeIdx >= 0 ? idx - activeIdx : -1;
            const canSeek = line.time_ms !== null;

            const hasTranslation = translateOn && Boolean(line.translation?.trim());
            let primaryText = line.text;
            let secondaryText: string | null = null;
            let secondaryIsTranslation = true;

            if (displayMode === "translation" && hasTranslation) {
              primaryText = line.translation ?? line.text;
              secondaryText = line.text || null;
              secondaryIsTranslation = false;
            } else if (displayMode === "dual" && hasTranslation) {
              primaryText = line.text;
              secondaryText = line.translation ?? null;
              secondaryIsTranslation = true;
            }

            const basePrimaryPx = isActive
              ? (cleanMode ? 28 : isWindow ? 23 : 24) * scaleFactor
              : (cleanMode ? 22 : isWindow ? 18 : 19) * scaleFactor;
            const baseSecondaryPx = Math.max(
              11.5,
              basePrimaryPx * (secondaryIsTranslation ? 0.68 : 0.6)
            );

            const inactiveOpacity = !lyrics.synced
              ? "opacity-90"
              : isPast
                ? "opacity-35 hover:opacity-70"
                : distAhead >= 1 && distAhead <= 2
                  ? "opacity-60 hover:opacity-85"
                  : "opacity-45 hover:opacity-70";

            return (
              <div
                key={`${idx}-${line.time_ms ?? "p"}`}
                ref={isActive ? activeLineRef : null}
                onClick={(e) => {
                  e.stopPropagation();
                  if (canSeek && line.time_ms !== null) {
                    setManualScrollPaused(false);
                    onSeek(line.time_ms);
                  }
                }}
                style={{
                  transition: "transform 400ms var(--sf-ease-in-out), opacity 400ms var(--sf-ease-in-out)",
                }}
                className={`relative pl-4 py-1 origin-left ${
                  canSeek ? "cursor-pointer active:scale-[0.99]" : ""
                } ${isActive ? "opacity-100 scale-[1.02]" : inactiveOpacity}`}
              >
                {/* Active left accent bar */}
                <span
                  aria-hidden="true"
                  style={{
                    backgroundColor: activeAccentCss,
                    opacity: isActive ? 1 : 0,
                    transform: isActive ? "scaleY(1)" : "scaleY(0.4)",
                    transition:
                      "opacity 380ms var(--sf-ease-in-out), transform 380ms var(--sf-ease-in-out)",
                  }}
                  className="absolute left-0 top-1.5 bottom-1.5 w-[3px] rounded-full"
                />

                <div
                  style={{
                    fontSize: `${basePrimaryPx.toFixed(1)}px`,
                    lineHeight: 1.32,
                    transition: "font-size 180ms var(--sf-ease-out)",
                  }}
                  className={`tracking-[-0.015em] ${
                    isActive
                      ? "font-bold text-sf-text"
                      : "font-semibold text-sf-text/90"
                  }`}
                >
                  {primaryText || "\u00A0"}
                </div>

                {secondaryText && (
                  <div
                    style={{
                      fontSize: `${baseSecondaryPx.toFixed(1)}px`,
                      lineHeight: 1.4,
                      transition: "font-size 180ms var(--sf-ease-out)",
                    }}
                    className={`mt-1 ${
                      isActive
                        ? secondaryIsTranslation
                          ? "font-normal text-sf-text-muted/85"
                          : "font-normal text-sf-text-muted/65"
                        : "font-normal text-sf-text-muted/65"
                    }`}
                  >
                    {secondaryText}
                  </div>
                )}
              </div>
            );
          })}
        </div>
      )}
    </div>
  );

  const content = (
    <div
      className={
        isWindow
          ? "relative h-screen w-screen bg-sf-bg text-sf-text overflow-hidden flex flex-col"
          : "relative w-full max-w-5xl h-[86vh] bg-sf-bg text-sf-text rounded-3xl overflow-hidden flex flex-col sf-fluid-panel"
      }
      style={
        isWindow
          ? undefined
          : {
              boxShadow: "inset 0 0 0 1px var(--sf-rim), 0 32px 90px rgba(0, 0, 0, 0.72)",
            }
      }
    >
      {/* Dynamic Album-Art Ambient Crossfade Layers */}
      {ambientLayers.map((layer, idx) => (
        <div
          key={idx}
          aria-hidden="true"
          className="pointer-events-none absolute inset-0"
          style={{
            background: layer.gradient,
            opacity: activeAmbientSlot === idx ? 1 : 0,
            transition:
              "background 480ms var(--sf-ease-in-out), opacity 480ms var(--sf-ease-in-out)",
          }}
        />
      ))}

      {/* Whisper-subtle floating Clean Mode exit button */}
      {cleanMode && (
        <button
          type="button"
          onClick={() => setCleanMode(false)}
          className="absolute top-3 right-3 z-30 w-8 h-8 rounded-full flex items-center justify-center bg-black/25 backdrop-blur-md text-sf-text/60 hover:text-sf-text hover:bg-sf-glass-hover opacity-45 hover:opacity-100 active:scale-[0.94] transition-[opacity,transform,background-color,color] duration-[180ms] ease-sf-out"
          title="Sair do modo limpo (Esc)"
        >
          <Minimize2 className="w-3.5 h-3.5" />
        </button>
      )}

      {/* Discreet Borderless Top Chrome */}
      <header
        className={`relative z-20 shrink-0 flex items-center justify-between gap-3 px-4 sm:px-5 overflow-hidden ${
          cleanMode ? "opacity-0 pointer-events-none -translate-y-2 h-0 py-0" : "opacity-100 h-12 py-2"
        }`}
        style={{
          transition:
            "opacity 240ms var(--sf-ease-out), transform 240ms var(--sf-ease-out), height 240ms var(--sf-ease-out)",
        }}
      >
        <div className="flex items-center gap-2 min-w-0">
          <span
            className="px-2 py-0.5 rounded-full text-[9px] font-semibold tracking-wider shrink-0"
            style={{ backgroundColor: badge.bg, color: badge.fg }}
          >
            {badge.text}
          </span>
          {lyrics?.synced && (
            <span
              className="inline-flex items-center gap-1.5 px-2 py-0.5 rounded-full text-[9px] font-semibold tracking-wider shrink-0 bg-sf-glass"
              style={{ color: activeAccentCss }}
            >
              <span
                className="w-1.5 h-1.5 rounded-full"
                style={{ backgroundColor: activeAccentCss }}
              />
              SYNCED
            </span>
          )}
          {lyrics?.provider && (
            <span className="hidden sm:inline text-[10px] text-sf-text-dim truncate">
              {lyrics.provider}
            </span>
          )}
        </div>

        <div className="flex items-center gap-1 shrink-0">
          <button
            type="button"
            onClick={() => setCleanMode((v) => !v)}
            className="w-8 h-8 rounded-full flex items-center justify-center text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-hover active:scale-[0.94] transition-[transform,background-color,color] duration-150 ease-sf-out"
            title="Modo limpo / tela cheia"
          >
            {cleanMode ? <Minimize2 className="w-3.5 h-3.5" /> : <Maximize2 className="w-3.5 h-3.5" />}
          </button>

          <button
            type="button"
            onClick={() => setRefreshNonce((n) => n + 1)}
            className="w-8 h-8 rounded-full flex items-center justify-center text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-hover active:scale-[0.94] transition-[transform,background-color,color] duration-150 ease-sf-out"
            title="Recarregar letra"
          >
            <RefreshCw className={`w-3.5 h-3.5 ${loading ? "animate-spin" : ""}`} />
          </button>

          {isWindow ? (
            <>
              {onToggleAlwaysOnTop && (
                <button
                  type="button"
                  onClick={onToggleAlwaysOnTop}
                  style={alwaysOnTop ? { backgroundColor: activeChipBg, color: activeAccentCss } : undefined}
                  className={`w-8 h-8 rounded-full flex items-center justify-center active:scale-[0.94] transition-[transform,background-color,color] duration-150 ease-sf-out ${
                    alwaysOnTop
                      ? ""
                      : "text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-hover"
                  }`}
                  title={alwaysOnTop ? "Desafixar do topo" : "Manter sempre no topo"}
                >
                  <Pin className="w-3.5 h-3.5" />
                </button>
              )}
              {onDock && (
                <button
                  type="button"
                  onClick={onDock}
                  className="w-8 h-8 rounded-full flex items-center justify-center text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-hover active:scale-[0.94] transition-[transform,background-color,color] duration-150 ease-sf-out"
                  title="Voltar para dentro do mixer"
                >
                  <ArrowDownLeft className="w-3.5 h-3.5" />
                </button>
              )}
            </>
          ) : (
            <>
              {onPopOut && (
                <button
                  type="button"
                  onClick={onPopOut}
                  className="w-8 h-8 rounded-full flex items-center justify-center text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-hover active:scale-[0.94] transition-[transform,background-color,color] duration-150 ease-sf-out"
                  title="Abrir letra em janela separada"
                >
                  <ExternalLink className="w-3.5 h-3.5" />
                </button>
              )}
              {onClose && (
                <button
                  type="button"
                  onClick={onClose}
                  className="w-8 h-8 rounded-full flex items-center justify-center text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-hover active:scale-[0.94] transition-[transform,background-color,color] duration-150 ease-sf-out"
                  title="Fechar (Esc)"
                >
                  <X className="w-4 h-4" />
                </button>
              )}
            </>
          )}
        </div>
      </header>

      {/* Main Responsive Stage */}
      <div className="relative z-10 flex-1 min-h-0 flex flex-col md:flex-row">
        {/* NARROW VIEWPORT: Compact Track Header */}
        <div
          className={`md:hidden shrink-0 px-4 overflow-hidden ${
            cleanMode
              ? "opacity-0 pointer-events-none max-h-0 py-0"
              : "opacity-100 max-h-24 pb-2.5 pt-1"
          }`}
          style={{
            transition:
              "opacity 240ms var(--sf-ease-out), max-height 260ms var(--sf-ease-out), padding 240ms var(--sf-ease-out)",
          }}
        >
          <div className="flex items-center gap-3">
            {media.thumbnail_b64 ? (
              <img
                src={media.thumbnail_b64}
                alt=""
                className="w-12 h-12 rounded-xl object-cover shrink-0 shadow-lg"
              />
            ) : (
              <div className="w-12 h-12 rounded-xl bg-sf-glass flex items-center justify-center shrink-0">
                <Music2 className="w-5 h-5 text-sf-text-dim" />
              </div>
            )}
            <div className="min-w-0 flex-1">
              <div className="text-sm font-semibold text-sf-text truncate">
                {media.title || "Nada tocando"}
              </div>
              <div className="text-xs text-sf-text-muted truncate mt-0.5">
                {media.artist || "Abra Spotify ou YouTube Music"}
              </div>
            </div>
          </div>
        </div>

        {/* WIDE VIEWPORT: Immersive Stage Split (Left Hero Art + Controls + Collapsible Drawer) */}
        <aside
          className={`hidden md:flex flex-col shrink-0 overflow-hidden ${
            cleanMode
              ? "opacity-0 pointer-events-none w-0 -translate-x-4"
              : "opacity-100 w-[280px] lg:w-[310px] translate-x-0"
          }`}
          style={{
            transition:
              "opacity 260ms var(--sf-ease-out), width 300ms var(--sf-ease-out), transform 280ms var(--sf-ease-out)",
          }}
        >
          <div className="w-[280px] lg:w-[310px] flex-1 min-h-0 overflow-y-auto sf-no-scrollbar px-6 py-4 flex flex-col justify-center items-center">
            {/* Hero Album Art with living ambient radial halo */}
            <div className="relative flex items-center justify-center mb-5">
              <div
                aria-hidden="true"
                className="pointer-events-none absolute -inset-8 rounded-full blur-2xl opacity-75"
                style={{
                  background: activeLayer.halo,
                  transition: "background 480ms var(--sf-ease-in-out)",
                }}
              />
              {media.thumbnail_b64 ? (
                <img
                  src={media.thumbnail_b64}
                  alt=""
                  className="relative w-44 h-44 lg:w-52 lg:h-52 rounded-2xl object-cover shadow-2xl"
                  style={{ boxShadow: "0 20px 44px rgba(0,0,0,0.48)" }}
                />
              ) : (
                <div className="relative w-44 h-44 lg:w-52 lg:h-52 rounded-2xl bg-sf-glass flex items-center justify-center shadow-2xl">
                  <Music2 className="w-14 h-14 text-sf-text-dim/60" />
                </div>
              )}
            </div>

            {/* Track Title & Artist */}
            <div className="w-full text-center space-y-1 mb-4">
              <h2 className="text-lg font-semibold text-sf-text leading-snug line-clamp-2">
                {media.title || "Nada tocando"}
              </h2>
              <p className="text-xs text-sf-text-muted truncate">
                {media.artist || "Aguardando reprodução"}
              </p>
            </div>

            {/* Scrubber */}
            <div className="w-full mb-4">{renderScrubber()}</div>

            {/* Transport */}
            <div className="w-full mb-5">{renderTransport("lg")}</div>

            {/* Utility Row: Options Toggle */}
            <div className="w-full flex items-center justify-center">
              {renderOptionsTrigger()}
            </div>

            {/* Smooth Collapsible Opções Drawer */}
            <div
              className="w-full grid"
              style={{
                gridTemplateRows: optionsOpen ? "1fr" : "0fr",
                opacity: optionsOpen ? 1 : 0,
                marginTop: optionsOpen ? "10px" : "0px",
                transition:
                  "grid-template-rows 220ms var(--sf-ease-out), opacity 180ms var(--sf-ease-out), margin-top 220ms var(--sf-ease-out)",
              }}
            >
              <div className="overflow-hidden">{renderOptionsDrawerContent(true)}</div>
            </div>
          </div>
        </aside>

        {/* Right / Main Lyrics Stream + Floating Resync Pill */}
        <div className="relative flex-1 min-w-0 min-h-0 flex flex-col">
          {lyricsBody}

          {/* Floating "Sincronizar" Pill when manual scroll pauses auto-follow */}
          <div
            className={`absolute bottom-5 left-1/2 -translate-x-1/2 z-20 ${
              manualScrollPaused && lyrics?.synced && activeIdx >= 0
                ? "opacity-100 translate-y-0 pointer-events-auto"
                : "opacity-0 translate-y-2 pointer-events-none"
            }`}
            style={{
              transition:
                "opacity 200ms var(--sf-ease-out), transform 200ms var(--sf-ease-out)",
            }}
          >
            <button
              type="button"
              onClick={handleResync}
              className="px-4 py-2 rounded-full bg-sf-elevated/90 backdrop-blur-lg text-xs font-semibold text-sf-text flex items-center gap-2 shadow-xl hover:brightness-110 active:scale-[0.96] transition-[transform,filter] duration-150 ease-sf-out"
              style={{ boxShadow: "inset 0 0 0 1px var(--sf-rim), 0 10px 28px rgba(0,0,0,0.45)" }}
            >
              <RefreshCw className="w-3.5 h-3.5" style={{ color: activeAccentCss }} />
              Sincronizar
            </button>
          </div>
        </div>
      </div>

      {/* NARROW VIEWPORT: Collapsible Options Tray + Floating Bottom Dock */}
      <div
        className={`md:hidden relative z-20 shrink-0 overflow-hidden ${
          cleanMode ? "opacity-0 pointer-events-none max-h-0" : "opacity-100 max-h-[380px]"
        }`}
        style={{
          transition:
            "opacity 240ms var(--sf-ease-out), max-height 260ms var(--sf-ease-out)",
        }}
      >
        <div
          className="grid px-3"
          style={{
            gridTemplateRows: optionsOpen ? "1fr" : "0fr",
            opacity: optionsOpen ? 1 : 0,
            paddingBottom: optionsOpen ? "8px" : "0px",
            transition:
              "grid-template-rows 220ms var(--sf-ease-out), opacity 180ms var(--sf-ease-out), padding-bottom 220ms var(--sf-ease-out)",
          }}
        >
          <div className="overflow-hidden">{renderOptionsDrawerContent(false)}</div>
        </div>

        <div
          className="bg-[#0a0c10]/70 backdrop-blur-xl px-4 py-3 space-y-2"
          style={{ boxShadow: "inset 0 1px 0 var(--sf-rim)" }}
        >
          {renderScrubber()}
          <div className="flex items-center justify-between gap-2">
            <div className="flex-1 flex justify-start">{renderOptionsTrigger()}</div>
            <div className="shrink-0">{renderTransport("sm")}</div>
            <div className="flex-1" />
          </div>
        </div>
      </div>
    </div>
  );

  if (isWindow) {
    return content;
  }

  return (
    <div className="fixed inset-0 bg-black/75 backdrop-blur-md z-50 flex items-center justify-center p-3 sm:p-5">
      {content}
    </div>
  );
};
