import React, { useRef, useState } from "react";
import { ChannelMeter, DspParams } from "../types/mixer";
import { dbToPercent } from "../utils/dspMath";

type LimiterParams = Extract<DspParams, { type: "Limiter" }>;

interface LimiterEditorProps {
  params: LimiterParams;
  meter?: ChannelMeter;
  grDb: number;
  onChange: (next: LimiterParams) => void;
}

export const LimiterEditor: React.FC<LimiterEditorProps> = ({
  params,
  meter,
  grDb,
  onChange,
}) => {
  const meterRef = useRef<HTMLDivElement>(null);
  const [draggingCeiling, setDraggingCeiling] = useState(false);

  const isLimiting = grDb < -0.2;
  const ceilPct = dbToPercent(params.ceiling_db, -24, 0);
  const lPct = dbToPercent(meter?.peak_l_db ?? -60, -24, 0);
  const rPct = dbToPercent(meter?.peak_r_db ?? -60, -24, 0);
  const grNorm = Math.min(100, (Math.abs(grDb) / 24) * 100);

  const updateCeilingFromY = (clientY: number) => {
    if (!meterRef.current) return;
    const rect = meterRef.current.getBoundingClientRect();
    const frac = Math.max(0, Math.min(1, (rect.bottom - clientY) / rect.height));
    onChange({
      ...params,
      ceiling_db: Math.round((-24 + frac * 24) * 10) / 10,
    });
  };

  // Brickwall transfer curve (-24..0 dB)
  const C = 140;
  const pad = 12;
  const plot = C - pad * 2;
  const toC = (db: number) => ((db + 24) / 24) * plot;
  const ceilX = pad + toC(Math.max(-24, params.ceiling_db));
  const ceilY = pad + plot - toC(Math.max(-24, params.ceiling_db));
  const curvePts = `${pad},${pad + plot} ${ceilX.toFixed(1)},${ceilY.toFixed(1)} ${pad + plot},${ceilY.toFixed(1)}`;

  return (
    <div className="flex flex-col lg:flex-row gap-6 h-full">
      <div className="flex-1 space-y-4 overflow-y-auto sf-no-scrollbar pr-2">
        <div className="space-y-1">
          <div className="flex justify-between text-[11px] font-mono">
            <span className="text-sf-text-muted">CEILING</span>
            <span className="text-sf-text sf-tabular">{params.ceiling_db.toFixed(1)} dB</span>
          </div>
          <input
            type="range"
            min={-12}
            max={0}
            step={0.1}
            value={params.ceiling_db}
            onChange={(e) => onChange({ ...params, ceiling_db: parseFloat(e.target.value) })}
            className="w-full accent-[var(--sf-danger)] h-1.5 bg-sf-glass-active rounded-full cursor-pointer"
          />
        </div>

        <div className="space-y-1">
          <div className="flex justify-between text-[11px] font-mono">
            <span className="text-sf-text-muted">RELEASE</span>
            <span className="text-sf-text sf-tabular">{params.release_ms.toFixed(0)} ms</span>
          </div>
          <input
            type="range"
            min={5}
            max={400}
            step={5}
            value={params.release_ms}
            onChange={(e) => onChange({ ...params, release_ms: parseFloat(e.target.value) })}
            className="w-full accent-[var(--sf-danger)] h-1.5 bg-sf-glass-active rounded-full cursor-pointer"
          />
        </div>

        <p className="text-xs text-sf-text-muted pt-2 leading-relaxed">
          Brickwall safety ceiling prevents audio from exceeding the target dBFS level. Drag the ceiling line on the meter to adjust visually.
        </p>
      </div>

      {/* Right Visual Panel */}
      <div className="w-full lg:w-[220px] shrink-0 bg-sf-input/80 rounded-2xl p-3 flex flex-col gap-3">
        <div className="flex flex-col items-center">
          <div className="flex items-center gap-1.5">
            <span
              className={`w-2 h-2 rounded-full ${
                isLimiting ? "bg-sf-danger shadow-[0_0_8px_var(--sf-danger)]" : "bg-sf-accent"
              }`}
            />
            <span className="text-[11px] font-mono tracking-widest text-sf-text-muted">
              {isLimiting ? "LIMITING" : "CLEAN"}
            </span>
          </div>
          <div className="text-[10px] font-mono text-sf-warn mt-0.5 sf-tabular">
            {grDb.toFixed(1)} dB GR
          </div>
        </div>

        <div
          ref={meterRef}
          onPointerDown={(e) => {
            e.currentTarget.setPointerCapture(e.pointerId);
            setDraggingCeiling(true);
            updateCeilingFromY(e.clientY);
          }}
          onPointerMove={(e) => {
            if (!draggingCeiling || e.buttons !== 1) return;
            updateCeilingFromY(e.clientY);
          }}
          onPointerUp={() => setDraggingCeiling(false)}
          title="Drag vertically to set Ceiling"
          className="relative flex-1 min-h-[155px] flex justify-center gap-3 px-4 cursor-ns-resize select-none touch-none"
        >
          <div className="relative w-7 h-full bg-sf-glass rounded-md overflow-hidden">
            <div
              className="absolute bottom-0 left-0 right-0 bg-sf-accent transition-[height] duration-75"
              style={{ height: `${lPct}%` }}
            />
          </div>
          <div className="relative w-7 h-full bg-sf-glass rounded-md overflow-hidden">
            <div
              className="absolute bottom-0 left-0 right-0 bg-sf-accent transition-[height] duration-75"
              style={{ height: `${rPct}%` }}
            />
          </div>
          <div className="relative w-4 h-full bg-sf-glass rounded-md overflow-hidden">
            <div
              className="absolute top-0 left-0 right-0 bg-sf-danger transition-[height] duration-75"
              style={{ height: `${grNorm}%` }}
            />
          </div>

          <div
            style={{ bottom: `${ceilPct}%` }}
            className="absolute left-2 right-2 h-[2px] bg-sf-danger shadow-[0_0_8px_var(--sf-danger)] pointer-events-none flex items-center justify-end"
          >
            <span className="text-[8px] font-mono text-sf-danger bg-sf-input px-1 -translate-y-2 rounded-sm">
              CEIL
            </span>
          </div>
        </div>

        <div className="flex justify-center gap-7 text-[10px] font-mono text-sf-text-muted">
          <span>L</span>
          <span>R</span>
          <span className="text-sf-danger">GR</span>
        </div>

        <div className="bg-sf-bg/70 rounded-xl p-1.5">
          <svg viewBox={`0 0 ${C} ${C}`} className="w-full h-28">
            <line x1={pad} y1={pad + plot} x2={pad + plot} y2={pad} stroke="var(--sf-border-strong)" strokeDasharray="3 3" />
            <polyline fill="none" stroke="var(--sf-danger)" strokeWidth="2.2" points={curvePts} />
            <circle cx={ceilX} cy={ceilY} r={4} fill="var(--sf-danger)" stroke="var(--sf-input)" strokeWidth={1.5} />
          </svg>
        </div>
      </div>
    </div>
  );
};
