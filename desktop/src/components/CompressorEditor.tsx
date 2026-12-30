import React, { useRef, useState } from "react";
import { ChannelMeter, ChannelStripConfig, DspParams } from "../types/mixer";
import { dbToPercent, evalCompressorTransferDb } from "../utils/dspMath";

type CompressorParams = Extract<DspParams, { type: "Compressor" }>;

interface CompressorEditorProps {
  params: CompressorParams;
  allChannels: ChannelStripConfig[];
  currentChannelId: string;
  meter?: ChannelMeter;
  grDb: number;
  onChange: (next: CompressorParams) => void;
}

const MIN_FREQ = 20;
const MAX_FREQ = 20000;

export const CompressorEditor: React.FC<CompressorEditorProps> = ({
  params,
  allChannels,
  currentChannelId,
  meter,
  grDb,
  onChange,
}) => {
  const meterRef = useRef<HTMLDivElement>(null);
  const [draggingMeterThr, setDraggingMeterThr] = useState(false);
  const [draggingCurve, setDraggingCurve] = useState(false);

  const scHp = params.sidechain_hp_hz ?? 20;
  const scLp = params.sidechain_lp_hz ?? 20000;
  const scId = params.sidechain_source_id ?? null;
  const otherChannels = allChannels.filter((c) => c.id !== currentChannelId);
  const extKeyChannel = scId ? allChannels.find((c) => c.id === scId) : undefined;
  const isCompressing = grDb < -0.3;

  const threshPct = dbToPercent(params.threshold_db, -60, 0);
  const kneeHalf = params.knee_db * 0.5;
  const kneeTopPct = dbToPercent(Math.min(0, params.threshold_db + kneeHalf), -60, 0);
  const kneeBotPct = dbToPercent(Math.max(-60, params.threshold_db - kneeHalf), -60, 0);
  const lPct = dbToPercent(meter?.peak_l_db ?? -60, -60, 0);
  const rPct = dbToPercent(meter?.peak_r_db ?? -60, -60, 0);
  const grNorm = Math.min(100, (Math.abs(grDb) / 36) * 100);

  const updateThrFromMeter = (clientY: number) => {
    if (!meterRef.current) return;
    const rect = meterRef.current.getBoundingClientRect();
    const frac = Math.max(0, Math.min(1, (rect.bottom - clientY) / rect.height));
    onChange({
      ...params,
      threshold_db: Math.round((-60 + frac * 60) * 10) / 10,
    });
  };

  // Transfer curve points (-60..0 dB)
  const C_SIZE = 150;
  const pad = 12;
  const plot = C_SIZE - pad * 2;
  const dbToC = (db: number) => ((db + 60) / 60) * plot;
  const curvePts: string[] = [];
  for (let i = 0; i <= 60; i++) {
    const inDb = -60 + i;
    const outDb = evalCompressorTransferDb(inDb, params.threshold_db, params.ratio, params.knee_db);
    const x = pad + dbToC(inDb);
    const y = pad + plot - dbToC(outDb);
    curvePts.push(`${x.toFixed(1)},${y.toFixed(1)}`);
  }
  const thrX = pad + dbToC(params.threshold_db);
  const thrY = pad + plot - dbToC(evalCompressorTransferDb(params.threshold_db, params.threshold_db, params.ratio, params.knee_db));

  // Sidechain detection band %
  const hpFrac =
    Math.log10(Math.max(MIN_FREQ, Math.min(MAX_FREQ, scHp)) / MIN_FREQ) /
    Math.log10(MAX_FREQ / MIN_FREQ);
  const lpFrac =
    Math.log10(Math.max(MIN_FREQ, Math.min(MAX_FREQ, scLp)) / MIN_FREQ) /
    Math.log10(MAX_FREQ / MIN_FREQ);

  return (
    <div className="flex flex-col lg:flex-row gap-6 h-full">
      {/* Left: Flat Controls (NO Beginner/Intermediate/Advanced headers) */}
      <div className="flex-1 space-y-3.5 overflow-y-auto sf-no-scrollbar pr-2">
        <div className="space-y-1">
          <div className="flex justify-between text-[11px] font-mono">
            <span className="text-sf-text-muted">THRESHOLD</span>
            <span className="text-sf-text sf-tabular">{params.threshold_db.toFixed(1)} dB</span>
          </div>
          <input
            type="range"
            min={-60}
            max={0}
            step={0.2}
            value={params.threshold_db}
            onChange={(e) => onChange({ ...params, threshold_db: parseFloat(e.target.value) })}
            className="w-full accent-[var(--sf-tertiary)] h-1.5 bg-sf-glass-active rounded-full cursor-pointer"
          />
        </div>

        <div className="space-y-1">
          <div className="flex justify-between text-[11px] font-mono">
            <span className="text-sf-text-muted">RATIO</span>
            <span className="text-sf-text sf-tabular">{params.ratio.toFixed(1)}:1</span>
          </div>
          <input
            type="range"
            min={1}
            max={20}
            step={0.1}
            value={params.ratio}
            onChange={(e) => onChange({ ...params, ratio: parseFloat(e.target.value) })}
            className="w-full accent-[var(--sf-tertiary)] h-1.5 bg-sf-glass-active rounded-full cursor-pointer"
          />
        </div>

        <div className="space-y-1">
          <div className="flex justify-between text-[11px] font-mono">
            <span className="text-sf-text-muted">ATTACK</span>
            <span className="text-sf-text sf-tabular">{params.attack_ms.toFixed(1)} ms</span>
          </div>
          <input
            type="range"
            min={0.5}
            max={100}
            step={0.5}
            value={params.attack_ms}
            onChange={(e) => onChange({ ...params, attack_ms: parseFloat(e.target.value) })}
            className="w-full accent-[var(--sf-tertiary)] h-1.5 bg-sf-glass-active rounded-full cursor-pointer"
          />
        </div>

        <div className="space-y-1">
          <div className="flex justify-between text-[11px] font-mono">
            <span className="text-sf-text-muted">RELEASE</span>
            <span className="text-sf-text sf-tabular">{params.release_ms.toFixed(0)} ms</span>
          </div>
          <input
            type="range"
            min={10}
            max={1000}
            step={5}
            value={params.release_ms}
            onChange={(e) => onChange({ ...params, release_ms: parseFloat(e.target.value) })}
            className="w-full accent-[var(--sf-tertiary)] h-1.5 bg-sf-glass-active rounded-full cursor-pointer"
          />
        </div>

        <div className="space-y-1">
          <div className="flex justify-between text-[11px] font-mono">
            <span className="text-sf-text-muted">KNEE</span>
            <span className="text-sf-text sf-tabular">{params.knee_db.toFixed(1)} dB</span>
          </div>
          <input
            type="range"
            min={0}
            max={24}
            step={0.5}
            value={params.knee_db}
            onChange={(e) => onChange({ ...params, knee_db: parseFloat(e.target.value) })}
            className="w-full accent-[var(--sf-tertiary)] h-1.5 bg-sf-glass-active rounded-full cursor-pointer"
          />
        </div>

        <div className="space-y-1">
          <div className="flex justify-between text-[11px] font-mono">
            <span className="text-sf-text-muted">MAKEUP GAIN</span>
            <div className="flex items-center gap-2">
              <button
                onClick={() => onChange({ ...params, auto_makeup: !params.auto_makeup })}
                className={`px-2 py-0.5 rounded-md text-[9px] transition duration-150 ease-sf-out active:scale-[0.95] ${
                  params.auto_makeup
                    ? "bg-sf-tertiary text-sf-tertiary-fg font-bold"
                    : "bg-sf-glass-active text-sf-text-muted hover:text-sf-text"
                }`}
              >
                AUTO
              </button>
              <span className="text-sf-text sf-tabular">{params.makeup_db.toFixed(1)} dB</span>
            </div>
          </div>
          <input
            type="range"
            min={-6}
            max={24}
            step={0.2}
            value={params.makeup_db}
            onChange={(e) => onChange({ ...params, makeup_db: parseFloat(e.target.value) })}
            className="w-full accent-[var(--sf-tertiary)] h-1.5 bg-sf-glass-active rounded-full cursor-pointer"
          />
        </div>

        <div className="space-y-1">
          <div className="flex justify-between text-[11px] font-mono">
            <span className="text-sf-text-muted">SIDECHAIN HP</span>
            <span className="text-sf-text sf-tabular">{scHp.toFixed(0)} Hz</span>
          </div>
          <input
            type="range"
            min={20}
            max={2000}
            step={5}
            value={scHp}
            onChange={(e) => onChange({ ...params, sidechain_hp_hz: parseFloat(e.target.value) })}
            className="w-full accent-[var(--sf-tertiary)] h-1.5 bg-sf-glass-active rounded-full cursor-pointer"
          />
        </div>

        <div className="space-y-1">
          <div className="flex justify-between text-[11px] font-mono">
            <span className="text-sf-text-muted">SIDECHAIN LP</span>
            <span className="text-sf-text sf-tabular">{scLp.toFixed(0)} Hz</span>
          </div>
          <input
            type="range"
            min={1000}
            max={20000}
            step={50}
            value={scLp}
            onChange={(e) => onChange({ ...params, sidechain_lp_hz: parseFloat(e.target.value) })}
            className="w-full accent-[var(--sf-tertiary)] h-1.5 bg-sf-glass-active rounded-full cursor-pointer"
          />
        </div>

        <div className="space-y-1 pt-1">
          <div className="flex justify-between text-[11px] font-mono">
            <span className="text-sf-text-muted">SIDECHAIN INPUT (DUCKING)</span>
            <span className="text-sf-secondary">
              {extKeyChannel ? extKeyChannel.name : "Self"}
            </span>
          </div>
          <select
            value={scId ?? ""}
            onChange={(e) =>
              onChange({
                ...params,
                sidechain_source_id: e.target.value || null,
              })
            }
            className="w-full bg-sf-input/85 text-[11px] font-mono text-sf-text rounded-lg px-2.5 py-1.5 focus:outline-none focus:ring-1 focus:ring-sf-secondary/50 transition duration-150 ease-sf-out"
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

      {/* Right: L/R + GR Meter with draggable THR/KNEE + Interactive Transfer Curve + Detection Band */}
      <div className="w-full lg:w-[220px] shrink-0 bg-sf-input/80 rounded-2xl p-3 flex flex-col gap-3">
        {/* Status header */}
        <div className="flex flex-col items-center">
          <div className="flex items-center gap-1.5">
            <span
              className={`w-2 h-2 rounded-full ${
                isCompressing
                  ? "bg-sf-tertiary shadow-[0_0_8px_var(--sf-tertiary)]"
                  : "bg-sf-glass-active"
              }`}
            />
            <span className="text-[11px] font-mono tracking-widest text-sf-text-muted">
              {isCompressing ? "COMPRESSING" : "PASSING"}
            </span>
          </div>
          <div className="text-[10px] font-mono text-sf-warn mt-0.5 sf-tabular">
            {grDb.toFixed(1)} dB GR
          </div>
          {extKeyChannel && (
            <div className="mt-1 px-2 py-0.5 rounded-md bg-sf-secondary/15 text-[9px] font-mono text-sf-secondary">
              EXT KEY: {extKeyChannel.name}
            </div>
          )}
        </div>

        {/* Interactive L/R + GR Meter */}
        <div
          ref={meterRef}
          onPointerDown={(e) => {
            e.currentTarget.setPointerCapture(e.pointerId);
            setDraggingMeterThr(true);
            updateThrFromMeter(e.clientY);
          }}
          onPointerMove={(e) => {
            if (!draggingMeterThr || e.buttons !== 1) return;
            updateThrFromMeter(e.clientY);
          }}
          onPointerUp={() => setDraggingMeterThr(false)}
          title="Drag vertically to set Threshold"
          className="relative flex-1 min-h-[155px] flex justify-center gap-3 px-4 cursor-ns-resize select-none touch-none"
        >
          {/* Knee band */}
          <div
            style={{
              bottom: `${kneeBotPct}%`,
              height: `${Math.max(1, kneeTopPct - kneeBotPct)}%`,
            }}
            className="absolute left-3 right-12 bg-sf-tertiary/15 border-y border-sf-tertiary/25 pointer-events-none"
          />

          {/* L */}
          <div className="relative w-7 h-full bg-sf-glass rounded-md overflow-hidden">
            <div
              className="absolute bottom-0 left-0 right-0 bg-sf-tertiary transition-[height] duration-75"
              style={{ height: `${lPct}%` }}
            />
          </div>
          {/* R */}
          <div className="relative w-7 h-full bg-sf-glass rounded-md overflow-hidden">
            <div
              className="absolute bottom-0 left-0 right-0 bg-sf-tertiary transition-[height] duration-75"
              style={{ height: `${rPct}%` }}
            />
          </div>
          {/* GR */}
          <div className="relative w-4 h-full bg-sf-glass rounded-md overflow-hidden">
            <div
              className="absolute top-0 left-0 right-0 bg-sf-warn transition-[height] duration-75"
              style={{ height: `${grNorm}%` }}
            />
          </div>

          {/* Threshold line */}
          <div
            style={{ bottom: `${threshPct}%` }}
            className="absolute left-2 right-2 h-[2px] bg-sf-tertiary shadow-[0_0_8px_var(--sf-tertiary)] pointer-events-none flex items-center justify-end"
          >
            <span className="text-[8px] font-mono text-sf-tertiary bg-sf-input px-1 -translate-y-2 rounded-sm">
              THR
            </span>
          </div>
        </div>

        <div className="flex justify-center gap-7 text-[10px] font-mono text-sf-text-muted">
          <span>L</span>
          <span>R</span>
          <span className="text-sf-warn">GR</span>
        </div>

        {/* Interactive Transfer Curve */}
        <div className="bg-sf-bg/70 rounded-xl p-1.5">
          <svg
            viewBox={`0 0 ${C_SIZE} ${C_SIZE}`}
            onPointerDown={(e) => {
              e.currentTarget.setPointerCapture(e.pointerId);
              setDraggingCurve(true);
            }}
            onPointerMove={(e) => {
              if (!draggingCurve || e.buttons !== 1) return;
              const rect = e.currentTarget.getBoundingClientRect();
              const fx = Math.max(0, Math.min(1, (e.clientX - rect.left) / rect.width));
              const newThr = Math.round((-60 + fx * 60) * 10) / 10;
              onChange({ ...params, threshold_db: newThr });
            }}
            onPointerUp={() => setDraggingCurve(false)}
            onWheel={(e) => {
              e.preventDefault();
              const delta = e.deltaY < 0 ? 0.5 : -0.5;
              onChange({
                ...params,
                ratio: Math.round(Math.max(1, Math.min(20, params.ratio + delta)) * 10) / 10,
              });
            }}
            className="w-full h-32 cursor-crosshair touch-none"
          >
            <line
              x1={pad}
              y1={pad + plot}
              x2={pad + plot}
              y2={pad}
              stroke="var(--sf-border-strong)"
              strokeDasharray="3 3"
            />
            <line
              x1={thrX}
              y1={pad}
              x2={thrX}
              y2={pad + plot}
              stroke="var(--sf-tertiary)"
              strokeOpacity="0.35"
              strokeDasharray="2 2"
            />
            <line
              x1={pad}
              y1={thrY}
              x2={pad + plot}
              y2={thrY}
              stroke="var(--sf-tertiary)"
              strokeOpacity="0.35"
              strokeDasharray="2 2"
            />
            <polyline
              fill="none"
              stroke="var(--sf-tertiary)"
              strokeWidth="2.2"
              points={curvePts.join(" ")}
            />
            <circle cx={thrX} cy={thrY} r={4} fill="var(--sf-tertiary)" stroke="var(--sf-input)" strokeWidth={1.5} />
          </svg>
        </div>

        {/* Sidechain Detection Band */}
        <div>
          <div className="text-[9px] font-mono text-sf-text-muted mb-1">
            DETECTION BAND
          </div>
          <div className="relative h-3.5 bg-sf-glass rounded-md overflow-hidden">
            <div
              className="absolute top-0 bottom-0 bg-sf-secondary/30 border-x border-sf-secondary"
              style={{
                left: `${Math.min(hpFrac, lpFrac) * 100}%`,
                width: `${Math.max(2, (Math.max(hpFrac, lpFrac) - Math.min(hpFrac, lpFrac)) * 100)}%`,
              }}
            />
          </div>
          <div className="flex justify-between text-[8px] font-mono text-sf-text-dim mt-0.5">
            <span>20</span>
            <span>100</span>
            <span>1k</span>
            <span>10k</span>
          </div>
        </div>
      </div>
    </div>
  );
};
