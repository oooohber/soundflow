import React, { useRef, useState } from "react";
import {
  ArrowDown,
  ArrowUp,
  Check,
  Copy,
  Plus,
  Trash2,
  X,
} from "lucide-react";
import {
  ChannelMeter,
  ChannelStripConfig,
  DspNodeConfig,
  DspParams,
} from "../types/mixer";
import { dbToPercent, nodeLabel } from "../utils/dspMath";
import { AddNodeModal } from "./AddNodeModal";
import { EqEditor } from "./EqEditor";
import { SaturatorEditor } from "./SaturatorEditor";
import { CompressorEditor } from "./CompressorEditor";
import { LimiterEditor } from "./LimiterEditor";
import { DeEsserEditor } from "./DeEsserEditor";
import { NoiseSuppressionEditor } from "./NoiseSuppressionEditor";
import { GainEditor } from "./GainEditor";
import { ReverbEditor } from "./ReverbEditor";

interface DspModalProps {
  channel: ChannelStripConfig;
  allChannels: ChannelStripConfig[];
  meter?: ChannelMeter;
  onUpdate: (updated: ChannelStripConfig) => void;
  onCopyToChannel: (
    targetChannelId: string,
    nodes: DspNodeConfig[],
    mode: "replace" | "append"
  ) => void;
  onClose: () => void;
}

interface SliderRowProps {
  label: string;
  valueDisplay: string;
  value: number;
  min: number;
  max: number;
  step?: number;
  onChange: (val: number) => void;
}

const SliderRow: React.FC<SliderRowProps> = ({
  label,
  valueDisplay,
  value,
  min,
  max,
  step = 0.1,
  onChange,
}) => (
  <div className="space-y-1">
    <div className="flex items-center justify-between text-[11px] font-mono">
      <span className="text-sf-text-muted tracking-wider uppercase">{label}</span>
      <span className="text-sf-text sf-tabular">{valueDisplay}</span>
    </div>
    <input
      type="range"
      min={min}
      max={max}
      step={step}
      value={value}
      onChange={(e) => onChange(parseFloat(e.target.value))}
      className="w-full accent-[var(--sf-accent)] h-1.5 bg-sf-glass-active rounded-full cursor-pointer"
    />
  </div>
);

export const DspModal: React.FC<DspModalProps> = ({
  channel,
  allChannels,
  meter,
  onUpdate,
  onCopyToChannel,
  onClose,
}) => {
  const [selectedId, setSelectedId] = useState<string | null>(
    channel.dsp_chain[0]?.id ?? null
  );
  const [showAdd, setShowAdd] = useState(false);
  const [copyMenuOpen, setCopyMenuOpen] = useState(false);
  const [copyNodeId, setCopyNodeId] = useState<string | null>(null);
  const [copyNotice, setCopyNotice] = useState<string | null>(null);
  const gateMeterRef = useRef<HTMLDivElement>(null);
  const [draggingGateThr, setDraggingGateThr] = useState(false);

  const otherChannels = allChannels.filter((c) => c.id !== channel.id);

  const selectedNode =
    channel.dsp_chain.find((n) => n.id === selectedId) ?? channel.dsp_chain[0] ?? null;

  const updateNode = (nodeId: string, updater: (n: DspNodeConfig) => DspNodeConfig) => {
    const next = channel.dsp_chain.map((n) => (n.id === nodeId ? updater(n) : n));
    onUpdate({ ...channel, dsp_chain: next });
  };

  const moveNode = (idx: number, dir: -1 | 1) => {
    const target = idx + dir;
    if (target < 0 || target >= channel.dsp_chain.length) return;
    const next = [...channel.dsp_chain];
    const [item] = next.splice(idx, 1);
    next.splice(target, 0, item);
    onUpdate({ ...channel, dsp_chain: next });
  };

  const removeNode = (nodeId: string) => {
    const next = channel.dsp_chain.filter((n) => n.id !== nodeId);
    onUpdate({ ...channel, dsp_chain: next });
    if (selectedId === nodeId) {
      setSelectedId(next[0]?.id ?? null);
    }
  };

  const triggerCopy = (
    targetId: string,
    targetName: string,
    nodes: DspNodeConfig[],
    mode: "replace" | "append"
  ) => {
    onCopyToChannel(targetId, nodes, mode);
    setCopyMenuOpen(false);
    setCopyNodeId(null);
    setCopyNotice(`Copied to ${targetName}`);
    window.setTimeout(() => setCopyNotice(null), 2000);
  };

  const selectedGr = selectedNode
    ? meter?.dsp_gr_db[selectedNode.id] ?? 0
    : 0;

  const renderParams = (node: DspNodeConfig) => {
    const p = node.params;
    const setParams = (params: DspParams) =>
      updateNode(node.id, (n) => ({ ...n, params }));

    switch (p.type) {
      case "Gate": {
        const threshPct = dbToPercent(p.threshold_db, -60, 0);
        const lPct = dbToPercent(meter?.peak_l_db ?? -60, -60, 0);
        const rPct = dbToPercent(meter?.peak_r_db ?? -60, -60, 0);
        const grNorm = Math.min(100, (Math.abs(selectedGr) / 60) * 100);

        const updateGateThrFromY = (clientY: number) => {
          if (!gateMeterRef.current) return;
          const rect = gateMeterRef.current.getBoundingClientRect();
          const frac = Math.max(0, Math.min(1, (rect.bottom - clientY) / rect.height));
          setParams({
            ...p,
            threshold_db: Math.round((-60 + frac * 60) * 10) / 10,
          });
        };

        return (
          <div className="flex gap-6 h-full">
            {/* Flat Gate controls (NO Beginner/Intermediate/Advanced headers) */}
            <div className="flex-1 space-y-3.5 overflow-y-auto pr-2">
              <SliderRow
                label="Threshold"
                valueDisplay={`${p.threshold_db.toFixed(1)} dB`}
                value={p.threshold_db}
                min={-60}
                max={0}
                onChange={(v) => setParams({ ...p, threshold_db: v })}
              />
              <SliderRow
                label="Attack"
                valueDisplay={`${p.attack_ms.toFixed(0)} ms`}
                value={p.attack_ms}
                min={0.5}
                max={100}
                step={0.5}
                onChange={(v) => setParams({ ...p, attack_ms: v })}
              />
              <SliderRow
                label="Hold"
                valueDisplay={`${p.hold_ms.toFixed(0)} ms`}
                value={p.hold_ms}
                min={0}
                max={1000}
                step={5}
                onChange={(v) => setParams({ ...p, hold_ms: v })}
              />
              <SliderRow
                label="Release"
                valueDisplay={`${p.release_ms.toFixed(0)} ms`}
                value={p.release_ms}
                min={10}
                max={1500}
                step={5}
                onChange={(v) => setParams({ ...p, release_ms: v })}
              />
              <SliderRow
                label="Range"
                valueDisplay={`${p.range_db.toFixed(1)} dB`}
                value={p.range_db}
                min={-90}
                max={0}
                onChange={(v) => setParams({ ...p, range_db: v })}
              />
              <SliderRow
                label="Hysteresis"
                valueDisplay={`${p.hysteresis_db.toFixed(1)} dB`}
                value={p.hysteresis_db}
                min={0}
                max={18}
                onChange={(v) => setParams({ ...p, hysteresis_db: v })}
              />
              <div className="flex items-center justify-between pt-1">
                <span className="text-[11px] font-mono text-sf-text-muted">
                  DOWNWARD EXPANDER
                </span>
                <button
                  onClick={() =>
                    setParams({ ...p, downward_expander: !p.downward_expander })
                  }
                  className={`px-3 py-1 rounded-full text-[10px] font-mono transition duration-150 ease-sf-out active:scale-[0.95] ${
                    p.downward_expander
                      ? "bg-sf-accent text-sf-accent-fg font-bold"
                      : "bg-sf-glass-active text-sf-text-muted hover:text-sf-text"
                  }`}
                >
                  {p.downward_expander ? "ON" : "OFF"}
                </button>
              </div>
              <SliderRow
                label="Sidechain HP"
                valueDisplay={`${p.sidechain_hp_hz.toFixed(1)} Hz`}
                value={p.sidechain_hp_hz}
                min={20}
                max={1000}
                step={5}
                onChange={(v) => setParams({ ...p, sidechain_hp_hz: v })}
              />
              <SliderRow
                label="Sidechain LP"
                valueDisplay={`${p.sidechain_lp_hz.toFixed(0)} Hz`}
                value={p.sidechain_lp_hz}
                min={1500}
                max={20000}
                step={50}
                onChange={(v) => setParams({ ...p, sidechain_lp_hz: v })}
              />
              <div className="space-y-1 pt-1">
                <div className="flex justify-between text-[11px] font-mono">
                  <span className="text-sf-text-muted">SIDECHAIN INPUT</span>
                  <span className="text-sf-accent">
                    {p.sidechain_source_id
                      ? otherChannels.find((c) => c.id === p.sidechain_source_id)?.name ?? "Self"
                      : "Self"}
                  </span>
                </div>
                <select
                  value={p.sidechain_source_id ?? ""}
                  onChange={(e) =>
                    setParams({
                      ...p,
                      sidechain_source_id: e.target.value || null,
                    })
                  }
                  className="w-full bg-sf-input/85 text-[11px] font-mono text-sf-text rounded-lg px-2.5 py-1.5 focus:outline-none focus:ring-1 focus:ring-sf-accent/50 transition duration-150 ease-sf-out"
                >
                  <option value="">Self (Internal audio)</option>
                  {otherChannels.map((c) => (
                    <option key={c.id} value={c.id}>
                      External Key: {c.name}
                    </option>
                  ))}
                </select>
              </div>
            </div>

            {/* Live Draggable Gate L/R + GR Meter */}
            <div className="w-40 shrink-0 bg-sf-input/80 rounded-xl p-3 flex flex-col items-center">
              <div className="flex items-center gap-1.5 mb-2">
                <span
                  className={`w-2 h-2 rounded-full ${
                    meter?.gate_open ? "bg-sf-accent" : "bg-sf-glass-active"
                  }`}
                />
                <span className="text-[11px] font-mono tracking-widest text-sf-text-muted">
                  {meter?.gate_open ? "OPEN" : "CLOSED"}
                </span>
              </div>
              <div className="text-[10px] font-mono text-sf-warn mb-1 sf-tabular">
                {selectedGr.toFixed(1)} dB GR
              </div>
              <div
                ref={gateMeterRef}
                onPointerDown={(e) => {
                  e.currentTarget.setPointerCapture(e.pointerId);
                  setDraggingGateThr(true);
                  updateGateThrFromY(e.clientY);
                }}
                onPointerMove={(e) => {
                  if (!draggingGateThr || e.buttons !== 1) return;
                  updateGateThrFromY(e.clientY);
                }}
                onPointerUp={() => setDraggingGateThr(false)}
                title="Drag vertically to set Gate Threshold"
                className="relative flex-1 w-full flex justify-center gap-3 py-2 cursor-ns-resize select-none touch-none"
              >
                {/* L */}
                <div className="relative w-6 h-full bg-sf-glass rounded-md overflow-hidden">
                  <div
                    className="absolute bottom-0 left-0 right-0 bg-sf-accent transition-[height] duration-75"
                    style={{ height: `${lPct}%` }}
                  />
                  <div
                    style={{ bottom: `${threshPct}%` }}
                    className="absolute left-0 right-0 h-[2px] bg-sf-accent shadow-[0_0_6px_var(--sf-accent)]"
                  />
                </div>
                {/* R */}
                <div className="relative w-6 h-full bg-sf-glass rounded-md overflow-hidden">
                  <div
                    className="absolute bottom-0 left-0 right-0 bg-sf-accent transition-[height] duration-75"
                    style={{ height: `${rPct}%` }}
                  />
                  <div
                    style={{ bottom: `${threshPct}%` }}
                    className="absolute left-0 right-0 h-[2px] bg-sf-accent shadow-[0_0_6px_var(--sf-accent)]"
                  />
                </div>
                {/* GR */}
                <div className="relative w-4 h-full bg-sf-glass rounded-md overflow-hidden">
                  <div
                    className="absolute top-0 left-0 right-0 bg-sf-warn transition-[height] duration-75"
                    style={{ height: `${grNorm}%` }}
                  />
                </div>
              </div>
              <div className="flex justify-center gap-6 text-[10px] font-mono text-sf-text-muted mt-1">
                <span>L</span>
                <span>R</span>
                <span className="text-sf-warn">GR</span>
              </div>
            </div>
          </div>
        );
      }

      case "NoiseSuppression":
        return (
          <NoiseSuppressionEditor
            params={p}
            meter={meter}
            onChange={(next) => setParams(next)}
          />
        );

      case "Gain":
        return (
          <GainEditor
            params={p}
            meter={meter}
            onChange={(next) => setParams(next)}
          />
        );

      case "Compressor":
        return (
          <CompressorEditor
            params={p}
            allChannels={allChannels}
            currentChannelId={channel.id}
            meter={meter}
            grDb={selectedGr}
            onChange={(next) => setParams(next)}
          />
        );

      case "Limiter":
        return (
          <LimiterEditor
            params={p}
            meter={meter}
            grDb={selectedGr}
            onChange={(next) => setParams(next)}
          />
        );

      case "DeEsser":
        return (
          <DeEsserEditor
            params={p}
            meter={meter}
            grDb={selectedGr}
            onChange={(next) => setParams(next)}
          />
        );

      case "Saturator":
        return (
          <SaturatorEditor
            params={p}
            meter={meter}
            onChange={(next) => setParams(next)}
          />
        );

      case "Reverb":
        return (
          <ReverbEditor
            params={p}
            meter={meter}
            onChange={(next) => setParams(next)}
          />
        );

      case "Eq":
        return (
          <EqEditor
            hpfEnabled={p.hpf_enabled}
            hpfHz={p.hpf_hz}
            bands={p.bands}
            preSpectrum={meter?.pre_spectrum}
            postSpectrum={meter?.post_spectrum}
            onChange={(next) =>
              setParams({
                type: "Eq",
                hpf_enabled: next.hpf_enabled,
                hpf_hz: next.hpf_hz,
                bands: next.bands,
              })
            }
          />
        );
    }
  };

  return (
    <div className="fixed inset-0 bg-black/65 backdrop-blur-md z-40 flex items-center justify-center p-4">
      <div className="w-full max-w-5xl h-[84vh] sf-fluid-panel rounded-2xl flex flex-col overflow-hidden">
        {/* Modal Header */}
        <div className="px-5 py-3 border-b border-white/[0.06] flex items-center justify-between gap-3 relative">
          <div className="flex items-center gap-3">
            <div className="w-1 h-4 bg-sf-accent rounded-full" />
            <span className="text-xs font-mono font-bold tracking-wider text-sf-text">
              {channel.name} — DSP RACK
            </span>
            {copyNotice && (
              <span className="flex items-center gap-1 px-2 py-0.5 rounded-md bg-sf-accent/15 text-sf-accent text-[10px] font-mono">
                <Check className="w-3 h-3" /> {copyNotice}
              </span>
            )}
          </div>

          <div className="flex items-center gap-2">
            {/* Copy Entire Rack To Another Strip */}
            {channel.dsp_chain.length > 0 && otherChannels.length > 0 && (
              <div className="relative">
                <button
                  onClick={() => {
                    setCopyNodeId(null);
                    setCopyMenuOpen((v) => !v);
                  }}
                  className="flex items-center gap-1.5 px-3 py-1 rounded-lg text-[10px] font-mono bg-sf-glass hover:bg-sf-glass-hover active:scale-[0.97] text-sf-text hover:text-sf-secondary transition duration-150 ease-sf-out"
                  title="Copy all effects in this rack to another input channel"
                >
                  <Copy className="w-3 h-3 text-sf-secondary" />
                  <span>COPY RACK TO...</span>
                </button>

                {copyMenuOpen && (
                  <div className="absolute right-0 top-full mt-1.5 w-64 sf-fluid-panel rounded-xl z-50 p-2 space-y-1">
                    <div className="px-2 py-1 text-[9px] font-mono text-sf-text-muted border-b border-white/[0.06] sf-tabular">
                      COPY ALL {channel.dsp_chain.length} EFFECTS TO:
                    </div>
                    {otherChannels.map((target) => (
                      <div
                        key={target.id}
                        className="flex items-center justify-between gap-2 px-2 py-1.5 rounded-lg hover:bg-sf-glass-hover text-[11px] transition duration-150 ease-sf-out"
                      >
                        <span className="text-sf-text font-mono truncate">
                          {target.name}
                        </span>
                        <div className="flex items-center gap-1 shrink-0">
                          <button
                            onClick={() =>
                              triggerCopy(
                                target.id,
                                target.name,
                                channel.dsp_chain,
                                "replace"
                              )
                            }
                            className="px-2 py-0.5 rounded-md bg-sf-secondary/15 hover:bg-sf-secondary text-sf-secondary hover:text-sf-secondary-fg text-[9px] font-mono font-bold transition duration-150 ease-sf-out"
                          >
                            Replace
                          </button>
                          <button
                            onClick={() =>
                              triggerCopy(
                                target.id,
                                target.name,
                                channel.dsp_chain,
                                "append"
                              )
                            }
                            className="px-2 py-0.5 rounded-md bg-sf-accent/15 hover:bg-sf-accent text-sf-accent hover:text-sf-accent-fg text-[9px] font-mono font-bold transition duration-150 ease-sf-out"
                          >
                            Append
                          </button>
                        </div>
                      </div>
                    ))}
                  </div>
                )}
              </div>
            )}

            <button
              onClick={() =>
                onUpdate({ ...channel, fx_enabled: !channel.fx_enabled })
              }
              className={`px-3 py-1 rounded-lg text-[10px] font-mono transition duration-150 ease-sf-out active:scale-[0.97] ${
                channel.fx_enabled
                  ? "bg-sf-accent/15 text-sf-accent ring-1 ring-sf-accent/35"
                  : "bg-sf-danger/15 text-sf-danger ring-1 ring-sf-danger/35"
              }`}
            >
              {channel.fx_enabled ? "FX ACTIVE" : "RACK BYPASSED"}
            </button>
            <button
              onClick={onClose}
              className="p-1.5 rounded-lg text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-hover transition duration-150 ease-sf-out active:scale-[0.97]"
            >
              <X className="w-4 h-4" />
            </button>
          </div>
        </div>

        {/* Body */}
        <div className="flex-1 flex min-h-0">
          {/* Left DSP Chain Sidebar */}
          <div className="w-[272px] shrink-0 border-r border-white/[0.06] bg-white/[0.015] p-3 flex flex-col justify-between">
            <div className="space-y-1.5 overflow-y-auto sf-no-scrollbar pr-0.5">
              {channel.dsp_chain.length === 0 && (
                <div className="text-xs text-sf-text-dim text-center py-8">
                  No DSP nodes yet. Add one below.
                </div>
              )}
              {channel.dsp_chain.map((node, idx) => {
                const isSel = selectedNode?.id === node.id;
                return (
                  <div key={node.id} className="relative">
                    <div
                      onClick={() => setSelectedId(node.id)}
                      className={`p-2.5 rounded-xl cursor-pointer flex items-center justify-between gap-1.5 transition duration-150 ease-sf-out ${
                        isSel
                          ? "bg-sf-accent/12 ring-1 ring-sf-accent/40"
                          : "bg-sf-glass hover:bg-sf-glass-hover"
                      }`}
                    >
                      <div className="flex items-center gap-1.5 min-w-0">
                        <div className="flex flex-col">
                          <button
                            onClick={(e) => {
                              e.stopPropagation();
                              moveNode(idx, -1);
                            }}
                            className="text-sf-text-dim hover:text-sf-text transition duration-150 ease-sf-out"
                          >
                            <ArrowUp className="w-2.5 h-2.5" />
                          </button>
                          <button
                            onClick={(e) => {
                              e.stopPropagation();
                              moveNode(idx, 1);
                            }}
                            className="text-sf-text-dim hover:text-sf-text transition duration-150 ease-sf-out"
                          >
                            <ArrowDown className="w-2.5 h-2.5" />
                          </button>
                        </div>
                        <span
                          className={`text-[11px] font-mono font-semibold truncate ${
                            node.bypassed ? "text-sf-text-dim line-through" : "text-sf-text"
                          }`}
                        >
                          {nodeLabel(node.kind)}
                        </span>
                      </div>

                      <div className="flex items-center gap-1 shrink-0">
                        {otherChannels.length > 0 && (
                          <button
                            onClick={(e) => {
                              e.stopPropagation();
                              setCopyMenuOpen(false);
                              setCopyNodeId((prev) =>
                                prev === node.id ? null : node.id
                              );
                            }}
                            className="p-1 rounded-md text-sf-text-dim hover:text-sf-secondary hover:bg-sf-glass-active transition duration-150 ease-sf-out"
                            title="Copy this effect to another rack"
                          >
                            <Copy className="w-3 h-3" />
                          </button>
                        )}
                        <button
                          onClick={(e) => {
                            e.stopPropagation();
                            updateNode(node.id, (n) => ({
                              ...n,
                              bypassed: !n.bypassed,
                            }));
                          }}
                          className={`px-1.5 py-0.5 rounded-md text-[9px] font-mono transition duration-150 ease-sf-out ${
                            node.bypassed
                              ? "bg-sf-warn/20 text-sf-warn ring-1 ring-sf-warn/40"
                              : "bg-sf-glass-active text-sf-text-muted hover:text-sf-text"
                          }`}
                        >
                          BYP
                        </button>
                        <button
                          onClick={(e) => {
                            e.stopPropagation();
                            removeNode(node.id);
                          }}
                          className="p-1 rounded-md text-sf-text-dim hover:text-sf-danger hover:bg-sf-danger/10 transition duration-150 ease-sf-out"
                        >
                          <Trash2 className="w-3.5 h-3.5" />
                        </button>
                      </div>
                    </div>

                    {copyNodeId === node.id && (
                      <div className="mt-1 bg-sf-input/90 rounded-xl p-2 space-y-1.5 z-30 ring-1 ring-sf-rim">
                        <div className="text-[9px] font-mono text-sf-text-muted">
                          SEND {nodeLabel(node.kind)} TO:
                        </div>
                        <div className="flex flex-wrap gap-1">
                          {otherChannels.map((t) => (
                            <button
                              key={t.id}
                              onClick={() =>
                                triggerCopy(t.id, t.name, [node], "append")
                              }
                              className="px-2 py-0.5 rounded-md bg-sf-glass hover:bg-sf-secondary text-sf-text hover:text-sf-secondary-fg text-[10px] font-mono transition duration-150 ease-sf-out"
                            >
                              + {t.name}
                            </button>
                          ))}
                        </div>
                      </div>
                    )}
                  </div>
                );
              })}
            </div>

            <button
              onClick={() => setShowAdd(true)}
              className="mt-3 w-full py-2.5 rounded-xl bg-sf-glass hover:bg-sf-glass-hover hover:ring-1 hover:ring-sf-accent/40 active:scale-[0.985] text-[11px] font-mono text-sf-text-muted hover:text-sf-accent flex items-center justify-center gap-1.5 transition duration-150 ease-sf-out"
            >
              <Plus className="w-3.5 h-3.5" />
              <span>ADD NODE</span>
            </button>
          </div>

          {/* Right Inspector */}
          <div className="flex-1 p-6 overflow-y-auto sf-no-scrollbar min-h-0">
            {selectedNode ? (
              <div className="h-full flex flex-col">
                <div className="text-base font-bold tracking-wide text-sf-text mb-4">
                  {nodeLabel(selectedNode.kind)}
                </div>
                <div className="flex-1 min-h-0">{renderParams(selectedNode)}</div>
              </div>
            ) : (
              <div className="h-full flex items-center justify-center text-sm text-sf-text-dim">
                Select or add a DSP node to configure effects.
              </div>
            )}
          </div>
        </div>
      </div>

      {showAdd && (
        <AddNodeModal
          onAdd={(node) => {
            onUpdate({ ...channel, dsp_chain: [...channel.dsp_chain, node] });
            setSelectedId(node.id);
          }}
          onClose={() => setShowAdd(false)}
        />
      )}
    </div>
  );
};
