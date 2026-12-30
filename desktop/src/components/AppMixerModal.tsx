import React, { useMemo, useRef, useState } from "react";
import {
  ExternalLink,
  Loader2,
  Plus,
  RefreshCw,
  Search,
  SlidersHorizontal,
  Volume2,
  VolumeX,
  X,
} from "lucide-react";
import {
  AppMixEntry,
  AudioAppInfo,
  AudioDeviceInfo,
  BusConfig,
  ChannelStripConfig,
  HwOutputConfig,
  LassoRule,
} from "../types/mixer";

interface AppMixerModalProps {
  channels: ChannelStripConfig[];
  apps: AudioAppInfo[];
  lassoRules: LassoRule[];
  renderDevices: AudioDeviceInfo[];
  hwOutputs: HwOutputConfig[];
  buses: BusConfig[];
  savedSilentSinkId: string | null;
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
  onClose: () => void;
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

export const AppMixerModal: React.FC<AppMixerModalProps> = ({
  channels,
  apps,
  lassoRules,
  renderDevices,
  hwOutputs,
  buses,
  savedSilentSinkId,
  onRefreshApps,
  onSetAppSessionVolume,
  onUpdateChannelAppMix,
  onSetLassoRule,
  onCreateChannelForApp,
  onOpenWindowsMixer,
  onClose,
}) => {
  const [filterMode, setFilterMode] = useState<"open" | "all">("open");
  const [query, setQuery] = useState("");
  const [busyExe, setBusyExe] = useState<string | null>(null);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [localSessionVol, setLocalSessionVol] = useState<
    Record<string, { volume: number; muted: boolean }>
  >({});
  const throttleTimersRef = useRef<Record<string, number>>({});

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
    if (savedSilentSinkId && opts.some((d) => normId(d.id) === normId(savedSilentSinkId))) {
      return savedSilentSinkId;
    }
    return opts[0]?.id ?? "";
  }, [renderDevices, reservedOutputIds, savedSilentSinkId]);

  const filteredApps = useMemo(() => {
    const q = query.trim().toLowerCase();
    return apps.filter((a) => {
      if (filterMode === "open" && a.is_open === false) return false;
      if (!q) return true;
      return (
        a.display_name.toLowerCase().includes(q) ||
        a.process_name.toLowerCase().includes(q)
      );
    });
  }, [apps, filterMode, query]);

  const scheduleSessionVolume = (
    exeKey: string,
    processName: string,
    volume: number,
    muted: boolean
  ) => {
    setLocalSessionVol((prev) => ({ ...prev, [exeKey]: { volume, muted } }));
    const timers = throttleTimersRef.current;
    if (timers[exeKey]) {
      window.clearTimeout(timers[exeKey]);
    }
    timers[exeKey] = window.setTimeout(() => {
      onSetAppSessionVolume(processName, volume, undefined).catch(() => {
        // ignore transient error
      });
    }, 40);
  };

  const toggleSessionMute = async (
    exeKey: string,
    processName: string,
    curVol: number,
    curMuted: boolean
  ) => {
    const nextMuted = !curMuted;
    setLocalSessionVol((prev) => ({
      ...prev,
      [exeKey]: { volume: curVol, muted: nextMuted },
    }));
    try {
      await onSetAppSessionVolume(processName, undefined, nextMuted);
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : String(err));
    }
  };

  const handleAssignChannel = async (app: AudioAppInfo, channelId: string) => {
    const exeKey = app.process_name.toLowerCase();
    setErrorMsg(null);
    setBusyExe(exeKey);
    try {
      await onSetLassoRule(
        app,
        channelId === "" ? null : channelId,
        silentSinkId || null
      );
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : String(err));
    } finally {
      setBusyExe(null);
    }
  };

  const handleCreateSolo = async (app: AudioAppInfo) => {
    const exeKey = app.process_name.toLowerCase();
    setErrorMsg(null);
    setBusyExe(exeKey);
    try {
      await onCreateChannelForApp(app, silentSinkId || null);
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : String(err));
    } finally {
      setBusyExe(null);
    }
  };

  const openCount = apps.filter((a) => a.is_open !== false).length;

  return (
    <div className="fixed inset-0 bg-black/65 backdrop-blur-md z-50 flex items-center justify-center p-4">
      <div className="w-full max-w-2xl sf-fluid-panel rounded-2xl overflow-hidden flex flex-col max-h-[86vh]">
        {/* Header */}
        <div className="px-5 py-3.5 border-b border-white/[0.06] flex items-center justify-between shrink-0">
          <div className="flex items-center gap-2 text-sf-text">
            <SlidersHorizontal className="w-4 h-4 text-sf-accent" />
            <span className="text-sm font-bold tracking-tight">SoundFlow</span>
            <span className="text-sf-text-dim">·</span>
            <span className="text-sm text-sf-text-muted">Mixer de Apps</span>
          </div>
          <div className="flex items-center gap-1.5">
            <button
              onClick={onOpenWindowsMixer}
              className="px-2.5 py-1 rounded-lg bg-sf-glass hover:bg-sf-glass-hover active:scale-[0.97] text-[10px] font-mono text-sf-text-muted hover:text-sf-text flex items-center gap-1 transition duration-150 ease-sf-out"
              title="Abrir Mixer de Volume do Windows"
            >
              <ExternalLink className="w-3 h-3" />
              <span>WINDOWS</span>
            </button>
            <button
              onClick={onClose}
              className="text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-hover p-1.5 rounded-lg transition duration-150 ease-sf-out active:scale-[0.97]"
              title="Fechar"
            >
              <X className="w-4 h-4" />
            </button>
          </div>
        </div>

        {/* Search & Filter */}
        <div className="px-5 py-3 border-b border-white/[0.06] flex flex-wrap items-center justify-between gap-2 shrink-0">
          <div className="flex items-center gap-1.5 bg-sf-input/85 rounded-lg px-2.5 py-1.5 flex-1 min-w-[200px] focus-within:ring-1 focus-within:ring-sf-accent/50 transition duration-150 ease-sf-out">
            <Search className="w-3.5 h-3.5 text-sf-text-dim shrink-0" />
            <input
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder="Buscar app (Chrome, CS2, TeamSpeak...)"
              className="w-full bg-transparent text-xs text-sf-text placeholder:text-sf-text-dim focus:outline-none"
            />
          </div>
          <div className="flex items-center gap-1.5">
            <div className="flex bg-sf-input/85 rounded-lg p-0.5 text-[10px] font-mono sf-tabular">
              <button
                onClick={() => setFilterMode("open")}
                className={`px-2.5 py-1 rounded-md transition duration-150 ease-sf-out ${
                  filterMode === "open"
                    ? "bg-sf-accent text-sf-accent-fg font-bold"
                    : "text-sf-text-muted hover:text-sf-text"
                }`}
              >
                ABERTOS ({openCount})
              </button>
              <button
                onClick={() => setFilterMode("all")}
                className={`px-2.5 py-1 rounded-md transition duration-150 ease-sf-out ${
                  filterMode === "all"
                    ? "bg-sf-accent text-sf-accent-fg font-bold"
                    : "text-sf-text-muted hover:text-sf-text"
                }`}
              >
                TODOS ({apps.length})
              </button>
            </div>
            <button
              onClick={onRefreshApps}
              className="p-2 rounded-lg bg-sf-glass hover:bg-sf-glass-hover active:scale-[0.95] text-sf-text-muted hover:text-sf-accent transition duration-150 ease-sf-out"
              title="Atualizar lista de apps"
            >
              <RefreshCw className="w-3.5 h-3.5" />
            </button>
          </div>
        </div>

        {errorMsg && (
          <div className="mx-5 mt-3 px-3 py-2 rounded-xl bg-sf-danger/12 ring-1 ring-sf-danger/30 text-xs text-sf-danger">
            {errorMsg}
          </div>
        )}

        {/* App Rows */}
        <div className="flex-1 overflow-y-auto sf-no-scrollbar px-5 py-3 space-y-2">
          {filteredApps.length === 0 ? (
            <div className="py-12 text-center text-xs font-mono text-sf-text-dim">
              Nenhum aplicativo encontrado.
            </div>
          ) : (
            filteredApps.map((app) => {
              const exeKey = app.process_name.toLowerCase();
              const isOpen = app.is_open !== false;
              const assignedCh = findAssignedChannel(app, channels, lassoRules);
              const sharedCount = assignedCh
                ? getAssignedAppsCount(assignedCh, lassoRules)
                : 0;
              const isSolo = Boolean(assignedCh) && sharedCount === 1;
              const isBusy = busyExe === exeKey;

              const sfMix: AppMixEntry = assignedCh?.app_mix?.[exeKey] ?? {
                gain_db: 0,
                muted: false,
              };
              const winState = localSessionVol[exeKey] ?? {
                volume: app.volume ?? 1.0,
                muted: app.muted ?? false,
              };

              return (
                <div
                  key={`${exeKey}-${app.pid}`}
                  className={`p-3 rounded-xl transition duration-150 ease-sf-out ${
                    assignedCh
                      ? "bg-sf-secondary/12 ring-1 ring-sf-secondary/35"
                      : isOpen
                        ? "bg-sf-glass hover:bg-sf-glass-hover"
                        : "bg-white/[0.02] hover:bg-sf-glass opacity-80"
                  }`}
                >
                  <div className="flex flex-wrap items-center justify-between gap-2 mb-2">
                    <div className="flex items-center gap-2.5 min-w-0 flex-1">
                      <div
                        className={`w-2 h-2 rounded-full shrink-0 ${
                          app.is_playing
                            ? "bg-sf-accent shadow-[0_0_6px_rgb(var(--sf-accent-rgb)/0.8)]"
                            : isOpen
                              ? "bg-sf-text-dim"
                              : "bg-sf-glass-active"
                        }`}
                      />
                      <div className="min-w-0">
                        <div className="flex items-center gap-2 flex-wrap">
                          <span className="text-xs font-bold text-sf-text truncate">
                            {app.display_name}
                          </span>
                          <span
                            className={`px-1.5 py-0.5 rounded-md text-[9px] font-mono font-bold ${
                              assignedCh
                                ? "bg-sf-secondary/15 text-sf-secondary"
                                : "bg-sf-glass-active text-sf-text-muted"
                            }`}
                          >
                            {assignedCh ? `CANAL: ${assignedCh.name}` : "WINDOWS"}
                          </span>
                        </div>
                        <div className="text-[10px] font-mono text-sf-text-dim truncate">
                          {app.process_name}
                          {!isOpen ? " · fechado" : app.is_playing ? " · tocando" : ""}
                        </div>
                      </div>
                    </div>

                    <div className="flex items-center gap-1.5 shrink-0">
                      <select
                        value={assignedCh?.id ?? ""}
                        disabled={isBusy}
                        onChange={(e) => handleAssignChannel(app, e.target.value)}
                        className="bg-sf-input/85 text-[10px] font-mono text-sf-text rounded-lg px-2 py-1 focus:outline-none focus:ring-1 focus:ring-sf-secondary/50 max-w-[140px] transition duration-150 ease-sf-out"
                        title="Escolher canal do SoundFlow para este app"
                      >
                        <option value="">Padrão Windows</option>
                        {channels.map((ch) => (
                          <option key={ch.id} value={ch.id}>
                            {ch.name}
                          </option>
                        ))}
                      </select>

                      {isSolo ? (
                        <span className="px-2 py-1 rounded-lg bg-sf-accent/15 text-[9px] font-mono font-bold text-sf-accent">
                          PRÓPRIO
                        </span>
                      ) : (
                        <button
                          onClick={() => handleCreateSolo(app)}
                          disabled={isBusy}
                          className="px-2 py-1 rounded-lg bg-sf-secondary/15 hover:bg-sf-secondary/25 active:scale-[0.97] text-sf-secondary text-[9px] font-mono font-bold flex items-center gap-1 transition duration-150 ease-sf-out disabled:opacity-50"
                          title={`Criar canal individual para ${app.display_name}`}
                        >
                          {isBusy ? (
                            <Loader2 className="w-3 h-3 animate-spin" />
                          ) : (
                            <Plus className="w-3 h-3" />
                          )}
                          <span>CANAL</span>
                        </button>
                      )}
                    </div>
                  </div>

                  {/* Individual Volume Slider Row */}
                  {assignedCh ? (
                    <div className="flex items-center gap-2.5">
                      <button
                        onClick={() =>
                          onUpdateChannelAppMix(assignedCh.id, app.process_name, {
                            ...sfMix,
                            muted: !sfMix.muted,
                          })
                        }
                        className={`p-1.5 rounded-lg transition duration-150 ease-sf-out active:scale-[0.95] shrink-0 ${
                          sfMix.muted
                            ? "bg-sf-danger/20 ring-1 ring-sf-danger/40 text-sf-danger"
                            : "bg-sf-input/85 text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-active"
                        }`}
                        title={sfMix.muted ? "Desmutar no canal" : "Mutar no canal"}
                      >
                        {sfMix.muted ? (
                          <VolumeX className="w-3.5 h-3.5" />
                        ) : (
                          <Volume2 className="w-3.5 h-3.5" />
                        )}
                      </button>
                      <input
                        type="range"
                        min={-48}
                        max={12}
                        step={0.5}
                        value={sfMix.gain_db}
                        onDoubleClick={() =>
                          onUpdateChannelAppMix(assignedCh.id, app.process_name, {
                            ...sfMix,
                            gain_db: 0,
                          })
                        }
                        onChange={(e) =>
                          onUpdateChannelAppMix(assignedCh.id, app.process_name, {
                            ...sfMix,
                            gain_db: parseFloat(e.target.value),
                          })
                        }
                        className={`flex-1 h-1.5 bg-sf-glass-active rounded-full cursor-pointer ${
                          sfMix.muted
                            ? "accent-[var(--sf-danger)]"
                            : "accent-[var(--sf-secondary)]"
                        }`}
                        title="Volume individual dentro do canal SoundFlow (duplo clique = 0 dB)"
                      />
                      <span
                        onDoubleClick={() =>
                          onUpdateChannelAppMix(assignedCh.id, app.process_name, {
                            gain_db: 0,
                            muted: false,
                          })
                        }
                        className={`w-16 text-right text-[10px] font-mono sf-tabular cursor-pointer select-none ${
                          sfMix.muted ? "text-sf-danger" : "text-sf-secondary"
                        }`}
                      >
                        {sfMix.muted
                          ? "MUTE"
                          : `${sfMix.gain_db >= 0 ? "+" : ""}${sfMix.gain_db.toFixed(1)} dB`}
                      </span>
                    </div>
                  ) : (
                    <div className="flex items-center gap-2.5">
                      <button
                        disabled={!isOpen}
                        onClick={() =>
                          toggleSessionMute(
                            exeKey,
                            app.process_name,
                            winState.volume,
                            winState.muted
                          )
                        }
                        className={`p-1.5 rounded-lg transition duration-150 ease-sf-out active:scale-[0.95] shrink-0 disabled:opacity-40 ${
                          winState.muted
                            ? "bg-sf-danger/20 ring-1 ring-sf-danger/40 text-sf-danger"
                            : "bg-sf-input/85 text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-active"
                        }`}
                        title={
                          winState.muted
                            ? "Desmutar no Windows"
                            : "Mutar no Mixer do Windows"
                        }
                      >
                        {winState.muted ? (
                          <VolumeX className="w-3.5 h-3.5" />
                        ) : (
                          <Volume2 className="w-3.5 h-3.5" />
                        )}
                      </button>
                      <input
                        type="range"
                        min={0}
                        max={1}
                        step={0.01}
                        disabled={!isOpen}
                        value={winState.volume}
                        onChange={(e) =>
                          scheduleSessionVolume(
                            exeKey,
                            app.process_name,
                            parseFloat(e.target.value),
                            winState.muted
                          )
                        }
                        className={`flex-1 h-1.5 bg-sf-glass-active rounded-full cursor-pointer disabled:opacity-40 ${
                          winState.muted
                            ? "accent-[var(--sf-danger)]"
                            : "accent-[var(--sf-accent)]"
                        }`}
                        title="Volume nativo no Mixer do Windows (ISimpleAudioVolume)"
                      />
                      <span
                        className={`w-16 text-right text-[10px] font-mono sf-tabular ${
                          winState.muted ? "text-sf-danger" : "text-sf-text"
                        }`}
                      >
                        {winState.muted
                          ? "MUTE"
                          : `${Math.round(winState.volume * 100)}%`}
                      </span>
                    </div>
                  )}
                </div>
              );
            })
          )}
        </div>

        {/* Footer Tip */}
        <div className="px-5 py-2.5 border-t border-white/[0.06] bg-white/[0.02] text-[10px] font-mono text-sf-text-dim flex items-center justify-between gap-2 shrink-0">
          <span>
            Use <span className="text-sf-secondary">+ CANAL</span> para separar um app em um canal próprio (sem cabos extras).
          </span>
          <span className="text-sf-text-dim shrink-0">Duplo clique = 0 dB</span>
        </div>
      </div>
    </div>
  );
};
