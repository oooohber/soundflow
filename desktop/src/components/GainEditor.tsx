import React, { useState } from "react";
import { ChannelMeter, DspParams } from "../types/mixer";
import { dbToPercent } from "../utils/dspMath";

type GainParams = Extract<DspParams, { type: "Gain" }>;

interface GainEditorProps {
  params: GainParams;
  meter?: ChannelMeter;
  onChange: (next: GainParams) => void;
}

export const GainEditor: React.FC<GainEditorProps> = ({
  params,
  meter,
  onChange,
}) => {
  const [draggingPad, setDraggingPad] = useState(false);

  const lPct = dbToPercent(meter?.peak_l_db ?? -60, -60, 0);
  const rPct = dbToPercent(meter?.peak_r_db ?? -60, -60, 0);

  const padW = 190;
  const padH = 140;
  const dotX = ((params.pan + 1) * 0.5) * padW;
  const dotY = (1 - (params.gain_db + 24) / 48) * padH;

  const handlePadDrag = (e: React.PointerEvent<SVGSVGElement>) => {
    if (!draggingPad || e.buttons !== 1) return;
    const rect = e.currentTarget.getBoundingClientRect();
    const fx = Math.max(0, Math.min(1, (e.clientX - rect.left) / rect.width));
    const fy = Math.max(0, Math.min(1, 1 - (e.clientY - rect.top) / rect.height));
    onChange({
      ...params,
      pan: Math.round((fx * 2 - 1) * 100) / 100,
      gain_db: Math.round((-24 + fy * 48) * 10) / 10,
    });
  };

  return (
    <div className="flex flex-col lg:flex-row gap-6 h-full">
      <div className="flex-1 space-y-4 overflow-y-auto sf-no-scrollbar pr-2">
        <div className="space-y-1">
          <div className="flex justify-between text-[11px] font-mono">
            <span className="text-sf-text-muted">GAIN</span>
            <span className="text-sf-text sf-tabular">{params.gain_db.toFixed(1)} dB</span>
          </div>
          <input
            type="range"
            min={-24}
            max={24}
            step={0.1}
            value={params.gain_db}
            onChange={(e) => onChange({ ...params, gain_db: parseFloat(e.target.value) })}
            className="w-full accent-[var(--sf-accent)] h-1.5 bg-sf-glass-active rounded-full cursor-pointer"
          />
        </div>

        <div className="space-y-1">
          <div className="flex justify-between text-[11px] font-mono">
            <span className="text-sf-text-muted">PAN</span>
            <span className="text-sf-text sf-tabular">
              {Math.abs(params.pan) < 0.02
                ? "CENTER"
                : params.pan < 0
                ? `L ${Math.abs(params.pan * 100).toFixed(0)}%`
                : `R ${(params.pan * 100).toFixed(0)}%`}
            </span>
          </div>
          <input
            type="range"
            min={-1}
            max={1}
            step={0.02}
            value={params.pan}
            onChange={(e) => onChange({ ...params, pan: parseFloat(e.target.value) })}
            className="w-full accent-[var(--sf-accent)] h-1.5 bg-sf-glass-active rounded-full cursor-pointer"
          />
        </div>

        <div className="flex items-center justify-between pt-1">
          <span className="text-[11px] font-mono text-sf-text-muted">MONO FOLD-DOWN</span>
          <button
            onClick={() => onChange({ ...params, mono: !params.mono })}
            className={`px-3 py-1 rounded-full text-[10px] font-mono transition duration-150 ease-sf-out active:scale-[0.95] ${
              params.mono
                ? "bg-sf-accent text-sf-accent-fg font-bold"
                : "bg-sf-glass-active text-sf-text-muted hover:text-sf-text"
            }`}
          >
            {params.mono ? "ON" : "OFF"}
          </button>
        </div>
      </div>

      {/* Right Visual 2D Balance / Gain Pad + L/R Meters */}
      <div className="w-full lg:w-[240px] shrink-0 bg-sf-input/80 rounded-2xl p-3 flex flex-col gap-3">
        <div className="flex justify-between text-[10px] font-mono">
          <span className="text-sf-text-muted tracking-widest">2D GAIN / PAN PAD</span>
          <span className="text-sf-accent">{params.mono ? "MONO" : "STEREO"}</span>
        </div>

        <svg
          viewBox={`0 0 ${padW} ${padH}`}
          onPointerDown={(e) => {
            e.currentTarget.setPointerCapture(e.pointerId);
            setDraggingPad(true);
          }}
          onPointerMove={handlePadDrag}
          onPointerUp={() => setDraggingPad(false)}
          onDoubleClick={() => onChange({ ...params, gain_db: 0, pan: 0 })}
          className="w-full h-36 bg-sf-bg/70 rounded-xl cursor-crosshair touch-none"
        >
          <line x1={padW / 2} y1={0} x2={padW / 2} y2={padH} stroke="var(--sf-border-strong)" strokeDasharray="3 3" />
          <line x1={0} y1={padH / 2} x2={padW} y2={padH / 2} stroke="var(--sf-border-strong)" strokeDasharray="3 3" />
          <circle cx={dotX} cy={dotY} r={12} fill="var(--sf-accent)" fillOpacity={0.18} />
          <circle cx={dotX} cy={dotY} r={5.5} fill="var(--sf-accent)" stroke="var(--sf-input)" strokeWidth={1.5} />
        </svg>

        {/* Stereo Output Bar */}
        <div className="space-y-1.5">
          <div className="flex items-center gap-2 text-[9px] font-mono text-sf-text-muted">
            <span className="w-3">L</span>
            <div className="flex-1 h-2 bg-sf-glass rounded-full overflow-hidden">
              <div
                className="h-full bg-sf-accent transition-[width] duration-75"
                style={{ width: `${lPct}%` }}
              />
            </div>
          </div>
          <div className="flex items-center gap-2 text-[9px] font-mono text-sf-text-muted">
            <span className="w-3">R</span>
            <div className="flex-1 h-2 bg-sf-glass rounded-full overflow-hidden">
              <div
                className="h-full bg-sf-accent transition-[width] duration-75"
                style={{ width: `${rPct}%` }}
              />
            </div>
          </div>
        </div>
      </div>
    </div>
  );
};
