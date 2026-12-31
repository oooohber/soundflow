import React, { useState } from "react";
import {
  ChevronDown,
  ChevronUp,
  Plus,
  RefreshCw,
  SlidersHorizontal,
  Trash2,
  Volume2,
  VolumeX,
  X,
} from "lucide-react";
import {
  AppMixEntry,
  AudioAppInfo,
  AudioDeviceInfo,
  BusConfig,
  ChannelMeter,
  ChannelStripConfig,
  ColumnDensity,
  CornerStyle,
  HwOutputConfig,
  InputSource,
  LassoRule,
} from "../types/mixer";
import { formatDb } from "../utils/dspMath";
import { filterSelectableDevices } from "../utils/audioDevices";
import { FaderMeter } from "./FaderMeter";

export interface SubmixTarget {
  id: string;
  name: string;
  kind: "hw" | "bus";
}

interface InputStripProps {
  channel: ChannelStripConfig;
  meter?: ChannelMeter;
  devices: AudioDeviceInfo[];
  apps: AudioAppInfo[];
  hwOutputs: HwOutputConfig[];
  buses: BusConfig[];
  lassoRules?: LassoRule[];
  submixTarget?: SubmixTarget | null;
  density?: ColumnDensity;
  corners?: CornerStyle;
  showFaderTicks?: boolean;
  hideThirdPartyDevices?: boolean;
  canRemove: boolean;
  onRefreshSources: () => void;
  onUpdate: (updated: ChannelStripConfig) => void;
  onRemove: () => void;
  onOpenDsp: () => void;
  onOpenAppRouter: () => void;
}

function sourceToValue(s: InputSource): string {
  switch (s.kind) {
    case "None":
      return "none";
    case "HardwareMic":
      return `mic:${s.device_id}`;
    case "AppProcess":
      return `app:${s.pid}`;
    case "SystemLoopback":
      return `sys:${s.device_id}`;
    case "Soundboard":
      return "soundboard";
  }
}

function sourceShortLabel(s: InputSource): string {
  switch (s.kind) {
    case "None":
      return "None";
    case "HardwareMic":
      return s.device_name;
    case "AppProcess":
      return s.display_name;
    case "SystemLoopback":
      return s.device_name;
    case "Soundboard":
      return "Soundboard (SFX)";
  }
}

const XlrIcon: React.FC<{ className?: string }> = ({ className = "w-3.5 h-3.5" }) => (
  <svg
    viewBox="0 0 24 24"
    fill="none"
    stroke="currentColor"
    strokeWidth="1.75"
    strokeLinecap="round"
    strokeLinejoin="round"
    className={className}
    aria-hidden="true"
  >
    <circle cx="12" cy="12.5" r="8.5" />
    <path d="M9.5 4.2V2.8h5v1.4" />
    <circle cx="8.6" cy="11.2" r="1.25" fill="currentColor" stroke="none" />
    <circle cx="15.4" cy="11.2" r="1.25" fill="currentColor" stroke="none" />
    <circle cx="12" cy="16.2" r="1.25" fill="currentColor" stroke="none" />
  </svg>
);

export const InputStrip: React.FC<InputStripProps> = ({
  channel,
  meter,
  devices,
  apps,
  hwOutputs,
  buses,
  lassoRules = [],
  submixTarget = null,
  density = "compact",
  corners = "rounded",
  showFaderTicks = true,
  hideThirdPartyDevices = true,
  canRemove,
  onRefreshSources,
  onUpdate,
  onRemove,
  onOpenDsp,
  onOpenAppRouter,
}) => {
  const [pairingOpen, setPairingOpen] = useState(false);
  const [appsMixOpen, setAppsMixOpen] = useState(false);

  const captureDevs = devices.filter((d) => d.kind === "capture");
  const renderDevs = devices.filter((d) => d.kind === "render");
  const extraSources = channel.extra_sources ?? [];

  const preservedDeviceIds: string[] = [];
  if (
    channel.source.kind === "HardwareMic" ||
    channel.source.kind === "SystemLoopback"
  ) {
    preservedDeviceIds.push(channel.source.device_id);
  }
  for (const ex of extraSources) {
    if (ex.kind === "HardwareMic" || ex.kind === "SystemLoopback") {
      preservedDeviceIds.push(ex.device_id);
    }
  }
  const selectableCaptureDevs = filterSelectableDevices(
    captureDevs,
    hideThirdPartyDevices,
    preservedDeviceIds
  );
  const selectableRenderDevs = filterSelectableDevices(
    renderDevs,
    hideThirdPartyDevices,
    preservedDeviceIds
  );

  const routedWindowsCount =
    channel.source.kind === "SystemLoopback"
      ? apps.filter(
          (a) =>
            (a.routed_device_id ?? "").toLowerCase() ===
            (channel.source.kind === "SystemLoopback"
              ? channel.source.device_id.toLowerCase()
              : "")
        ).length
      : 0;

  const isLoopbackChannel = channel.source.kind === "SystemLoopback";
  const directAppKeys = new Set<string>();
  if (channel.source.kind === "AppProcess") {
    directAppKeys.add(channel.source.process_name.toLowerCase());
  }
  for (const ex of extraSources) {
    if (ex.kind === "AppProcess") {
      directAppKeys.add(ex.process_name.toLowerCase());
    }
  }
  if (!isLoopbackChannel) {
    for (const r of lassoRules) {
      if (r.channel_id === channel.id) {
        directAppKeys.add(r.process_name.toLowerCase());
      }
    }
  }
  const totalLassoCount = routedWindowsCount + directAppKeys.size;

  const channelApps = (() => {
    const map = new Map<string, { key: string; processName: string; displayName: string; isLive: boolean }>();
    if (channel.source.kind === "AppProcess") {
      const k = channel.source.process_name.toLowerCase();
      map.set(k, {
        key: k,
        processName: channel.source.process_name,
        displayName: channel.source.display_name,
        isLive: true,
      });
    }
    for (const ex of extraSources) {
      if (ex.kind === "AppProcess") {
        const k = ex.process_name.toLowerCase();
        if (!map.has(k)) {
          map.set(k, {
            key: k,
            processName: ex.process_name,
            displayName: ex.display_name,
            isLive: true,
          });
        }
      }
    }
    if (!isLoopbackChannel) {
      for (const r of lassoRules) {
        if (r.channel_id === channel.id) {
          const k = r.process_name.toLowerCase();
          if (!map.has(k)) {
            map.set(k, {
              key: k,
              processName: r.process_name,
              displayName: r.display_name,
              isLive: false,
            });
          }
        }
      }
    }
    return Array.from(map.values());
  })();

  const hasCustomAppMix = channelApps.some((a) => {
    const m = channel.app_mix?.[a.key];
    return Boolean(m && (m.muted || Math.abs(m.gain_db) >= 0.1));
  });

  const updateAppMix = (exeKey: string, patch: Partial<AppMixEntry>) => {
    const prevMap = channel.app_mix ?? {};
    const cur = prevMap[exeKey] ?? { gain_db: 0, muted: false };
    onUpdate({
      ...channel,
      app_mix: {
        ...prevMap,
        [exeKey]: {
          ...cur,
          ...patch,
        },
      },
    });
  };

  const openLoopbackApps = apps.filter((a) => (a.is_open ?? true) && a.pid > 0);

  const parseSourceValue = (val: string): InputSource | null => {
    if (val === "none") return { kind: "None" };
    if (val === "soundboard") return { kind: "Soundboard" };
    if (val.startsWith("mic:")) {
      const dev = captureDevs.find((d) => d.id === val.slice(4));
      return dev ? { kind: "HardwareMic", device_id: dev.id, device_name: dev.name } : null;
    }
    if (val.startsWith("app:")) {
      const app = apps.find((a) => a.pid === Number(val.slice(4)));
      return app
        ? {
            kind: "AppProcess",
            pid: app.pid,
            process_name: app.process_name,
            display_name: app.display_name,
          }
        : null;
    }
    if (val.startsWith("sys:")) {
      const dev = renderDevs.find((d) => d.id === val.slice(4));
      return dev ? { kind: "SystemLoopback", device_id: dev.id, device_name: dev.name } : null;
    }
    return null;
  };

  const handlePrimarySourceChange = (val: string) => {
    const src = parseSourceValue(val);
    if (!src) return;
    if (src.kind === "AppProcess") {
      onUpdate({
        ...channel,
        name: src.display_name.toUpperCase().slice(0, 14),
        source: src,
      });
    } else {
      onUpdate({ ...channel, source: src });
    }
  };

  const handleAddExtraSource = (val: string) => {
    const src = parseSourceValue(val);
    if (!src || src.kind === "None") return;
    const key = sourceToValue(src);
    if (
      sourceToValue(channel.source) === key ||
      extraSources.some((x) => sourceToValue(x) === key)
    ) {
      setPairingOpen(false);
      return;
    }
    onUpdate({ ...channel, extra_sources: [...extraSources, src] });
    setPairingOpen(false);
  };

  const removeExtraSource = (idx: number) => {
    onUpdate({
      ...channel,
      extra_sources: extraSources.filter((_, i) => i !== idx),
    });
  };

  const toggleHw = (id: string) => {
    const exists = channel.hw_routes.includes(id);
    const next = exists
      ? channel.hw_routes.filter((x) => x !== id)
      : [...channel.hw_routes, id];
    onUpdate({ ...channel, hw_routes: next });
  };

  const toggleBus = (id: string) => {
    const exists = channel.bus_routes.includes(id);
    const next = exists
      ? channel.bus_routes.filter((x) => x !== id)
      : [...channel.bus_routes, id];
    onUpdate({ ...channel, bus_routes: next });
  };

  const isSubmixMode = submixTarget !== null;
  const submixRouted = submixTarget
    ? submixTarget.kind === "hw"
      ? channel.hw_routes.includes(submixTarget.id)
      : channel.bus_routes.includes(submixTarget.id)
    : true;
  const submixSendDb = submixTarget
    ? channel.route_gains?.[submixTarget.id] ?? 0
    : channel.volume_db;
  const submixAccentColor =
    submixTarget?.kind === "bus" ? "var(--sf-secondary)" : "var(--sf-accent)";

  const setRouteSendDb = (targetId: string, db: number) => {
    const nextGains = { ...(channel.route_gains ?? {}) };
    if (Math.abs(db) < 0.05) {
      delete nextGains[targetId];
    } else {
      nextGains[targetId] = Number(db.toFixed(1));
    }
    onUpdate({ ...channel, route_gains: nextGains });
  };

  const routeTargetToSubmix = () => {
    if (!submixTarget || submixRouted) return;
    if (submixTarget.kind === "hw") {
      toggleHw(submixTarget.id);
    } else {
      toggleBus(submixTarget.id);
    }
  };

  const selectedVal = sourceToValue(channel.source);

  const renderSourceOptions = (includeNone: boolean) => (
    <>
      {includeNone && <option value="none">No Source</option>}
      {!includeNone && <option value="">+ Pair 2nd device (wired/wireless)...</option>}
      <optgroup label="Soundboard">
        <option value="soundboard">Soundboard (SFX)</option>
      </optgroup>
      {selectableCaptureDevs.length > 0 && (
        <optgroup label="Microphones / Inputs">
          {selectableCaptureDevs.map((d) => (
            <option key={d.id} value={`mic:${d.id}`}>
              {d.name}
            </option>
          ))}
        </optgroup>
      )}
      {openLoopbackApps.length > 0 && (
        <optgroup label="Running Apps (Loopback)">
          {openLoopbackApps.map((a) => (
            <option key={a.pid} value={`app:${a.pid}`}>
              {a.display_name} ({a.pid})
            </option>
          ))}
        </optgroup>
      )}
      {selectableRenderDevs.length > 0 && (
        <optgroup label="System / Virtual Cables">
          {selectableRenderDevs.map((d) => (
            <option key={d.id} value={`sys:${d.id}`}>
              {d.name}
            </option>
          ))}
        </optgroup>
      )}
    </>
  );

  const widthCls =
    density === "compact"
      ? "w-[138px] p-2.5"
      : density === "normal"
        ? "w-[160px] p-3"
        : "w-[180px] p-3";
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
    <div
      className={`${widthCls} h-full min-h-0 shrink-0 ${
        channel.muted ? "bg-sf-danger/[0.06]" : "bg-sf-glass"
      } ${cardRound} flex flex-col justify-between relative transition-[background-color,opacity] duration-150 ease-sf-out`}
    >
      {/* Header + Name */}
      <div className="shrink-0">
        <div className="flex items-center justify-between gap-1 mb-2">
          <input
            value={channel.name}
            onChange={(e) => onUpdate({ ...channel, name: e.target.value.toUpperCase() })}
            className={`w-full bg-transparent text-[11px] font-semibold tracking-wide text-sf-text uppercase text-center focus:outline-none focus:bg-sf-glass-active ${btnRound} px-1 py-0.5 truncate transition-[background-color] duration-150 ease-sf-out`}
          />
          {canRemove && (
            <button
              onClick={onRemove}
              className="text-sf-text-dim hover:text-sf-danger p-0.5 rounded-full shrink-0 transition-[color,transform] duration-150 ease-sf-out active:scale-[0.9]"
              title="Remove Strip"
            >
              <Trash2 className="w-3 h-3" />
            </button>
          )}
        </div>

        {/* Recessed borderless source selector */}
        <select
          value={selectedVal}
          title={sourceShortLabel(channel.source)}
          onFocus={onRefreshSources}
          onChange={(e) => handlePrimarySourceChange(e.target.value)}
          className={`w-full bg-sf-input/85 text-[10px] text-sf-text ${btnRound} px-2 py-1.5 mb-2 focus:outline-none focus:ring-1 focus:ring-sf-accent/50 truncate cursor-pointer`}
        >
          {renderSourceOptions(true)}
        </select>

        {/* Action buttons row: Routing + Pair + Refresh */}
        <div className="flex items-center justify-center gap-1.5 mb-2">
          <button
            onClick={() => {
              onRefreshSources();
              onOpenAppRouter();
            }}
            className={`relative w-7 h-7 ${btnRound} shrink-0 transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.92] flex items-center justify-center ${
              totalLassoCount > 0
                ? "bg-sf-secondary text-sf-secondary-fg"
                : "bg-sf-glass-hover text-sf-text-muted hover:text-sf-secondary hover:bg-sf-glass-active"
            }`}
            title={
              totalLassoCount > 0
                ? `${totalLassoCount} app(s) routed to this input`
                : "App Routing — route Windows apps onto this input"
            }
          >
            <XlrIcon className="w-3.5 h-3.5" />
            {totalLassoCount > 0 && (
              <span className="absolute -top-1 -right-1 min-w-[14px] h-[14px] px-0.5 rounded-full bg-sf-bg text-sf-secondary text-[8px] font-mono sf-tabular font-bold flex items-center justify-center">
                {totalLassoCount}
              </span>
            )}
          </button>
          <button
            onClick={() => {
              onRefreshSources();
              setPairingOpen((v) => !v);
            }}
            className={`w-7 h-7 ${btnRound} shrink-0 transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.92] flex items-center justify-center ${
              pairingOpen || extraSources.length > 0
                ? "bg-sf-accent/20 text-sf-accent"
                : "bg-sf-glass-hover text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-active"
            }`}
            title="Pair another device on this same strip (e.g. wired + wireless)"
          >
            <Plus className="w-3.5 h-3.5" />
          </button>
          <button
            onClick={onRefreshSources}
            className={`w-7 h-7 ${btnRound} bg-sf-glass-hover text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-active shrink-0 flex items-center justify-center transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.92]`}
            title="Refresh running apps & devices"
          >
            <RefreshCw className="w-3.5 h-3.5" />
          </button>
        </div>

        {/* Paired extra devices */}
        {extraSources.length > 0 && (
          <div className="space-y-1 mb-2">
            {extraSources.map((ex, idx) => (
              <div
                key={`${sourceToValue(ex)}-${idx}`}
                className="flex items-center justify-between gap-1 px-2 py-1 rounded-lg bg-sf-accent/15 text-[10px] text-sf-accent"
                title={sourceShortLabel(ex)}
              >
                <span className="truncate font-medium">+ {sourceShortLabel(ex)}</span>
                <button
                  onClick={() => removeExtraSource(idx)}
                  className="text-sf-text-muted hover:text-sf-text shrink-0"
                >
                  <X className="w-3 h-3" />
                </button>
              </div>
            ))}
          </div>
        )}

        {pairingOpen && (
          <select
            value=""
            onFocus={onRefreshSources}
            onChange={(e) => handleAddExtraSource(e.target.value)}
            className="w-full bg-sf-accent/15 text-[10px] text-sf-accent rounded-lg px-2 py-1.5 mb-2 focus:outline-none truncate cursor-pointer"
          >
            {renderSourceOptions(false)}
          </select>
        )}

        {/* Inline Per-App Sub-Mixer */}
        {channelApps.length > 0 && (
          <div className="mb-2">
            <button
              onClick={() => setAppsMixOpen((v) => !v)}
              className={`w-full py-1 px-2 ${btnRound} flex items-center justify-between text-[9px] font-semibold tracking-wide transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.97] ${
                appsMixOpen || hasCustomAppMix
                  ? "bg-sf-secondary/15 text-sf-secondary"
                  : "bg-sf-input/75 text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-hover"
              }`}
              title="Ajustar volume e mute individual de cada app neste canal"
            >
              <span className="sf-tabular">APPS ({channelApps.length})</span>
              {appsMixOpen ? (
                <ChevronUp className="w-3 h-3 shrink-0" />
              ) : (
                <ChevronDown className="w-3 h-3 shrink-0" />
              )}
            </button>

            {appsMixOpen && (
              <div
                data-vertical-scroll="true"
                className="mt-1.5 space-y-1.5 max-h-36 overflow-y-auto sf-no-scrollbar"
              >
                {channelApps.map((app) => {
                  const mix = channel.app_mix?.[app.key] ?? { gain_db: 0, muted: false };
                  return (
                    <div
                      key={app.key}
                      className={`${
                        mix.muted ? "bg-sf-danger/10" : "bg-sf-input/80"
                      } rounded-lg px-2 py-1.5`}
                    >
                      <div className="flex items-center justify-between gap-1 mb-1">
                        <span
                          className={`text-[9px] font-medium truncate ${
                            app.isLive ? "text-sf-text" : "text-sf-text-muted"
                          }`}
                          title={`${app.displayName} (${app.processName})`}
                        >
                          {app.displayName}
                        </span>
                        <div className="flex items-center gap-0.5 shrink-0">
                          <span
                            onDoubleClick={() =>
                              updateAppMix(app.key, { gain_db: 0, muted: false })
                            }
                            className={`text-[8px] font-mono sf-tabular cursor-pointer select-none ${
                              mix.muted ? "text-sf-danger" : "text-sf-secondary"
                            }`}
                            title="Duplo clique para resetar (0.0 dB)"
                          >
                            {mix.muted
                              ? "MUTE"
                              : `${mix.gain_db > 0 ? "+" : ""}${mix.gain_db.toFixed(0)}dB`}
                          </span>
                          <button
                            onClick={() => updateAppMix(app.key, { muted: !mix.muted })}
                            className={`p-0.5 rounded transition ${
                              mix.muted
                                ? "text-sf-danger hover:opacity-80"
                                : "text-sf-text-muted hover:text-sf-text"
                            }`}
                            title={mix.muted ? "Desmutar app" : "Mutar app"}
                          >
                            {mix.muted ? (
                              <VolumeX className="w-2.5 h-2.5" />
                            ) : (
                              <Volume2 className="w-2.5 h-2.5" />
                            )}
                          </button>
                        </div>
                      </div>
                      <input
                        type="range"
                        min={-48}
                        max={12}
                        step={0.5}
                        value={mix.gain_db}
                        onDoubleClick={() => updateAppMix(app.key, { gain_db: 0 })}
                        onChange={(e) =>
                          updateAppMix(app.key, { gain_db: parseFloat(e.target.value) })
                        }
                        className={`w-full h-1.5 cursor-pointer ${
                          mix.muted ? "accent-[var(--sf-danger)]" : "accent-[var(--sf-secondary)]"
                        }`}
                      />
                    </div>
                  );
                })}
              </div>
            )}
          </div>
        )}

        {isSubmixMode && submixTarget ? (
          <div className="mb-0.5 text-center">
            <button
              onDoubleClick={() => setRouteSendDb(submixTarget.id, 0)}
              onClick={() => !submixRouted && routeTargetToSubmix()}
              title={
                submixRouted
                  ? "Duplo clique para resetar send para 0.0 dB"
                  : `Clique para rotear este canal para ${submixTarget.name}`
              }
              className={`w-full px-2 py-0.5 rounded-full text-[8px] font-semibold tracking-wide truncate transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.96] ${
                submixRouted
                  ? submixTarget.kind === "bus"
                    ? "bg-sf-secondary/20 text-sf-secondary"
                    : "bg-sf-accent/20 text-sf-accent"
                  : "bg-sf-input/80 text-sf-text-muted hover:text-sf-text"
              }`}
            >
              {submixRouted ? `SEND → ${submixTarget.name}` : `OFF → ${submixTarget.name}`}
            </button>
            <div
              onDoubleClick={() => setRouteSendDb(submixTarget.id, 0)}
              className="text-center text-[10px] font-mono sf-tabular cursor-pointer mt-1"
              style={{ color: submixRouted ? submixAccentColor : "var(--sf-text-dim)" }}
            >
              {submixRouted ? formatDb(submixSendDb) : "—"}
            </div>
          </div>
        ) : (
          <div className="text-center text-[10px] font-mono sf-tabular text-sf-text-muted">
            {formatDb(channel.volume_db)}
          </div>
        )}
      </div>

      {/* Fader & Meter */}
      {isSubmixMode && submixTarget && !submixRouted ? (
        <div className="flex-1 min-h-[150px] relative flex flex-col items-center justify-center my-1">
          <div className="opacity-20 pointer-events-none w-full h-full flex">
            <FaderMeter
              valueDb={0}
              peakLDb={-60}
              peakRDb={-60}
              onChange={() => {}}
              accent={submixTarget.kind === "bus" ? "secondary" : "primary"}
              heightClass="flex-1 min-h-[150px]"
              showTicks={showFaderTicks}
            />
          </div>
          <button
            onClick={routeTargetToSubmix}
            className={`absolute px-2.5 py-1.5 rounded-full text-[9px] font-semibold shadow-lg transition-[background-color,transform] duration-150 ease-sf-out active:scale-[0.95] text-center leading-tight ${
              submixTarget.kind === "bus"
                ? "bg-sf-secondary/20 hover:bg-sf-secondary/30 text-sf-secondary backdrop-blur-md"
                : "bg-sf-accent/20 hover:bg-sf-accent/30 text-sf-accent backdrop-blur-md"
            }`}
          >
            Rotear p/ {submixTarget.name}
          </button>
        </div>
      ) : (
        <FaderMeter
          valueDb={isSubmixMode ? submixSendDb : channel.volume_db}
          peakLDb={meter?.peak_l_db ?? -60}
          peakRDb={meter?.peak_r_db ?? -60}
          onChange={(db) => {
            if (isSubmixMode && submixTarget) {
              setRouteSendDb(submixTarget.id, db);
            } else {
              onUpdate({ ...channel, volume_db: db });
            }
          }}
          accent={isSubmixMode && submixTarget?.kind === "bus" ? "secondary" : "primary"}
          heightClass="flex-1 min-h-[150px]"
          showTicks={showFaderTicks}
        />
      )}

      {/* Compact wrapping HW + BUS routing pills & Strip Controls */}
      <div className="space-y-2 mt-1 shrink-0">
        {(hwOutputs.length > 0 || buses.length > 0) && (
          <div
            data-vertical-scroll="true"
            className="flex flex-wrap items-center gap-1 max-h-[54px] overflow-y-auto sf-no-scrollbar py-0.5"
            title="HW outputs & virtual buses"
          >
            {hwOutputs.map((hw) => {
              const active = channel.hw_routes.includes(hw.id);
              const sendDb = channel.route_gains?.[hw.id] ?? 0;
              const hasTrim = active && Math.abs(sendDb) >= 0.1;
              return (
                <button
                  key={hw.id}
                  onClick={() => toggleHw(hw.id)}
                  className={`shrink-0 whitespace-nowrap px-2 py-1 rounded-full text-[9px] font-semibold transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.94] ${
                    active
                      ? "bg-sf-accent text-sf-accent-fg"
                      : "bg-sf-input/80 text-sf-text-muted hover:bg-sf-glass-active hover:text-sf-text"
                  }`}
                >
                  {hw.name}
                  {hasTrim && (
                    <span className="font-mono sf-tabular ml-0.5 opacity-85">
                      · {sendDb > 0 ? "+" : ""}
                      {sendDb.toFixed(0)}dB
                    </span>
                  )}
                </button>
              );
            })}
            {hwOutputs.length > 0 && buses.length > 0 && (
              <span className="w-px h-3 bg-sf-rim shrink-0 mx-0.5" aria-hidden="true" />
            )}
            {buses.map((bus) => {
              const active = channel.bus_routes.includes(bus.id);
              const sendDb = channel.route_gains?.[bus.id] ?? 0;
              const hasTrim = active && Math.abs(sendDb) >= 0.1;
              return (
                <button
                  key={bus.id}
                  onClick={() => toggleBus(bus.id)}
                  className={`shrink-0 whitespace-nowrap px-2 py-1 rounded-full text-[9px] font-semibold transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.94] ${
                    active
                      ? "bg-sf-secondary text-sf-secondary-fg"
                      : "bg-sf-input/80 text-sf-text-muted hover:bg-sf-glass-active hover:text-sf-text"
                  }`}
                >
                  {bus.name}
                  {hasTrim && (
                    <span className="font-mono sf-tabular ml-0.5 opacity-85">
                      · {sendDb > 0 ? "+" : ""}
                      {sendDb.toFixed(0)}dB
                    </span>
                  )}
                </button>
              );
            })}
          </div>
        )}

        {/* M / S / FX */}
        <div className="grid grid-cols-3 gap-1">
          <button
            onClick={() => onUpdate({ ...channel, muted: !channel.muted })}
            className={`py-1.5 ${btnRound} text-[10px] font-semibold text-center transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.93] ${
              channel.muted
                ? "bg-sf-danger text-white"
                : "bg-sf-glass-hover text-sf-text-muted hover:bg-sf-glass-active hover:text-sf-text"
            }`}
          >
            M
          </button>
          <button
            onClick={() => onUpdate({ ...channel, solo: !channel.solo })}
            className={`py-1.5 ${btnRound} text-[10px] font-semibold text-center transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.93] ${
              channel.solo
                ? "bg-sf-warn text-[#140D02]"
                : "bg-sf-glass-hover text-sf-text-muted hover:bg-sf-glass-active hover:text-sf-text"
            }`}
          >
            S
          </button>
          <button
            onClick={() => onUpdate({ ...channel, fx_enabled: !channel.fx_enabled })}
            className={`py-1.5 ${btnRound} text-[10px] font-semibold text-center transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.93] ${
              channel.fx_enabled
                ? "bg-sf-accent text-sf-accent-fg"
                : "bg-sf-glass-hover text-sf-text-muted hover:bg-sf-glass-active hover:text-sf-text"
            }`}
            title="Toggle DSP FX Chain"
          >
            FX
          </button>
        </div>

        {/* Full-width DSP Rack button */}
        <button
          onClick={onOpenDsp}
          className={`w-full flex items-center justify-center gap-1.5 py-1.5 ${btnRound} bg-sf-glass-hover hover:bg-sf-glass-active text-[10px] font-medium text-sf-text transition-[background-color,transform] duration-150 ease-sf-out active:scale-[0.96]`}
          title="Open DSP FX Chain"
        >
          <SlidersHorizontal className="w-3 h-3 text-sf-accent" />
          <span className="sf-tabular">FX Rack ({channel.dsp_chain.length})</span>
        </button>
      </div>
    </div>
  );
};
