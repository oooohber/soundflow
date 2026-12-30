import React, { useState } from "react";
import { ChannelMeter, DspParams } from "../types/mixer";
import { dbToPercent } from "../utils/dspMath";

type DeEsserParams = Extract<DspParams, { type: "DeEsser" }>;

interface DeEsserEditorProps {
  params: DeEsserParams;
  meter?: ChannelMeter;
  grDb: number;
  onChange: (next: DeEsserParams) => void;
}

const MIN_F = 1500;
const MAX_F = 14000;

export const DeEsserEditor: React.FC<DeEsserEditorProps> = ({
  params,
  meter,
  grDb,
  onChange,
}) => {
  const [dragging, setDragging] = useState(false);

  const active = grDb < -0.2;
  const lPct = dbToPercent(meter?.peak_l_db ?? -60, -60, 0);
  const rPct = dbToPercent(meter?.peak_r_db ?? -60, -60, 0);
  const thrPct = dbToPercent(params.threshold_db, -48, 0);
  const grNorm = Math.min(100, (Math.abs(grDb) / 24) * 100);

  const W = 230;
  const H = 120;
  const freqToX = (f: number) =>
    ((Math.log10(Math.max(MIN_F, Math.min(MAX_F, f)) / MIN_F)) /
      Math.log10(MAX_F / MIN_F)) *
    W;
  const xToFreq = (x: number) =>
    MIN_F * Math.pow(MAX_F / MIN_F, Math.max(0, Math.min(1, x / W)));

  const centerX = freqToX(params.freq_hz);
  const bandHalfW = 24;
  const thrY = H - ((params.threshold_db + 48) / 48) * H;
  const cutDepthH = (Math.abs(params.range_db) / 24) * 28;

  const handleDrag = (e: React.PointerEvent<SVGSVGElement>) => {
    if (!dragging || e.buttons !== 1) return;
    const rect = e.currentTarget.getBoundingClientRect();
    const rx = ((e.clientX - rect.left) / rect.width) * W;
    const ry = ((e.clientY - rect.top) / rect.height) * H;
    const freq = Math.round(Math.max(3000, Math.min(11000, xToFreq(rx))) / 50) * 50;
    const thr = Math.round((-48 + (1 - Math.max(0, Math.min(1, ry / H))) * 48) * 10) / 10;
    onChange({ ...params, freq_hz: freq, threshold_db: thr });
  };

  return (
    <div className="flex flex-col lg:flex-row gap-6 h-full">
      <div className="flex-1 space-y-4 overflow-y-auto sf-no-scrollbar pr-2">
        <div className="space-y-1">
          <div className="flex justify-between text-[11px] font-mono">
            <span className="text-sf-text-muted">CENTER FREQUENCY</span>
            <span className="text-sf-text sf-tabular">{params.freq_hz.toFixed(0)} Hz</span>
          </div>
          <input
            type="range"
            min={3000}
            max={11000}
            step={50}
            value={params.freq_hz}
            onChange={(e) => onChange({ ...params, freq_hz: parseFloat(e.target.value) })}
            className="w-full accent-[var(--sf-warn)] h-1.5 bg-sf-glass-active rounded-full cursor-pointer"
          />
        </div>

        <div className="space-y-1">
          <div className="flex justify-between text-[11px] font-mono">
            <span className="text-sf-text-muted">THRESHOLD</span>
            <span className="text-sf-text sf-tabular">{params.threshold_db.toFixed(1)} dB</span>
          </div>
          <input
            type="range"
            min={-48}
            max={0}
            step={0.2}
            value={params.threshold_db}
            onChange={(e) => onChange({ ...params, threshold_db: parseFloat(e.target.value) })}
            className="w-full accent-[var(--sf-warn)] h-1.5 bg-sf-glass-active rounded-full cursor-pointer"
          />
        </div>

        <div className="space-y-1">
          <div className="flex justify-between text-[11px] font-mono">
            <span className="text-sf-text-muted">MAX REDUCTION</span>
            <span className="text-sf-text sf-tabular">{params.range_db.toFixed(1)} dB</span>
          </div>
          <input
            type="range"
            min={-24}
            max={0}
            step={0.2}
            value={params.range_db}
            onChange={(e) => onChange({ ...params, range_db: parseFloat(e.target.value) })}
            className="w-full accent-[var(--sf-warn)] h-1.5 bg-sf-glass-active rounded-full cursor-pointer"
          />
        </div>
      </div>

      {/* Right Visual Panel */}
      <div className="w-full lg:w-[240px] shrink-0 bg-sf-input/80 rounded-2xl p-3 flex flex-col gap-3">
        <div className="flex items-center justify-between">
          <div className="flex items-center gap-1.5">
            <span
              className={`w-2 h-2 rounded-full ${
                active ? "bg-sf-warn shadow-[0_0_8px_var(--sf-warn)]" : "bg-sf-glass-active"
              }`}
            />
            <span className="text-[10px] font-mono tracking-widest text-sf-text-muted">
              {active ? "TAMING S" : "IDLE"}
            </span>
          </div>
          <span className="text-[10px] font-mono text-sf-warn sf-tabular">
            {grDb.toFixed(1)} dB GR
          </span>
        </div>

        {/* Sibilance Band Drag Box */}
        <div className="bg-sf-bg/70 rounded-xl p-2">
          <div className="text-[9px] font-mono text-sf-text-muted mb-1">
            SIBILANCE TARGET BAND
          </div>
          <svg
            viewBox={`0 0 ${W} ${H}`}
            onPointerDown={(e) => {
              e.currentTarget.setPointerCapture(e.pointerId);
              setDragging(true);
            }}
            onPointerMove={handleDrag}
            onPointerUp={() => setDragging(false)}
            className="w-full h-28 cursor-grab touch-none"
          >
            <rect
              x={centerX - bandHalfW}
              y={0}
              width={bandHalfW * 2}
              height={H}
              fill="var(--sf-warn)"
              fillOpacity={0.14}
            />
            <line
              x1={0}
              y1={thrY}
              x2={W}
              y2={thrY}
              stroke="var(--sf-warn)"
              strokeOpacity={0.65}
              strokeDasharray="3 3"
            />
            {/* Dynamic attenuation dip curve */}
            <path
              d={`M 0,${H * 0.35} L ${Math.max(0, centerX - bandHalfW)},${H * 0.35} Q ${centerX},${H * 0.35 + cutDepthH + Math.abs(grDb) * 1.4} ${Math.min(W, centerX + bandHalfW)},${H * 0.35} L ${W},${H * 0.35}`}
              fill="none"
              stroke="var(--sf-warn)"
              strokeWidth="2.2"
            />
            <circle cx={centerX} cy={thrY} r={4.5} fill="var(--sf-warn)" stroke="var(--sf-input)" strokeWidth={1.5} />
          </svg>
          <div className="flex justify-between text-[8px] font-mono text-sf-text-dim mt-1 sf-tabular">
            <span>2k</span>
            <span>4k</span>
            <span>6.5k</span>
            <span>10k</span>
          </div>
        </div>

        {/* L/R + GR Meter */}
        <div className="flex-1 min-h-[110px] flex justify-center gap-3 px-4 relative">
          <div className="relative w-6 h-full bg-sf-glass rounded-md overflow-hidden">
            <div
              className="absolute bottom-0 left-0 right-0 bg-sf-accent transition-[height] duration-75"
              style={{ height: `${lPct}%` }}
            />
            <div
              style={{ bottom: `${thrPct}%` }}
              className="absolute left-0 right-0 h-[1.5px] bg-sf-warn"
            />
          </div>
          <div className="relative w-6 h-full bg-sf-glass rounded-md overflow-hidden">
            <div
              className="absolute bottom-0 left-0 right-0 bg-sf-accent transition-[height] duration-75"
              style={{ height: `${rPct}%` }}
            />
            <div
              style={{ bottom: `${thrPct}%` }}
              className="absolute left-0 right-0 h-[1.5px] bg-sf-warn"
            />
          </div>
          <div className="relative w-4 h-full bg-sf-glass rounded-md overflow-hidden">
            <div
              className="absolute top-0 left-0 right-0 bg-sf-warn transition-[height] duration-75"
              style={{ height: `${grNorm}%` }}
            />
          </div>
        </div>
        <div className="flex justify-center gap-6 text-[9px] font-mono text-sf-text-muted">
          <span>L</span>
          <span>R</span>
          <span className="text-sf-warn">S-GR</span>
        </div>
      </div>
    </div>
  );
};
