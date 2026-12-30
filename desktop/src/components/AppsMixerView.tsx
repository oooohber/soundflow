import React, { useEffect, useMemo, useRef, useState } from "react";
import {
  ArrowLeft,
  ExternalLink,
  Loader2,
  Plus,
  RefreshCw,
  Search,
  Volume2,
  VolumeX,
} from "lucide-react";
import {
  AppMixEntry,
  AudioAppInfo,
  AudioDeviceInfo,
  BusConfig,
  ChannelStripConfig,
  ColumnDensity,
  CornerStyle,
  HwOutputConfig,
  LassoRule,
} from "../types/mixer";
import { formatDb } from "../utils/dspMath";
import { useHorizontalWheel } from "../utils/useHorizontalWheel";
import { FaderMeter } from "./FaderMeter";

interface AppsMixerViewProps {
  channels: ChannelStripConfig[];
  apps: AudioAppInfo[];
  lassoRules: LassoRule[];
  renderDevices: AudioDeviceInfo[];
  hwOutputs: HwOutputConfig[];
  buses: BusConfig[];
  savedSilentSinkId: string | null;
  density?: ColumnDensity;
  corners?: CornerStyle;
  showFaderTicks?: boolean;
  onRefreshApps: () => void;
  onSetAppSessionVolume: (
    processName: string,
    volume?: number,
    muted?: boolean
  ) => Promise<void>;
  onUpdateChannelAppMix: (
    channelId: string,
    processName: string,
    entry: AppMixEntry
  ) => void;
  onSetLassoRule: (
    app: AudioAppInfo,
    channelId: string | null,
    silentSinkId: string | null
  ) => Promise<void>;
  onCreateChannelForApp: (
    app: AudioAppInfo,
    silentSinkId: string | null
  ) => Promise<void>;
  onOpenWindowsMixer: () => void;
  onBackToMixer: () => void;
}

function normId(id?: string | null): string {
  return (id ?? "").trim().toLowerCase();
}

function isVirtualCableCandidate(name: string): boolean {
  return (
    /(cable|voicemeeter|vb-audio|virtual)/i.test(name) &&
    !/(16\s*ch|patchd)/i.test(name)
  );
}

function linearToDb(vol: number): number {
  return vol <= 0.001 ? -60 : Math.max(-60, Math.min(0, 20 * Math.log10(vol)));
}

function dbToLinear(db: number): number {
  return db <= -59.5 ? 0 : Math.max(0, Math.min(1, Math.pow(10, db / 20)));
}

function getAssignedAppsCount(
  ch: ChannelStripConfig,
  lassoRules: LassoRule[]
): number {
  const keys = new Set<string>();
  if (ch.source.kind === "AppProcess") {
    keys.add(ch.source.process_name.toLowerCase());
  }
  for (const ex of ch.extra_sources ?? []) {
    if (ex.kind === "AppProcess") {
      keys.add(ex.process_name.toLowerCase());
    }
  }
  for (const r of lassoRules) {
    if (r.channel_id === ch.id) {
      keys.add(r.process_name.toLowerCase());
    }
  }
  return keys.size;
}

function findAssignedChannel(
  app: AudioAppInfo,
  channels: ChannelStripConfig[],
  lassoRules: LassoRule[]
): ChannelStripConfig | null {
  const exeLower = app.process_name.toLowerCase();
  const rule = lassoRules.find((r) => r.process_name.toLowerCase() === exeLower);
  if (rule) {
    const ch = channels.find((c) => c.id === rule.channel_id);
    if (ch) return ch;
  }
  for (const ch of channels) {
    if (
      ch.source.kind === "AppProcess" &&
      ch.source.process_name.toLowerCase() === exeLower
    ) {
      return ch;
    }
    if (
      (ch.extra_sources ?? []).some(
        (s) => s.kind === "AppProcess" && s.process_name.toLowerCase() === exeLower
      )
    ) {
      return ch;
    }
  }
  return null;
}

export const AppsMixerView: React.FC<AppsMixerViewProps> = ({
  channels,
  apps,
  lassoRules,
  renderDevices,
  hwOutputs,
  buses,
  savedSilentSinkId,
  density = "compact",
  corners = "rounded",
  showFaderTicks = true,
  onRefreshApps,
  onSetAppSessionVolume,
  onUpdateChannelAppMix,
  onSetLassoRule,
  onCreateChannelForApp,
  onOpenWindowsMixer,
  onBackToMixer,
}) => {
  const [filterMode, setFilterMode] = useState<"playing" | "open" | "all">("open");
  const [query, setQuery] = useState("");
  const [busyExe, setBusyExe] = useState<string | null>(null);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [localSessionVol, setLocalSessionVol] = useState<
    Record<string, { volume: number; muted: boolean; updatedAt: number }>
  >({});

  const throttleTimersRef = useRef<Record<string, number>>({});
  const pendingVolRef = useRef<Record<string, { volume: number; muted: boolean }>>({});
  const stripsScrollRef = useHorizontalWheel<HTMLDivElement>();

  useEffect(() => {
    const timers = throttleTimersRef.current;
    return () => {
      Object.values(timers).forEach((id) => window.clearTimeout(id));
    };
  }, []);

  const reservedOutputIds = useMemo(() => {
    const s = new Set<string>();
    for (const hw of hwOutputs) {
      if (hw.device_id) s.add(normId(hw.device_id));
      for (const ex of hw.extra_devices ?? []) {
        s.add(normId(ex.device_id));
      }
    }
    for (const bus of buses) {
      if (bus.device_id) s.add(normId(bus.device_id));
    }
    for (const ch of channels) {
      if (ch.source.kind === "SystemLoopback") {
        s.add(normId(ch.source.device_id));
      }
    }
    return s;
  }, [hwOutputs, buses, channels]);

  const silentSinkId = useMemo(() => {
    const opts = renderDevices
      .filter(
        (d) =>
          !reservedOutputIds.has(normId(d.id)) &&
          !/(16\s*ch|patchd)/i.test(d.name)
      )
      .sort((a, b) => {
        const aDig = /(digital|s\/?pdif|optical)/i.test(a.name) ? 0 : 1;
        const bDig = /(digital|s\/?pdif|optical)/i.test(b.name) ? 0 : 1;
        if (aDig !== bDig) return aDig - bDig;
        const aVirt = isVirtualCableCandidate(a.name) ? 0 : 1;
        const bVirt = isVirtualCableCandidate(b.name) ? 0 : 1;
        if (aVirt !== bVirt) return aVirt - bVirt;
        return a.name.localeCompare(b.name);
      });
    if (
      savedSilentSinkId &&
      opts.some((d) => normId(d.id) === normId(savedSilentSinkId))
    ) {
      return savedSilentSinkId;
    }
    return opts[0]?.id ?? "";
  }, [renderDevices, reservedOutputIds, savedSilentSinkId]);

  const playingCount = useMemo(
    () =>
      apps.filter((a) => a.is_playing || (a.peak_db ?? -60) > -45).length,
    [apps]
  );

  const openCount = useMemo(
    () => apps.filter((a) => a.is_open !== false).length,
    [apps]
  );

  const filteredApps = useMemo(() => {
    const q = query.trim().toLowerCase();
    return apps
      .filter((a) => {
        const isLive = Boolean(a.is_playing || (a.peak_db ?? -60) > -45);
        if (filterMode === "playing" && !isLive) return false;
        if (filterMode === "open" && a.is_open === false) return false;
        if (!q) return true;
        return (
          a.display_name.toLowerCase().includes(q) ||
          a.process_name.toLowerCase().includes(q)
        );
      })
      .sort((a, b) => {
        const aLive = a.is_playing || (a.peak_db ?? -60) > -45 ? 0 : 1;
        const bLive = b.is_playing || (b.peak_db ?? -60) > -45 ? 0 : 1;
        if (aLive !== bLive) return aLive - bLive;
        const aOpen = a.is_open !== false ? 0 : 1;
        const bOpen = b.is_open !== false ? 0 : 1;
        if (aOpen !== bOpen) return aOpen - bOpen;
        return a.display_name.localeCompare(b.display_name);
      });
  }, [apps, filterMode, query]);

  const scheduleSessionVolume = (
    exeKey: string,
    processName: string,
    volume: number,
    muted?: boolean
  ) => {
    const existing = localSessionVol[exeKey];
    const resolvedMuted = muted ?? existing?.muted ?? false;
    setLocalSessionVol((prev) => ({
      ...prev,
      [exeKey]: { volume, muted: resolvedMuted, updatedAt: Date.now() },
    }));
    pendingVolRef.current[exeKey] = { volume, muted: resolvedMuted };

    if (throttleTimersRef.current[exeKey]) return;
    throttleTimersRef.current[exeKey] = window.setTimeout(async () => {
      delete throttleTimersRef.current[exeKey];
      const latest = pendingVolRef.current[exeKey];
      if (!latest) return;
      try {
        await onSetAppSessionVolume(processName, latest.volume, undefined);
      } catch (err) {
        setErrorMsg(String(err));
      }
    }, 32);
  };

  const handleToggleWinMute = async (
    exeKey: string,
    processName: string,
    curVol: number,
    nextMuted: boolean
  ) => {
    setLocalSessionVol((prev) => ({
      ...prev,
      [exeKey]: { volume: curVol, muted: nextMuted, updatedAt: Date.now() },
    }));
    setErrorMsg(null);
    try {
      await onSetAppSessionVolume(processName, undefined, nextMuted);
    } catch (err) {
      setErrorMsg(String(err));
    }
  };

  const handleChannelSelect = async (app: AudioAppInfo, channelId: string) => {
    const exeKey = app.process_name.toLowerCase();
    setBusyExe(exeKey);
    setErrorMsg(null);
    try {
      await onSetLassoRule(
        app,
        channelId === "windows" ? null : channelId,
        channelId === "windows" ? null : silentSinkId || null
      );
    } catch (err) {
      setErrorMsg(String(err));
    } finally {
      setBusyExe(null);
    }
  };

  const handleCreateSoloChannel = async (app: AudioAppInfo) => {
    const exeKey = app.process_name.toLowerCase();
    setBusyExe(exeKey);
    setErrorMsg(null);
    try {
      await onCreateChannelForApp(app, silentSinkId || null);
    } catch (err) {
      setErrorMsg(String(err));
    } finally {
      setBusyExe(null);
    }
  };

  const widthCls =
    density === "wide"
      ? "w-[164px]"
      : density === "normal"
        ? "w-[150px]"
        : "w-[138px]";
  const cardRound =
    corners === "pill"
      ? "rounded-3xl"
      : corners === "sharp"
        ? "rounded-lg"
        : "rounded-2xl";
  const btnRound =
    corners === "pill"
      ? "rounded-full"
      : corners === "sharp"
        ? "rounded"
        : "rounded-lg";

  return (
    <section className="flex flex-col flex-1 min-w-0 min-h-0">
      {/* View Toolbar */}
      <div className="flex flex-wrap items-center justify-between gap-2.5 mb-3 px-0.5 shrink-0">
        <div className="flex items-center gap-3 flex-wrap">
          <div className="flex items-center gap-2">
            <span className="text-[11px] font-semibold tracking-[0.12em] uppercase text-sf-text">
              Mixer de Apps
            </span>
            <span
              className={`px-2 py-0.5 rounded-full text-[9px] font-mono sf-tabular font-semibold flex items-center gap-1.5 ${
                playingCount > 0
                  ? "bg-sf-ok/15 text-sf-ok"
                  : "bg-sf-glass text-sf-text-muted"
              }`}
            >
              <span
                className={`w-1.5 h-1.5 rounded-full ${
                  playingCount > 0
                    ? "bg-sf-ok shadow-[0_0_8px_rgb(var(--sf-ok-rgb)/0.65)]"
                    : "bg-sf-text-dim"
                }`}
              />
              {playingCount} tocando
            </span>
          </div>

          {/* Filter Pills */}
          <div className="flex items-center gap-0.5 bg-sf-glass rounded-full p-0.5">
            {(
              [
                { id: "playing", label: "Tocando", count: playingCount },
                { id: "open", label: "Abertos", count: openCount },
                { id: "all", label: "Todos", count: apps.length },
              ] as const
            ).map((tab) => {
              const active = filterMode === tab.id;
              return (
                <button
                  key={tab.id}
                  onClick={() => setFilterMode(tab.id)}
                  className={`px-2.5 py-1 rounded-full text-[10px] font-semibold whitespace-nowrap transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.96] flex items-center gap-1 ${
                    active
                      ? "bg-sf-glass-active text-sf-text"
                      : "text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-hover"
                  }`}
                >
                  <span>{tab.label}</span>
                  <span className="text-[9px] font-mono sf-tabular opacity-75">
                    {tab.count}
                  </span>
                </button>
              );
            })}
          </div>
        </div>

        {/* Right Controls */}
        <div className="flex items-center gap-2 flex-wrap">
          <div className="relative">
            <Search className="w-3 h-3 text-sf-text-dim absolute left-2.5 top-1/2 -translate-y-1/2 pointer-events-none" />
            <input
              type="text"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder="Buscar app..."
              className="w-40 pl-7 pr-2.5 py-1 rounded-full bg-sf-glass text-[10px] text-sf-text placeholder:text-sf-text-dim focus:outline-none focus:bg-sf-glass-active transition-[background-color] duration-150 ease-sf-out"
            />
          </div>

          <button
            onClick={onRefreshApps}
            className="w-7 h-7 rounded-full bg-sf-glass hover:bg-sf-glass-hover text-sf-text-muted hover:text-sf-text flex items-center justify-center transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.94]"
            title="Atualizar aplicativos de áudio"
          >
            <RefreshCw className="w-3.5 h-3.5" />
          </button>

          <button
            onClick={onOpenWindowsMixer}
            className="flex items-center gap-1.5 px-2.5 py-1 rounded-full bg-sf-glass hover:bg-sf-glass-hover text-[10px] font-semibold text-sf-text-muted hover:text-sf-text transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.96]"
            title="Abrir Mixer de Volume do Windows"
          >
            <ExternalLink className="w-3 h-3" />
            <span>Mixer do Windows</span>
          </button>

          <button
            onClick={onBackToMixer}
            className="flex items-center gap-1.5 px-3 py-1 rounded-full bg-sf-glass-hover hover:bg-sf-glass-active text-[10px] font-semibold text-sf-accent transition-[background-color,transform] duration-150 ease-sf-out active:scale-[0.96]"
            title="Voltar ao Mixer principal"
          >
            <ArrowLeft className="w-3 h-3" />
            <span>Voltar ao Mixer</span>
          </button>
        </div>
      </div>

      {errorMsg && (
        <div className="mb-2.5 px-3 py-2 rounded-xl bg-sf-danger/12 text-sf-danger text-[11px] font-mono flex items-center justify-between gap-2 shrink-0">
          <span className="truncate">{errorMsg}</span>
          <button
            onClick={() => setErrorMsg(null)}
            className="text-[10px] underline shrink-0 hover:opacity-80"
          >
            Fechar
          </button>
        </div>
      )}

      {/* Full-Height Vertical App Faders Row (Shiftless Horizontal Scroll) */}
      <div
        ref={stripsScrollRef}
        className="flex gap-2.5 overflow-x-auto pb-1 flex-1 min-h-0 sf-no-scrollbar"
      >
        {filteredApps.length === 0 ? (
          <div className="flex-1 flex flex-col items-center justify-center rounded-2xl bg-sf-glass/60 text-center px-6 py-10 gap-2">
            <Volume2 className="w-6 h-6 text-sf-text-dim" />
            <div className="text-xs font-medium text-sf-text">
              {filterMode === "playing"
                ? "Nenhum app emitindo áudio agora"
                : query.trim()
                  ? `Nenhum app encontrado para "${query.trim()}"`
                  : "Nenhum aplicativo de áudio encontrado"}
            </div>
            <div className="text-[11px] text-sf-text-muted max-w-sm">
              {filterMode === "playing"
                ? "Dê play em algum app ou troque o filtro para Abertos ou Todos."
                : "Abra um navegador, jogo ou reprodutor de música e clique em Atualizar."}
            </div>
            {filterMode !== "all" && (
              <button
                onClick={() => {
                  setQuery("");
                  setFilterMode("all");
                }}
                className="mt-1 px-3 py-1.5 rounded-full bg-sf-glass-hover hover:bg-sf-glass-active text-[10px] font-semibold text-sf-accent transition-[background-color,transform] duration-150 ease-sf-out active:scale-[0.96]"
              >
                Mostrar Todos ({apps.length})
              </button>
            )}
          </div>
        ) : (
          filteredApps.map((app) => {
            const exeKey = app.process_name.toLowerCase();
            const assignedCh = findAssignedChannel(app, channels, lassoRules);
            const isBusy = busyExe === exeKey;
            const isLive = Boolean(app.is_playing || (app.peak_db ?? -60) > -45);
            const peakDb = app.peak_db ?? -60;

            const sfMix: AppMixEntry = assignedCh?.app_mix?.[exeKey] ?? {
              gain_db: 0,
              muted: false,
            };

            const cached = localSessionVol[exeKey];
            const useCached = cached && Date.now() - cached.updatedAt < 400;
            const winVol = Math.max(
              0,
              Math.min(1, useCached ? cached.volume : (app.volume ?? 1))
            );
            const winMuted = useCached ? cached.muted : Boolean(app.muted);

            const isMuted = assignedCh ? sfMix.muted : winMuted;
            const isSolo = assignedCh
              ? getAssignedAppsCount(assignedCh, lassoRules) <= 1
              : false;

            const valueDb = assignedCh ? sfMix.gain_db : linearToDb(winVol);

            return (
              <div
                key={`${exeKey}-${app.pid}`}
                className={`${widthCls} h-full min-h-0 shrink-0 ${
                  isMuted ? "bg-sf-danger/[0.06]" : "bg-sf-glass"
                } ${cardRound} p-2.5 flex flex-col justify-between transition-[background-color,opacity] duration-150 ease-sf-out`}
              >
                {/* Header */}
                <div className="shrink-0">
                  <div className="flex items-center gap-1.5 mb-0.5 min-w-0">
                    <span
                      className={`w-1.5 h-1.5 rounded-full shrink-0 transition-[background-color,box-shadow] duration-150 ease-sf-out ${
                        isLive
                          ? "bg-sf-ok shadow-[0_0_8px_rgb(var(--sf-ok-rgb)/0.7)]"
                          : "bg-sf-text-dim/60"
                      }`}
                      title={isLive ? "Emitindo áudio" : "Em espera"}
                    />
                    <span
                      className="text-[11px] font-semibold text-sf-text truncate leading-tight"
                      title={app.display_name}
                    >
                      {app.display_name}
                    </span>
                  </div>

                  <div
                    className="text-[9px] text-sf-text-dim truncate pl-3 mb-1.5"
                    title={app.process_name}
                  >
                    {app.process_name}
                  </div>

                  {/* Assignment badge */}
                  <div className="flex justify-center mb-2">
                    <span
                      className={`px-2 py-0.5 rounded-full text-[9px] font-semibold truncate max-w-full ${
                        assignedCh
                          ? "bg-sf-secondary/15 text-sf-secondary"
                          : "bg-sf-input/80 text-sf-text-muted"
                      }`}
                      title={
                        assignedCh
                          ? `Roteado para ${assignedCh.name}`
                          : "Controlando sessão de volume do Windows"
                      }
                    >
                      {assignedCh ? assignedCh.name : "Windows"}
                    </span>
                  </div>

                  {/* Value Readout */}
                  <div
                    className={`text-center text-[11px] font-mono sf-tabular font-semibold select-none ${
                      isMuted
                        ? "text-sf-danger"
                        : assignedCh
                          ? "text-sf-secondary"
                          : "text-sf-text"
                    }`}
                  >
                    {isMuted
                      ? "MUTE"
                      : assignedCh
                        ? formatDb(sfMix.gain_db)
                        : `${Math.round(winVol * 100)}%`}
                  </div>
                </div>

                {/* Vertical Fader + Live Peak Meter */}
                <FaderMeter
                  valueDb={valueDb}
                  peakLDb={peakDb}
                  peakRDb={peakDb}
                  accent={assignedCh ? "secondary" : "primary"}
                  heightClass="flex-1 min-h-[150px]"
                  showTicks={showFaderTicks}
                  onChange={(db) => {
                    if (assignedCh) {
                      const clamped = Math.max(-48, Math.min(12, db));
                      onUpdateChannelAppMix(assignedCh.id, app.process_name, {
                        ...sfMix,
                        gain_db: clamped,
                      });
                    } else {
                      const clampedDb = Math.max(-60, Math.min(0, db));
                      scheduleSessionVolume(
                        exeKey,
                        app.process_name,
                        dbToLinear(clampedDb),
                        winMuted
                      );
                    }
                  }}
                />

                {/* Bottom Routing & Mute Controls */}
                <div className="space-y-1.5 mt-1 shrink-0">
                  <div className="flex items-center gap-1">
                    <select
                      disabled={isBusy}
                      value={assignedCh?.id ?? "windows"}
                      onChange={(e) => handleChannelSelect(app, e.target.value)}
                      className={`flex-1 min-w-0 bg-sf-input/85 text-[9.5px] text-sf-text ${btnRound} px-1.5 py-1.5 focus:outline-none focus:ring-1 focus:ring-sf-accent/50 truncate cursor-pointer disabled:opacity-50`}
                      title="Atribuir app a um canal SoundFlow ou deixar no Windows"
                    >
                      <option value="windows">Padrão Windows</option>
                      {channels.map((ch) => (
                        <option key={ch.id} value={ch.id}>
                          {ch.name}
                        </option>
                      ))}
                    </select>

                    {isSolo ? (
                      <span
                        className={`px-1.5 py-1.5 ${btnRound} bg-sf-secondary/15 text-sf-secondary text-[9px] font-semibold shrink-0`}
                        title="Este app já possui canal próprio"
                      >
                        Próprio
                      </span>
                    ) : (
                      <button
                        disabled={isBusy}
                        onClick={() => handleCreateSoloChannel(app)}
                        className={`px-1.5 py-1.5 ${btnRound} bg-sf-glass-hover hover:bg-sf-glass-active text-sf-accent text-[9px] font-semibold shrink-0 flex items-center gap-0.5 transition-[background-color,transform] duration-150 ease-sf-out active:scale-[0.94] disabled:opacity-50`}
                        title="Criar canal dedicado para este app"
                      >
                        {isBusy ? (
                          <Loader2 className="w-2.5 h-2.5 animate-spin" />
                        ) : (
                          <Plus className="w-2.5 h-2.5" />
                        )}
                        <span>Canal</span>
                      </button>
                    )}
                  </div>

                  <button
                    onClick={() => {
                      if (assignedCh) {
                        onUpdateChannelAppMix(assignedCh.id, app.process_name, {
                          ...sfMix,
                          muted: !sfMix.muted,
                        });
                      } else {
                        handleToggleWinMute(
                          exeKey,
                          app.process_name,
                          winVol,
                          !winMuted
                        );
                      }
                    }}
                    className={`w-full py-1.5 ${btnRound} text-[10px] font-semibold flex items-center justify-center gap-1 transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.95] ${
                      isMuted
                        ? "bg-sf-danger text-white"
                        : "bg-sf-glass-hover text-sf-text-muted hover:bg-sf-glass-active hover:text-sf-text"
                    }`}
                    title={isMuted ? "Desmutar app" : "Mutar app"}
                  >
                    {isMuted ? (
                      <VolumeX className="w-3 h-3" />
                    ) : (
                      <Volume2 className="w-3 h-3" />
                    )}
                    <span>{isMuted ? "MUTADO" : "MUTE"}</span>
                  </button>
                </div>
              </div>
            );
          })
        )}
      </div>
    </section>
  );
};
