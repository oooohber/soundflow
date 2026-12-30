import React, { useRef, useState } from "react";
import { ChannelMeter, DspParams } from "../types/mixer";

type ReverbParams = Extract<DspParams, { type: "Reverb" }>;

interface ReverbEditorProps {
  params: ReverbParams;
  meter?: ChannelMeter;
  onChange: (next: ReverbParams) => void;
}

const ROOM_PRESETS = [
  { id: "booth", label: "BOOTH", size: 0.18, damp: 0.62, pre: 6, mix: 0.16 },
  { id: "studio", label: "STUDIO", size: 0.42, damp: 0.45, pre: 14, mix: 0.24 },
  { id: "hall", label: "HALL", size: 0.72, damp: 0.32, pre: 28, mix: 0.32 },
  { id: "cathedral", label: "CATHEDRAL", size: 0.94, damp: 0.20, pre: 45, mix: 0.42 },
];

function describeRoom(size: number): { label: string; dims: string; rt60: number } {
  const m = 2.4 + Math.pow(size, 1.55) * 44;
  const w = (m * 0.78).toFixed(1);
  const d = m.toFixed(1);
  const h = (2.4 + size * 13.5).toFixed(1);
  const rt60 = 0.28 + Math.pow(size, 1.8) * 6.2;
  const label =
    size < 0.28
      ? "VOCAL BOOTH"
      : size < 0.56
        ? "LIVE STUDIO"
        : size < 0.82
          ? "CONCERT HALL"
          : "CATHEDRAL";
  return { label, dims: `${w}m × ${d}m × ${h}m`, rt60 };
}

export const ReverbEditor: React.FC<ReverbEditorProps> = ({
  params,
  meter,
  onChange,
}) => {
  const svgRef = useRef<SVGSVGElement>(null);
  const [dragging, setDragging] = useState(false);

  const size = Math.max(0.05, Math.min(1, params.room_size));
  const damp = Math.max(0, Math.min(1, params.damping));
  const width = Math.max(0, Math.min(1, params.width));
  const info = describeRoom(size);

  const peakDb = Math.max(meter?.peak_l_db ?? -60, meter?.peak_r_db ?? -60);
  const pulse = Math.max(0, Math.min(1, (peakDb + 54) / 48));

  // Color shifts smoothly from bright accent/secondary (undamped) to warm warn (heavily damped)
  const accentColor =
    damp > 0.65 ? "var(--sf-warn)" : damp > 0.35 ? "var(--sf-accent)" : "var(--sf-secondary)";

  const updateRoomFromPointer = (clientX: number, clientY: number) => {
    const svg = svgRef.current;
    if (!svg) return;
    const rect = svg.getBoundingClientRect();
    const nx = Math.abs((clientX - (rect.left + rect.width / 2)) / (rect.width / 2));
    const ny = Math.abs((clientY - (rect.top + rect.height / 2)) / (rect.height / 2));
    const nextSize = Math.max(0.05, Math.min(1, Math.max(nx, ny) * 1.15));
    onChange({ ...params, room_size: Math.round(nextSize * 100) / 100 });
  };

  // 2.5D perspective room geometry inside viewBox 0..420 x 0..220
  const W = 420;
  const H = 220;
  const cx = W / 2;
  const cy = H / 2;

  // Outer room frame scales with room_size
  const outerW = 115 + size * 270;
  const outerH = 72 + size * 126;
  const ox0 = cx - outerW / 2;
  const ox1 = cx + outerW / 2;
  const oy0 = cy - outerH / 2;
  const oy1 = cy + outerH / 2;

  // Inner back wall perspective scales slightly tighter to convey room depth
  const depthFactor = 0.48 + (1 - size) * 0.22;
  const iw = outerW * depthFactor;
  const ih = outerH * depthFactor;
  const ix0 = cx - iw / 2;
  const ix1 = cx + iw / 2;
  const iy0 = cy - ih / 2;
  const iy1 = cy + ih / 2;

  // Stereo reflection spread based on width
  const spreadX = 18 + width * (iw * 0.42);

  // Decay curve SVG points (pre-delay gap + exponential tail)
  const decayPts = (() => {
    const pts: string[] = [];
    const totalMs = Math.max(900, info.rt60 * 1000 * 1.15);
    const delayX = Math.min(60, (params.pre_delay_ms / totalMs) * 380);
    pts.push(`0,64`);
    pts.push(`${delayX.toFixed(1)},64`);
    pts.push(`${(delayX + 2).toFixed(1)},10`);
    for (let i = 0; i <= 36; i++) {
      const t = i / 36;
      const x = delayX + 2 + t * (380 - delayX - 2);
      const decayRate = 2.6 + damp * 2.8;
      const y = 64 - 54 * Math.exp(-decayRate * t * (0.9 / Math.max(0.25, size)));
      pts.push(`${x.toFixed(1)},${y.toFixed(1)}`);
    }
    return pts.join(" ");
  })();

  return (
    <div className="grid grid-cols-1 xl:grid-cols-[1.05fr_1fr] gap-5 h-full">
      {/* Left: Acoustic Room Visualizer + Presets */}
      <div className="flex flex-col gap-3">
        <div className="bg-sf-glass rounded-2xl p-3.5 flex flex-col gap-2.5">
          <div className="flex items-center justify-between text-[10px] font-mono">
            <span className="text-sf-text-muted tracking-wider">
              ROOM VISUALIZER · DRAG TO RESIZE
            </span>
            <span style={{ color: accentColor }} className="font-bold sf-tabular">
              {info.label} · RT60 {info.rt60.toFixed(2)}s
            </span>
          </div>

          <svg
            ref={svgRef}
            viewBox={`0 0 ${W} ${H}`}
            onPointerDown={(e) => {
              e.currentTarget.setPointerCapture(e.pointerId);
              setDragging(true);
              updateRoomFromPointer(e.clientX, e.clientY);
            }}
            onPointerMove={(e) => {
              if (!dragging && e.buttons !== 1) return;
              updateRoomFromPointer(e.clientX, e.clientY);
            }}
            onPointerUp={() => setDragging(false)}
            onPointerCancel={() => setDragging(false)}
            className={`w-full aspect-[420/220] rounded-xl bg-sf-input/80 touch-none select-none ${
              dragging ? "cursor-grabbing" : "cursor-nwse-resize"
            }`}
          >
            <defs>
              <radialGradient id="sf-reverb-glow" cx="50%" cy="50%" r="55%">
                <stop offset="0%" stopColor={accentColor} stopOpacity={0.14 + pulse * 0.28} />
                <stop offset="100%" stopColor={accentColor} stopOpacity="0" />
              </radialGradient>
            </defs>

            {/* Acoustic floor grid */}
            <polygon
              points={`${ix0},${iy1} ${ix1},${iy1} ${ox1},${oy1} ${ox0},${oy1}`}
              fill="url(#sf-reverb-glow)"
              opacity="0.7"
            />
            <rect
              x={ix0}
              y={iy0}
              width={iw}
              height={ih}
              fill={accentColor}
              fillOpacity={0.04 + pulse * 0.08}
              stroke={accentColor}
              strokeOpacity="0.45"
              strokeWidth="1.2"
            />

            {/* Outer room wall frame */}
            <rect
              x={ox0}
              y={oy0}
              width={outerW}
              height={outerH}
              rx="4"
              fill="none"
              stroke={accentColor}
              strokeWidth="1.6"
              strokeOpacity="0.9"
            />

            {/* Perspective room corner edges */}
            <line x1={ox0} y1={oy0} x2={ix0} y2={iy0} stroke={accentColor} strokeOpacity="0.45" strokeWidth="1" />
            <line x1={ox1} y1={oy0} x2={ix1} y2={iy0} stroke={accentColor} strokeOpacity="0.45" strokeWidth="1" />
            <line x1={ox0} y1={oy1} x2={ix0} y2={iy1} stroke={accentColor} strokeOpacity="0.45" strokeWidth="1" />
            <line x1={ox1} y1={oy1} x2={ix1} y2={iy1} stroke={accentColor} strokeOpacity="0.45" strokeWidth="1" />

            {/* Subtle depth rings pulsing with live audio */}
            {[0.32, 0.62, 0.92].map((r, i) => (
              <ellipse
                key={i}
                cx={cx}
                cy={cy}
                rx={(16 + width * 32 + pulse * 26) * r + size * 26 * r}
                ry={(12 + pulse * 16) * r + size * 18 * r}
                fill="none"
                stroke={accentColor}
                strokeOpacity={(0.45 - i * 0.12) * (0.45 + params.mix * 0.55 + pulse * 0.35)}
                strokeWidth="1.2"
                strokeDasharray={damp > 0.55 ? "3 3" : undefined}
              />
            ))}

            {/* Left / Right early reflection rays */}
            <line x1={cx} y1={cy} x2={cx - spreadX} y2={cy - ih * 0.12} stroke={accentColor} strokeOpacity="0.35" strokeDasharray="2 3" />
            <line x1={cx} y1={cy} x2={cx + spreadX} y2={cy - ih * 0.12} stroke={accentColor} strokeOpacity="0.35" strokeDasharray="2 3" />
            <circle cx={cx - spreadX} cy={cy - ih * 0.12} r={2.5 + pulse * 1.5} fill={accentColor} opacity="0.8" />
            <circle cx={cx + spreadX} cy={cy - ih * 0.12} r={2.5 + pulse * 1.5} fill={accentColor} opacity="0.8" />

            {/* Center sound source dot */}
            <circle cx={cx} cy={cy} r={5 + pulse * 3} fill={accentColor} />
            <circle cx={cx} cy={cy} r={2} fill="var(--sf-input)" />

            {/* Corner resize handles */}
            {[
              [ox0, oy0],
              [ox1, oy0],
              [ox0, oy1],
              [ox1, oy1],
            ].map(([hx, hy], idx) => (
              <rect
                key={idx}
                x={hx - 3.5}
                y={hy - 3.5}
                width={7}
                height={7}
                rx="1.5"
                fill="var(--sf-text)"
                stroke={accentColor}
                strokeWidth="1.5"
              />
            ))}

            {/* Dimensions label */}
            <text
              x={cx}
              y={H - 8}
              textAnchor="middle"
              fill="var(--sf-text-muted)"
              fontSize="9.5"
              fontFamily="monospace"
            >
              {info.dims}
            </text>
          </svg>

          {/* Quick space buttons */}
          <div className="grid grid-cols-4 gap-1.5">
            {ROOM_PRESETS.map((preset) => {
              const active = Math.abs(params.room_size - preset.size) < 0.04;
              return (
                <button
                  key={preset.id}
                  onClick={() =>
                    onChange({
                      ...params,
                      room_size: preset.size,
                      damping: preset.damp,
                      pre_delay_ms: preset.pre,
                      mix: preset.mix,
                    })
                  }
                  className={`py-1.5 rounded-lg text-[10px] font-mono font-bold transition duration-150 ease-sf-out active:scale-[0.97] ${
                    active
                      ? "bg-sf-accent text-sf-accent-fg"
                      : "bg-sf-input/65 text-sf-text-muted hover:bg-sf-glass-hover hover:text-sf-text"
                  }`}
                >
                  {preset.label}
                </button>
              );
            })}
          </div>
        </div>

        {/* Decay / Pre-delay mini curve */}
        <div className="bg-sf-glass rounded-2xl p-3.5">
          <div className="flex items-center justify-between text-[10px] font-mono text-sf-text-muted mb-1.5 sf-tabular">
            <span>DECAY ENVELOPE</span>
            <span>PRE-DELAY {Math.round(params.pre_delay_ms)} ms</span>
          </div>
          <svg viewBox="0 0 380 70" className="w-full h-14">
            <line x1="0" y1="64" x2="380" y2="64" stroke="rgba(255,255,255,0.06)" strokeWidth="1" />
            <polyline
              points={decayPts}
              fill="none"
              stroke={accentColor}
              strokeWidth="2"
              strokeLinejoin="round"
            />
          </svg>
        </div>
      </div>

      {/* Right: Clean Flat Sliders */}
      <div className="bg-sf-glass rounded-2xl p-4 flex flex-col justify-center gap-4">
        <SliderField
          label="ROOM SIZE"
          valueDisplay={`${Math.round(params.room_size * 100)}%`}
          value={params.room_size}
          min={0.05}
          max={1}
          step={0.01}
          onChange={(v) => onChange({ ...params, room_size: v })}
        />
        <SliderField
          label="DAMPING (WARMTH)"
          valueDisplay={`${Math.round(params.damping * 100)}%`}
          value={params.damping}
          min={0}
          max={1}
          step={0.01}
          onChange={(v) => onChange({ ...params, damping: v })}
        />
        <SliderField
          label="PRE-DELAY"
          valueDisplay={`${Math.round(params.pre_delay_ms)} ms`}
          value={params.pre_delay_ms}
          min={0}
          max={100}
          step={1}
          onChange={(v) => onChange({ ...params, pre_delay_ms: v })}
        />
        <SliderField
          label="STEREO WIDTH"
          valueDisplay={`${Math.round(params.width * 100)}%`}
          value={params.width}
          min={0}
          max={1}
          step={0.01}
          onChange={(v) => onChange({ ...params, width: v })}
        />
        <SliderField
          label="LOW CUT (WET)"
          valueDisplay={`${Math.round(params.low_cut_hz)} Hz`}
          value={params.low_cut_hz}
          min={20}
          max={600}
          step={5}
          onChange={(v) => onChange({ ...params, low_cut_hz: v })}
        />
        <SliderField
          label="DRY / WET MIX"
          valueDisplay={`${Math.round(params.mix * 100)}%`}
          value={params.mix}
          min={0}
          max={1}
          step={0.01}
          onChange={(v) => onChange({ ...params, mix: v })}
        />
      </div>
    </div>
  );
};

interface SliderFieldProps {
  label: string;
  valueDisplay: string;
  value: number;
  min: number;
  max: number;
  step: number;
  onChange: (val: number) => void;
}

const SliderField: React.FC<SliderFieldProps> = ({
  label,
  valueDisplay,
  value,
  min,
  max,
  step,
  onChange,
}) => (
  <div className="space-y-1.5">
    <div className="flex items-center justify-between text-[11px] font-mono">
      <span className="text-sf-text-muted tracking-wider">{label}</span>
      <span className="text-sf-text font-semibold sf-tabular">{valueDisplay}</span>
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
