import React, { useState } from "react";
import { BarChart2, Plus, Trash2, X, Zap } from "lucide-react";
import {
  AudioDeviceInfo,
  BusConfig,
  ColumnDensity,
  CornerStyle,
  HwOutputConfig,
  StereoMeter,
} from "../types/mixer";
import { formatDb } from "../utils/dspMath";
import {
  filterSelectableDevices,
  isThirdPartyAudioDevice,
} from "../utils/audioDevices";
import { FaderMeter } from "./FaderMeter";

interface HwOutputStripProps {
  hw: HwOutputConfig;
  sourceCount: number;
  meter?: StereoMeter;
  renderDevices: AudioDeviceInfo[];
  density?: ColumnDensity;
  corners?: CornerStyle;
  showFaderTicks?: boolean;
  hideThirdPartyDevices?: boolean;
  canRemove: boolean;
  onUpdate: (updated: HwOutputConfig) => void;
  onRemove: () => void;
}

export const HwOutputStrip: React.FC<HwOutputStripProps> = ({
  hw,
  sourceCount,
  meter,
  renderDevices,
  density = "compact",
  corners = "rounded",
  showFaderTicks = true,
  hideThirdPartyDevices = true,
  canRemove,
  onUpdate,
  onRemove,
}) => {
  const [pairingOpen, setPairingOpen] = useState(false);
  const extraDevices = hw.extra_devices ?? [];
  const primaryRenderDevices = filterSelectableDevices(
    renderDevices,
    hideThirdPartyDevices,
    [hw.device_id]
  );
  const pairRenderDevices = filterSelectableDevices(
    renderDevices,
    hideThirdPartyDevices,
    []
  );

  const handleAddExtraDevice = (devId: string) => {
    const dev = renderDevices.find((d) => d.id === devId);
    if (!dev) return;
    if (
      hw.device_id === dev.id ||
      extraDevices.some((x) => x.device_id === dev.id)
    ) {
      setPairingOpen(false);
      return;
    }
    onUpdate({
      ...hw,
      extra_devices: [...extraDevices, { device_id: dev.id, device_name: dev.name }],
    });
    setPairingOpen(false);
  };

  const removeExtraDevice = (devId: string) => {
    onUpdate({
      ...hw,
      extra_devices: extraDevices.filter((x) => x.device_id !== devId),
    });
  };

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
        hw.muted ? "bg-sf-danger/[0.06]" : "bg-sf-glass"
      } ${cardRound} flex flex-col justify-between transition-[background-color] duration-150 ease-sf-out`}
    >
      <div className="shrink-0">
        <div className="w-8 h-[2px] rounded-full bg-sf-accent/60 mx-auto mb-2" aria-hidden="true" />
        <div className="flex items-center justify-between gap-1 mb-0.5">
          <input
            value={hw.name}
            onChange={(e) => onUpdate({ ...hw, name: e.target.value.toUpperCase() })}
            className={`w-full bg-transparent text-[11px] font-semibold tracking-wide text-sf-accent uppercase text-center focus:outline-none focus:bg-sf-glass-active ${btnRound} px-1 py-0.5 truncate transition-[background-color] duration-150 ease-sf-out`}
          />
          {canRemove && (
            <button
              onClick={onRemove}
              className="text-sf-text-dim hover:text-sf-danger p-0.5 rounded-full shrink-0 transition-[color,transform] duration-150 ease-sf-out active:scale-[0.9]"
              title="Remove Output"
            >
              <Trash2 className="w-3 h-3" />
            </button>
          )}
        </div>
        <div className="text-[9px] font-mono sf-tabular text-sf-text-muted text-center mb-2">
          {sourceCount} SRC
        </div>

        <select
          value={hw.device_id ?? ""}
          title={hw.device_name}
          onChange={(e) => {
            const dev = renderDevices.find((d) => d.id === e.target.value);
            onUpdate({
              ...hw,
              device_id: dev ? dev.id : null,
              device_name: dev ? dev.name : "Select output...",
            });
          }}
          className={`w-full bg-sf-input/85 text-[10px] text-sf-text ${btnRound} px-2 py-1.5 mb-2 focus:outline-none focus:ring-1 focus:ring-sf-accent/50 truncate cursor-pointer`}
        >
          <option value="">Select output...</option>
          {primaryRenderDevices.map((d) => (
            <option key={d.id} value={d.id}>
              {d.name}
            </option>
          ))}
        </select>

        <button
          onClick={() => setPairingOpen((v) => !v)}
          className={`w-full py-1 px-2 ${btnRound} mb-2 flex items-center justify-center gap-1 text-[9px] font-semibold tracking-wide transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.96] ${
            pairingOpen || extraDevices.length > 0
              ? "bg-sf-accent/20 text-sf-accent"
              : "bg-sf-input/75 text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-hover"
          }`}
          title="Pair 2nd output device on this strip (e.g. Fuxi-H3 Wireless + Wired)"
        >
          <Plus className="w-3 h-3" />
          <span>PAIR</span>
        </button>

        {extraDevices.length > 0 && (
          <div className="space-y-1 mb-2">
            {extraDevices.map((ex) => (
              <div
                key={ex.device_id}
                className="flex items-center justify-between gap-1 px-2 py-1 rounded-lg bg-sf-accent/15 text-[10px] text-sf-accent"
                title={ex.device_name}
              >
                <span className="truncate font-medium">+ {ex.device_name}</span>
                <button
                  onClick={() => removeExtraDevice(ex.device_id)}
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
            onChange={(e) => handleAddExtraDevice(e.target.value)}
            className="w-full bg-sf-accent/15 text-[10px] text-sf-accent rounded-lg px-2 py-1.5 mb-2 focus:outline-none truncate cursor-pointer"
          >
            <option value="">+ Pair 2nd output (wired/wireless)...</option>
            {pairRenderDevices.map((d) => (
              <option key={d.id} value={d.id}>
                {d.name}
              </option>
            ))}
          </select>
        )}

        <div className="text-center text-[10px] font-mono sf-tabular text-sf-text-muted">
          {formatDb(hw.volume_db)}
        </div>
      </div>

      <FaderMeter
        valueDb={hw.volume_db}
        peakLDb={meter?.peak_l_db ?? -60}
        peakRDb={meter?.peak_r_db ?? -60}
        onChange={(db) => onUpdate({ ...hw, volume_db: db })}
        accent="primary"
        heightClass="flex-1 min-h-[170px]"
        showTicks={showFaderTicks}
      />

      <div className="space-y-1.5 shrink-0">
        <button
          onClick={() => onUpdate({ ...hw, exclusive_mode: !hw.exclusive_mode })}
          className={`w-full py-1.5 ${btnRound} text-[9px] font-semibold tracking-wide flex items-center justify-center gap-1 transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.95] ${
            hw.exclusive_mode
              ? "bg-sf-accent/20 text-sf-accent"
              : "bg-sf-glass-hover text-sf-text-muted hover:bg-sf-glass-active hover:text-sf-text"
          }`}
          title="WASAPI Exclusive Mode (lowest latency, locks device)"
        >
          <Zap className="w-3 h-3" />
          <span>{hw.exclusive_mode ? "EXCL" : "SHARED"}</span>
        </button>

        <button
          onClick={() => onUpdate({ ...hw, muted: !hw.muted })}
          className={`w-full py-1.5 ${btnRound} text-[10px] font-semibold text-center transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.95] ${
            hw.muted
              ? "bg-sf-danger text-white"
              : "bg-sf-glass-hover text-sf-text-muted hover:bg-sf-glass-active hover:text-sf-text"
          }`}
        >
          M
        </button>
      </div>
    </div>
  );
};

interface BusStripProps {
  bus: BusConfig;
  sourceCount: number;
  meter?: StereoMeter;
  renderDevices: AudioDeviceInfo[];
  density?: ColumnDensity;
  corners?: CornerStyle;
  showFaderTicks?: boolean;
  hideThirdPartyDevices?: boolean;
  statsActive?: boolean;
  canRemove: boolean;
  onToggleStats?: () => void;
  onUpdate: (updated: BusConfig) => void;
  onRemove: () => void;
}

function isCompatibleVirtualBus(name: string, hideThirdParty = true): boolean {
  if (hideThirdParty && isThirdPartyAudioDevice(name)) {
    return false;
  }
  return (
    /(vb-audio|cable input|hi-fi cable|cable-[a-d]|voicemeeter|virtual audio cable)/i.test(name) &&
    !/(patchd|16\s*ch)/i.test(name)
  );
}

function isIncompatibleBusDevice(name: string): boolean {
  return /(patchd|16\s*ch)/i.test(name);
}

function pairedMicLabel(name: string): string | null {
  if (/vb-audio virtual cable|cable input/i.test(name) && !/16\s*ch/i.test(name)) {
    return "MIC → CABLE Output";
  }
  if (/hi-fi cable/i.test(name)) {
    return "MIC → Hi-Fi Cable Output";
  }
  const letter = name.match(/cable-([a-d])/i);
  if (letter) {
    return `MIC → CABLE-${letter[1].toUpperCase()} Output`;
  }
  if (/voicemeeter/i.test(name)) {
    return "MIC → Voicemeeter Out";
  }
  if (/virtual audio cable/i.test(name)) {
    return "MIC → Line 1 (VAC)";
  }
  return null;
}

export const BusStrip: React.FC<BusStripProps> = ({
  bus,
  sourceCount,
  meter,
  renderDevices,
  density = "compact",
  corners = "rounded",
  showFaderTicks = true,
  hideThirdPartyDevices = true,
  statsActive = false,
  canRemove,
  onToggleStats,
  onUpdate,
  onRemove,
}) => {
  const active = Boolean(bus.device_id);
  const selectableDevices = filterSelectableDevices(
    renderDevices,
    hideThirdPartyDevices,
    [bus.device_id]
  );
  const virtualBusDevs = selectableDevices.filter((d) =>
    isCompatibleVirtualBus(d.name, hideThirdPartyDevices)
  );
  const otherDevs = selectableDevices.filter(
    (d) =>
      !isCompatibleVirtualBus(d.name, hideThirdPartyDevices) &&
      !isIncompatibleBusDevice(d.name)
  );
  const incompatibleDevs = selectableDevices.filter((d) =>
    isIncompatibleBusDevice(d.name)
  );
  const micHint = bus.device_id ? pairedMicLabel(bus.device_name) : null;
  const widthCls =
    density === "compact"
      ? "w-[126px] p-2.5"
      : density === "normal"
        ? "w-[144px] p-3"
        : "w-[164px] p-3";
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
        bus.muted
          ? "bg-sf-danger/[0.06]"
          : statsActive
            ? "bg-sf-secondary/10"
            : "bg-sf-glass"
      } ${cardRound} flex flex-col justify-between transition-[background-color] duration-150 ease-sf-out`}
    >
      <div className="shrink-0">
        <div
          className={`w-8 h-[2px] rounded-full mx-auto mb-2 transition-[background-color] duration-150 ease-sf-out ${
            active || statsActive ? "bg-sf-secondary/70" : "bg-sf-rim"
          }`}
          aria-hidden="true"
        />
        <div className="flex items-center justify-between gap-1 mb-0.5">
          <span
            className={`w-1.5 h-1.5 rounded-full shrink-0 ${
              active
                ? "bg-sf-secondary shadow-[0_0_6px_rgb(var(--sf-secondary-rgb)/0.65)]"
                : "bg-sf-border-strong"
            }`}
          />
          <input
            value={bus.name}
            onChange={(e) => onUpdate({ ...bus, name: e.target.value.toUpperCase() })}
            className={`w-full bg-transparent text-[11px] font-semibold tracking-wide text-sf-text uppercase text-center focus:outline-none focus:bg-sf-glass-active ${btnRound} px-1 py-0.5 truncate transition-[background-color] duration-150 ease-sf-out`}
          />
          {canRemove && (
            <button
              onClick={onRemove}
              className="text-sf-text-dim hover:text-sf-danger p-0.5 rounded-full shrink-0 transition-[color,transform] duration-150 ease-sf-out active:scale-[0.9]"
              title="Remove Bus"
            >
              <Trash2 className="w-3 h-3" />
            </button>
          )}
        </div>
        <div className="text-[9px] font-mono sf-tabular text-sf-secondary text-center mb-2">
          {sourceCount} SRC
        </div>

        <button
          onClick={onToggleStats}
          className={`w-full mb-2 py-1 px-2 ${btnRound} text-[9px] font-semibold tracking-wide flex items-center justify-center gap-1 transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.96] ${
            statsActive
              ? "bg-sf-secondary text-sf-secondary-fg"
              : "bg-sf-input/75 text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-hover"
          }`}
          title="Show LUFS Loudness & Session Stats"
        >
          <BarChart2 className="w-3 h-3" />
          <span>STATS</span>
        </button>

        <select
          value={bus.device_id ?? ""}
          title={bus.device_name}
          onChange={(e) => {
            const dev = renderDevices.find((d) => d.id === e.target.value);
            onUpdate({
              ...bus,
              device_id: dev ? dev.id : null,
              device_name: dev ? dev.name : "Select virtual bus...",
            });
          }}
          className={`w-full bg-sf-input/85 text-[10px] text-sf-text ${btnRound} px-2 py-1.5 focus:outline-none focus:ring-1 focus:ring-sf-secondary/50 truncate mb-2 cursor-pointer`}
        >
          <option value="">Virtual Bus...</option>
          {virtualBusDevs.length > 0 && (
            <optgroup label="★ Virtual Cables (Discord / OBS)">
              {virtualBusDevs.map((d) => (
                <option key={d.id} value={d.id}>
                  ★ {d.name}
                </option>
              ))}
            </optgroup>
          )}
          {otherDevs.length > 0 && (
            <optgroup label="Other Outputs">
              {otherDevs.map((d) => (
                <option key={d.id} value={d.id}>
                  {d.name}
                </option>
              ))}
            </optgroup>
          )}
          {incompatibleDevs.length > 0 && (
            <optgroup label="Incompatible / Patchd">
              {incompatibleDevs.map((d) => (
                <option key={d.id} value={d.id}>
                  {d.name}
                </option>
              ))}
            </optgroup>
          )}
        </select>

        {micHint && (
          <div
            className="text-[9px] font-medium text-sf-secondary bg-sf-secondary/15 rounded-lg px-2 py-1 mb-2 truncate text-center"
            title="Select this as Microphone in Discord / Valorant / CS2 / OBS"
          >
            {micHint}
          </div>
        )}

        <div className="text-center text-[10px] font-mono sf-tabular text-sf-text-muted">
          {formatDb(bus.volume_db)}
        </div>
      </div>

      <FaderMeter
        valueDb={bus.volume_db}
        peakLDb={meter?.peak_l_db ?? -60}
        peakRDb={meter?.peak_r_db ?? -60}
        onChange={(db) => onUpdate({ ...bus, volume_db: db })}
        accent="secondary"
        heightClass="flex-1 min-h-[170px]"
        showTicks={showFaderTicks}
      />

      <button
        onClick={() => onUpdate({ ...bus, muted: !bus.muted })}
        className={`w-full py-1.5 shrink-0 ${btnRound} text-[10px] font-semibold text-center transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.95] ${
          bus.muted
            ? "bg-sf-danger text-white"
            : "bg-sf-glass-hover text-sf-text-muted hover:bg-sf-glass-active hover:text-sf-text"
        }`}
      >
        M
      </button>
    </div>
  );
};
