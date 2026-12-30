import React, { useState } from "react";
import { ChannelMeter, DspParams, SaturatorType } from "../types/mixer";
import { evalSaturatorTransfer } from "../utils/dspMath";

type SaturatorParams = Extract<DspParams, { type: "Saturator" }>;

interface SaturatorEditorProps {
  params: SaturatorParams;
  meter?: ChannelMeter;
  onChange: (next: SaturatorParams) => void;
}

const SAT_TYPES: { id: SaturatorType; label: string }[] = [
  { id: "Tape", label: "TAPE" },
  { id: "Tube", label: "TUBE" },
  { id: "Transistor", label: "TRANSISTOR" },
  { id: "HardClip", label: "HARD CLIP" },
];

export const SaturatorEditor: React.FC<SaturatorEditorProps> = ({
  params,
  meter,
  onChange,
}) => {
  const [harmView, setHarmView] = useState<"bloom" | "bars">("bloom");
  const [draggingTransfer, setDraggingTransfer] = useState(false);

  const satType: SaturatorType = params.sat_type ?? "Tube";
  const bias = params.bias ?? 0;
  const oversampling = params.oversampling ?? false;

  const liveLevel = Math.max(
    0,
    Math.min(1, ((Math.max(meter?.peak_l_db ?? -60, meter?.peak_r_db ?? -60) + 60) / 60))
  );
  const driveNorm = params.drive_db / 24;
  const biasNorm = Math.abs(bias);

  // Compute harmonic amplitudes 1f..7f for Bloom & Bars
  const harmonics = [1, 2, 3, 4, 5, 6, 7].map((order) => {
    const isCore = order === 1;
    const isEven = order > 1 && order % 2 === 0;
    const base =
      satType === "Tape"
        ? isEven
          ? 0.42
          : 0.35
        : satType === "Tube"
        ? isEven
          ? 0.72
          : 0.44
        : satType === "Transistor"
        ? isEven
          ? 0.3
          : 0.8
        : isEven
        ? 0.25
        : 0.95;
    const asymBoost = isEven ? biasNorm * 0.65 : 0;
    const amp = isCore
      ? 0.9
      : Math.min(1, (base + asymBoost) * (0.25 + 0.75 * driveNorm) * Math.pow(0.76, order - 2) * (0.55 + 0.45 * liveLevel));
    return { order, isCore, isEven, amp };
  });

  // Waveshaper transfer curve points
  const W = 280;
  const H = 120;
  const transferPts: string[] = [];
  for (let i = 0; i <= 80; i++) {
    const xVal = -1 + (i / 80) * 2;
    const yVal = evalSaturatorTransfer(xVal, params.drive_db, bias, params.warmth, satType);
    const sx = ((xVal + 1) * 0.5) * W;
    const sy = H * 0.5 - Math.max(-1, Math.min(1, yVal)) * (H * 0.42);
    transferPts.push(`${sx.toFixed(1)},${sy.toFixed(1)}`);
  }

  const handleTransferDrag = (e: React.PointerEvent<SVGSVGElement>) => {
    if (!draggingTransfer || e.buttons !== 1) return;
    const rect = e.currentTarget.getBoundingClientRect();
    const nx = Math.max(0, Math.min(1, (e.clientX - rect.left) / rect.width));
    const ny = Math.max(0, Math.min(1, 1 - (e.clientY - rect.top) / rect.height));
    onChange({
      ...params,
      drive_db: Math.round(nx * 240) / 10,
      bias: Math.round((ny * 2 - 1) * 100) / 100,
    });
  };

  return (
    <div className="flex flex-col lg:flex-row gap-6 h-full">
      {/* Left: Flat Controls (NO Beginner/Intermediate/Advanced headers) */}
      <div className="flex-1 space-y-4 overflow-y-auto sf-no-scrollbar pr-2">
        {/* TYPE Selector */}
        <div className="space-y-2">
          <div className="flex items-center justify-between text-[11px] font-mono">
            <span className="text-sf-text-muted tracking-wider">TYPE</span>
            <span className="text-sf-text">{satType}</span>
          </div>
          <div className="grid grid-cols-4 gap-1.5">
            {SAT_TYPES.map((t) => {
              const active = satType === t.id;
              return (
                <button
                  key={t.id}
                  onClick={() => onChange({ ...params, sat_type: t.id })}
                  className={`py-2 px-1 rounded-lg text-[10px] font-mono font-bold tracking-wider transition duration-150 ease-sf-out active:scale-[0.97] ${
                    active
                      ? "bg-sf-accent text-sf-accent-fg shadow-[0_0_12px_rgb(var(--sf-accent-rgb)/0.28)]"
                      : "bg-sf-glass text-sf-text-muted hover:bg-sf-glass-hover hover:text-sf-text"
                  }`}
                >
                  {t.label}
                </button>
              );
            })}
          </div>
        </div>

        {/* DRIVE */}
        <div className="space-y-1">
          <div className="flex justify-between text-[11px] font-mono">
            <span className="text-sf-text-muted">DRIVE</span>
            <span className="text-sf-text sf-tabular">{params.drive_db.toFixed(1)} dB</span>
          </div>
          <input
            type="range"
            min={0}
            max={24}
            step={0.1}
            value={params.drive_db}
            onChange={(e) => onChange({ ...params, drive_db: parseFloat(e.target.value) })}
            className="w-full accent-[var(--sf-accent)] h-1.5 bg-sf-glass-active rounded-full cursor-pointer"
          />
        </div>

        {/* MIX */}
        <div className="space-y-1">
          <div className="flex justify-between text-[11px] font-mono">
            <span className="text-sf-text-muted">MIX</span>
            <span className="text-sf-text sf-tabular">{(params.mix * 100).toFixed(0)} %</span>
          </div>
          <input
            type="range"
            min={0}
            max={1}
            step={0.01}
            value={params.mix}
            onChange={(e) => onChange({ ...params, mix: parseFloat(e.target.value) })}
            className="w-full accent-[var(--sf-accent)] h-1.5 bg-sf-glass-active rounded-full cursor-pointer"
          />
        </div>

        {/* OUTPUT */}
        <div className="space-y-1">
          <div className="flex justify-between text-[11px] font-mono">
            <span className="text-sf-text-muted">OUTPUT</span>
            <span className="text-sf-text sf-tabular">{params.output_db.toFixed(1)} dB</span>
          </div>
          <input
            type="range"
            min={-18}
            max={12}
            step={0.1}
            value={params.output_db}
            onChange={(e) => onChange({ ...params, output_db: parseFloat(e.target.value) })}
            className="w-full accent-[var(--sf-accent)] h-1.5 bg-sf-glass-active rounded-full cursor-pointer"
          />
        </div>

        {/* BIAS */}
        <div className="space-y-1">
          <div className="flex justify-between text-[11px] font-mono">
            <span className="text-sf-text-muted">BIAS</span>
            <span className="text-sf-text sf-tabular">{bias.toFixed(2)}</span>
          </div>
          <input
            type="range"
            min={-1}
            max={1}
            step={0.01}
            value={bias}
            onChange={(e) => onChange({ ...params, bias: parseFloat(e.target.value) })}
            className="w-full accent-[var(--sf-accent)] h-1.5 bg-sf-glass-active rounded-full cursor-pointer"
          />
        </div>

        {/* TONE */}
        <div className="space-y-1">
          <div className="flex justify-between text-[11px] font-mono">
            <span className="text-sf-text-muted">TONE</span>
            <span className="text-sf-text sf-tabular">{Math.round(params.tone_hz)} Hz</span>
          </div>
          <input
            type="range"
            min={2000}
            max={20000}
            step={100}
            value={params.tone_hz}
            onChange={(e) => onChange({ ...params, tone_hz: parseFloat(e.target.value) })}
            className="w-full accent-[var(--sf-accent)] h-1.5 bg-sf-glass-active rounded-full cursor-pointer"
          />
        </div>

        {/* WARMTH */}
        <div className="space-y-1">
          <div className="flex justify-between text-[11px] font-mono">
            <span className="text-sf-text-muted">WARMTH</span>
            <span className="text-sf-text sf-tabular">{Math.round(params.warmth * 100)} %</span>
          </div>
          <input
            type="range"
            min={0}
            max={1}
            step={0.02}
            value={params.warmth}
            onChange={(e) => onChange({ ...params, warmth: parseFloat(e.target.value) })}
            className="w-full accent-[var(--sf-accent)] h-1.5 bg-sf-glass-active rounded-full cursor-pointer"
          />
        </div>

        {/* OVERSAMPLING */}
        <div className="flex items-center justify-between pt-1">
          <span className="text-[11px] font-mono text-sf-text-muted">OVERSAMPLING (2X)</span>
          <button
            onClick={() => onChange({ ...params, oversampling: !oversampling })}
            className={`px-3 py-1 rounded-full text-[10px] font-mono transition duration-150 ease-sf-out active:scale-[0.95] ${
              oversampling
                ? "bg-sf-accent text-sf-accent-fg font-bold"
                : "bg-sf-glass-active text-sf-text-muted hover:text-sf-text"
            }`}
          >
            {oversampling ? "2X ON" : "OFF"}
          </button>
        </div>
      </div>

      {/* Right: Visual Harmonics Bloom/Bars + Transfer Curve */}
      <div className="w-full lg:w-[300px] shrink-0 flex flex-col gap-3">
        {/* HARMONICS */}
        <div className="bg-sf-input/80 rounded-2xl p-3.5 flex-1 flex flex-col">
          <div className="flex items-center justify-between mb-2">
            <span className="text-[10px] font-mono tracking-widest text-sf-text-muted">
              HARMONICS
            </span>
            <div className="flex rounded-lg overflow-hidden bg-sf-glass p-0.5 text-[9px] font-mono">
              <button
                onClick={() => setHarmView("bloom")}
                className={`px-2 py-0.5 rounded-md transition duration-150 ease-sf-out ${
                  harmView === "bloom"
                    ? "bg-sf-accent text-sf-accent-fg font-bold"
                    : "text-sf-text-muted hover:text-sf-text"
                }`}
              >
                BLOOM
              </button>
              <button
                onClick={() => setHarmView("bars")}
                className={`px-2 py-0.5 rounded-md transition duration-150 ease-sf-out ${
                  harmView === "bars"
                    ? "bg-sf-accent text-sf-accent-fg font-bold"
                    : "text-sf-text-muted hover:text-sf-text"
                }`}
              >
                BARS
              </button>
            </div>
          </div>

          <div className="flex items-center gap-3 text-[9px] font-mono mb-2">
            <span className="flex items-center gap-1 text-sf-accent">
              <span className="w-2 h-2 rounded-sm bg-sf-accent" /> CORE
            </span>
            <span className="flex items-center gap-1 text-sf-warn">
              <span className="w-2 h-2 rounded-sm bg-sf-warn" /> EVEN
            </span>
            <span className="flex items-center gap-1 text-sf-warn/70">
              <span className="w-2 h-2 rounded-sm bg-sf-warn/70" /> ODD
            </span>
          </div>

          <div className="flex-1 flex items-center justify-center min-h-[170px]">
            {harmView === "bloom" ? (
              <svg viewBox="0 0 220 220" className="w-48 h-48">
                {harmonics.slice(1).map((h) => {
                  const baseR = 24 + (h.order - 2) * 15;
                  const wobble = h.amp * 7;
                  const color = h.isEven ? "var(--sf-warn)" : "rgb(var(--sf-warn-rgb) / 0.7)";
                  // Organic harmonic ring polygon
                  const pts: string[] = [];
                  for (let a = 0; a < 48; a++) {
                    const th = (a / 48) * Math.PI * 2;
                    const r = baseR + wobble * Math.sin(th * h.order + bias * 3);
                    pts.push(`${(110 + r * Math.cos(th)).toFixed(1)},${(110 + r * Math.sin(th)).toFixed(1)}`);
                  }
                  return (
                    <g key={h.order}>
                      <polygon
                        points={pts.join(" ")}
                        fill="none"
                        stroke={color}
                        strokeOpacity={0.22 + h.amp * 0.65}
                        strokeWidth={1.2 + h.amp * 0.8}
                      />
                      {(h.order === 3 || h.order === 5 || h.order === 7) && (
                        <text
                          x="110"
                          y={110 - baseR - 2}
                          textAnchor="middle"
                          fill={color}
                          fillOpacity={0.75}
                          fontSize="9"
                          fontFamily="monospace"
                        >
                          {h.order}f
                        </text>
                      )}
                    </g>
                  );
                })}
                {/* Core */}
                <circle
                  cx="110"
                  cy="110"
                  r={10 + liveLevel * 6}
                  fill="var(--sf-accent)"
                  fillOpacity={0.2}
                />
                <circle cx="110" cy="110" r={6} fill="var(--sf-accent)" />
              </svg>
            ) : (
              <div className="w-full h-36 flex items-end justify-around gap-2 px-2 pb-1">
                {harmonics.map((h) => {
                  const color = h.isCore
                    ? "var(--sf-accent)"
                    : h.isEven
                    ? "var(--sf-warn)"
                    : "rgb(var(--sf-warn-rgb) / 0.7)";
                  return (
                    <div key={h.order} className="flex-1 flex flex-col items-center h-full justify-end">
                      <div
                        className="w-full max-w-[20px] rounded-t transition-all duration-75"
                        style={{
                          height: `${Math.max(6, h.amp * 100)}%`,
                          backgroundColor: color,
                        }}
                      />
                      <span className="text-[9px] font-mono text-sf-text-muted mt-1">
                        {h.order}f
                      </span>
                    </div>
                  );
                })}
              </div>
            )}
          </div>
        </div>

        {/* TRANSFER IN -> OUT */}
        <div className="bg-sf-input/80 rounded-2xl p-3.5">
          <div className="flex justify-between text-[10px] font-mono mb-1.5">
            <span className="text-sf-text-muted tracking-widest">TRANSFER</span>
            <span className="text-sf-text-dim">IN → OUT</span>
          </div>
          <svg
            viewBox={`0 0 ${W} ${H}`}
            onPointerDown={(e) => {
              e.currentTarget.setPointerCapture(e.pointerId);
              setDraggingTransfer(true);
            }}
            onPointerMove={handleTransferDrag}
            onPointerUp={() => setDraggingTransfer(false)}
            className="w-full h-24 cursor-crosshair touch-none"
          >
            <line x1="0" y1={H / 2} x2={W} y2={H / 2} stroke="rgba(255,255,255,0.06)" />
            <line x1={W / 2} y1="0" x2={W / 2} y2={H} stroke="rgba(255,255,255,0.06)" />
            <line
              x1="0"
              y1={H}
              x2={W}
              y2="0"
              stroke="var(--sf-border-strong)"
              strokeDasharray="3 3"
            />
            <polyline
              fill="none"
              stroke="var(--sf-accent)"
              strokeWidth="2.2"
              points={transferPts.join(" ")}
            />
            <circle
              cx={W / 2}
              cy={H / 2 - evalSaturatorTransfer(0, params.drive_db, bias, params.warmth, satType) * (H * 0.42)}
              r={4}
              fill="var(--sf-accent)"
            />
          </svg>
        </div>

        {/* OVERSAMPLE QUICK BAR */}
        <button
          onClick={() => onChange({ ...params, oversampling: !oversampling })}
          className="bg-sf-glass hover:bg-sf-glass-hover hover:ring-1 hover:ring-sf-accent/40 active:scale-[0.985] rounded-xl px-3.5 py-2.5 flex items-center justify-between text-[10px] font-mono sf-tabular transition duration-150 ease-sf-out"
        >
          <span className="text-sf-text-muted">OVERSAMPLE</span>
          <span className={oversampling ? "text-sf-accent" : "text-sf-text-dim"}>
            {oversampling ? "2X · 0.1 ms" : "OFF · 0 ms"}
          </span>
        </button>
      </div>
    </div>
  );
};
