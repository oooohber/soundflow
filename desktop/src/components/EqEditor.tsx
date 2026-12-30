import React, { useCallback, useRef, useState } from "react";
import { ChevronDown, ChevronUp, Plus, RotateCcw, X } from "lucide-react";
import { EqBand, EqFilterType } from "../types/mixer";
import {
  computeEqMagnitudeDb,
  EQ_BAND_COLORS,
  EQ_FILTER_TYPES,
  filterSupportsGain,
  formatHz,
} from "../utils/dspMath";

interface EqEditorProps {
  hpfEnabled: boolean;
  hpfHz: number;
  bands: EqBand[];
  preSpectrum?: number[];
  postSpectrum?: number[];
  onChange: (next: { hpf_enabled: boolean; hpf_hz: number; bands: EqBand[] }) => void;
}

const SVG_W = 760;
const SVG_H = 240;
const PAD_L = 32;
const PAD_R = 12;
const PAD_T = 14;
const PAD_B = 22;
const PLOT_W = SVG_W - PAD_L - PAD_R;
const PLOT_H = SVG_H - PAD_T - PAD_B;

const MIN_FREQ = 20;
const MAX_FREQ = 20000;
const MIN_DB = -18;
const MAX_DB = 18;

const GRID_FREQS = [50, 100, 200, 500, 1000, 2000, 5000, 10000, 20000];
const GRID_DBS = [12, 6, 0, -6, -12];

function freqToX(f: number): number {
  const clamped = Math.max(MIN_FREQ, Math.min(MAX_FREQ, f));
  const frac = Math.log10(clamped / MIN_FREQ) / Math.log10(MAX_FREQ / MIN_FREQ);
  return PAD_L + frac * PLOT_W;
}

function xToFreq(x: number): number {
  const frac = Math.max(0, Math.min(1, (x - PAD_L) / PLOT_W));
  return MIN_FREQ * Math.pow(MAX_FREQ / MIN_FREQ, frac);
}

function dbToY(db: number): number {
  const clamped = Math.max(MIN_DB, Math.min(MAX_DB, db));
  const frac = (MAX_DB - clamped) / (MAX_DB - MIN_DB);
  return PAD_T + frac * PLOT_H;
}

function yToDb(y: number): number {
  const frac = Math.max(0, Math.min(1, (y - PAD_T) / PLOT_H));
  return MAX_DB - frac * (MAX_DB - MIN_DB);
}

function specDbToY(specDb: number): number {
  const clamped = Math.max(-72, Math.min(0, specDb));
  const frac = (0 - clamped) / 72;
  return PAD_T + frac * PLOT_H;
}

interface VerticalMiniSliderProps {
  label: string;
  valueText: string;
  frac: number; // 0..1 bottom-to-top
  disabled?: boolean;
  glowColor?: string;
  onFracChange: (frac: number) => void;
}

const VerticalMiniSlider: React.FC<VerticalMiniSliderProps> = ({
  label,
  valueText,
  frac,
  disabled = false,
  glowColor,
  onFracChange,
}) => {
  const trackRef = useRef<HTMLDivElement>(null);

  const update = useCallback(
    (clientY: number) => {
      if (disabled || !trackRef.current) return;
      const rect = trackRef.current.getBoundingClientRect();
      const f = (rect.bottom - clientY) / rect.height;
      onFracChange(Math.max(0, Math.min(1, f)));
    },
    [disabled, onFracChange]
  );

  return (
    <div className="flex flex-col items-center flex-1 min-w-0">
      <span className="text-[9px] font-mono text-sf-text-muted tracking-wider mb-1">
        {label}
      </span>
      <div
        ref={trackRef}
        onPointerDown={(e) => {
          if (disabled) return;
          e.currentTarget.setPointerCapture(e.pointerId);
          update(e.clientY);
        }}
        onPointerMove={(e) => {
          if (disabled || e.buttons !== 1) return;
          update(e.clientY);
        }}
        className={`relative h-28 w-7 flex items-center justify-center touch-none ${
          disabled ? "opacity-35 cursor-not-allowed" : "cursor-ns-resize"
        }`}
      >
        <div className="w-[2px] h-full bg-sf-glass-active rounded-full" />
        {/* Side tick marks */}
        {[0.2, 0.5, 0.8].map((t) => (
          <div
            key={t}
            style={{ bottom: `${t * 100}%` }}
            className="absolute right-0.5 w-1.5 h-[1px] bg-white/[0.12] pointer-events-none"
          />
        ))}
        {/* Thumb */}
        <div
          style={{
            bottom: `calc(${Math.max(0, Math.min(1, frac)) * 100}% - 8px)`,
            boxShadow: glowColor && !disabled ? `0 0 8px ${glowColor}` : undefined,
          }}
          className="absolute w-3.5 h-4 rounded-full bg-sf-text border border-sf-bg pointer-events-none"
        />
      </div>
      <div className="mt-1.5 px-1.5 py-0.5 rounded-md bg-sf-input/85 text-[9px] font-mono sf-tabular text-sf-text w-full text-center truncate">
        {valueText}
      </div>
    </div>
  );
};

const EQ_PRESETS: { name: string; bands: EqBand[] }[] = [
  {
    name: "Vocal Clarity",
    bands: [
      { enabled: true, freq_hz: 85, gain_db: 0, q: 0.71, filter_type: "HighPass", color: "#3B82F6" },
      { enabled: true, freq_hz: 240, gain_db: -2.5, q: 1.2, filter_type: "Peak", color: "#A855F7" },
      { enabled: true, freq_hz: 3200, gain_db: 3.0, q: 1.1, filter_type: "Peak", color: "#C084FC" },
      { enabled: true, freq_hz: 8500, gain_db: 2.5, q: 0.7, filter_type: "HighShelf", color: "#EF4444" },
    ],
  },
  {
    name: "Warm Radio",
    bands: [
      { enabled: true, freq_hz: 70, gain_db: 0, q: 0.71, filter_type: "HighPass", color: "#3B82F6" },
      { enabled: true, freq_hz: 150, gain_db: 3.5, q: 0.8, filter_type: "LowShelf", color: "#A855F7" },
      { enabled: true, freq_hz: 520, gain_db: -2.5, q: 1.4, filter_type: "Peak", color: "#C084FC" },
      { enabled: true, freq_hz: 6500, gain_db: 2.0, q: 0.8, filter_type: "HighShelf", color: "#EF4444" },
    ],
  },
  {
    name: "Bass Boost",
    bands: [
      { enabled: true, freq_hz: 95, gain_db: 4.5, q: 0.8, filter_type: "LowShelf", color: "#3B82F6" },
      { enabled: true, freq_hz: 380, gain_db: -1.5, q: 1.0, filter_type: "Peak", color: "#A855F7" },
      { enabled: true, freq_hz: 9000, gain_db: 2.0, q: 0.7, filter_type: "HighShelf", color: "#EF4444" },
    ],
  },
];

export const EqEditor: React.FC<EqEditorProps> = ({
  hpfEnabled,
  hpfHz,
  bands,
  preSpectrum,
  postSpectrum,
  onChange,
}) => {
  const svgRef = useRef<SVGSVGElement>(null);
  const [selectedIdx, setSelectedIdx] = useState<number>(0);
  const [draggingIdx, setDraggingIdx] = useState<number | null>(null);
  const [openTypeIdx, setOpenTypeIdx] = useState<number | null>(null);

  const commitBands = (nextBands: EqBand[], nextHpf = hpfEnabled) => {
    onChange({ hpf_enabled: nextHpf, hpf_hz: hpfHz, bands: nextBands });
  };

  const updateBand = (idx: number, patch: Partial<EqBand>) => {
    const next = bands.map((b, i) => (i === idx ? { ...b, ...patch } : b));
    commitBands(next);
  };

  const addBand = (freqHz = 1000, gainDb = 0) => {
    if (bands.length >= 12) return;
    const color = EQ_BAND_COLORS[bands.length % EQ_BAND_COLORS.length];
    const next: EqBand[] = [
      ...bands,
      {
        enabled: true,
        freq_hz: Math.round(freqHz),
        gain_db: Math.round(gainDb * 10) / 10,
        q: 1.0,
        filter_type: "Peak",
        color,
      },
    ];
    commitBands(next);
    setSelectedIdx(next.length - 1);
  };

  const removeBand = (idx: number) => {
    const next = bands.filter((_, i) => i !== idx);
    commitBands(next);
    if (selectedIdx >= next.length) {
      setSelectedIdx(Math.max(0, next.length - 1));
    }
  };

  const clientToSvgPoint = (clientX: number, clientY: number) => {
    const svg = svgRef.current;
    if (!svg) return null;
    const rect = svg.getBoundingClientRect();
    const x = ((clientX - rect.left) / rect.width) * SVG_W;
    const y = ((clientY - rect.top) / rect.height) * SVG_H;
    return { x, y };
  };

  const handleGraphPointerMove = (e: React.PointerEvent<SVGSVGElement>) => {
    if (draggingIdx === null || e.buttons !== 1) return;
    const pt = clientToSvgPoint(e.clientX, e.clientY);
    if (!pt) return;
    const freq = Math.round(Math.max(20, Math.min(20000, xToFreq(pt.x))));
    const band = bands[draggingIdx];
    if (!band) return;
    if (filterSupportsGain(band.filter_type)) {
      const gain = Math.round(Math.max(-18, Math.min(18, yToDb(pt.y))) * 10) / 10;
      updateBand(draggingIdx, { freq_hz: freq, gain_db: gain });
    } else {
      updateBand(draggingIdx, { freq_hz: freq });
    }
  };

  // Compute 180 points for EQ curve
  const curveSamples = 180;
  const curvePts: { x: number; y: number }[] = [];
  for (let i = 0; i < curveSamples; i++) {
    const f = MIN_FREQ * Math.pow(MAX_FREQ / MIN_FREQ, i / (curveSamples - 1));
    const db = computeEqMagnitudeDb(f, hpfEnabled, hpfHz, bands);
    curvePts.push({ x: freqToX(f), y: dbToY(db) });
  }
  const curveLine = curvePts.map((p) => `${p.x.toFixed(1)},${p.y.toFixed(1)}`).join(" ");
  const zeroY = dbToY(0);
  const curveArea = `${PAD_L},${zeroY.toFixed(1)} ${curveLine} ${(PAD_L + PLOT_W).toFixed(1)},${zeroY.toFixed(1)}`;

  // Compute Pre & Post live spectrum paths
  const buildSpecPoints = (arr?: number[]) => {
    if (!arr || arr.length < 4) return null;
    return arr.map((db, i) => {
      const f = MIN_FREQ * Math.pow(MAX_FREQ / MIN_FREQ, (i + 0.5) / arr.length);
      return { x: freqToX(f), y: specDbToY(db) };
    });
  };
  const prePts = buildSpecPoints(preSpectrum);
  const postPts = buildSpecPoints(postSpectrum);
  const bottomY = PAD_T + PLOT_H;

  const preArea = prePts
    ? `${PAD_L},${bottomY} ${prePts.map((p) => `${p.x.toFixed(1)},${p.y.toFixed(1)}`).join(" ")} ${PAD_L + PLOT_W},${bottomY}`
    : null;
  const postArea = postPts
    ? `${PAD_L},${bottomY} ${postPts.map((p) => `${p.x.toFixed(1)},${p.y.toFixed(1)}`).join(" ")} ${PAD_L + PLOT_W},${bottomY}`
    : null;
  const postLine = postPts
    ? postPts.map((p) => `${p.x.toFixed(1)},${p.y.toFixed(1)}`).join(" ")
    : null;

  return (
    <div className="space-y-3 flex flex-col h-full">
      {/* Header Preset Bar */}
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex items-center gap-1.5 flex-wrap">
          <span className="text-[10px] font-mono text-sf-text-muted mr-1">PRESETS:</span>
          {EQ_PRESETS.map((p) => (
            <button
              key={p.name}
              onClick={() => commitBands(p.bands.map((b) => ({ ...b })), false)}
              className="px-2.5 py-1 rounded-lg bg-sf-glass hover:bg-sf-glass-hover active:scale-[0.97] text-[10px] font-mono text-sf-text hover:text-sf-accent transition duration-150 ease-sf-out"
            >
              {p.name}
            </button>
          ))}
        </div>

        <div className="flex items-center gap-2">
          {hpfEnabled && (
            <button
              onClick={() => commitBands(bands, false)}
              className="px-2.5 py-1 rounded-lg bg-sf-secondary/15 ring-1 ring-sf-secondary/35 text-[10px] font-mono sf-tabular text-sf-secondary transition duration-150 ease-sf-out active:scale-[0.97]"
              title="Disable legacy HPF (use High Pass band instead)"
            >
              LEGACY HPF {Math.round(hpfHz)}Hz ×
            </button>
          )}
          <button
            onClick={() =>
              commitBands(
                bands.map((b) => ({ ...b, gain_db: 0 })),
                false
              )
            }
            className="flex items-center gap-1 px-2.5 py-1 rounded-lg bg-sf-glass hover:bg-sf-glass-hover active:scale-[0.97] text-[10px] font-mono text-sf-text-muted hover:text-sf-text transition duration-150 ease-sf-out"
          >
            <RotateCcw className="w-3 h-3" />
            <span>FLAT</span>
          </button>
        </div>
      </div>

      {/* Interactive Spectrum & EQ Graph */}
      <div className="bg-sf-input/80 rounded-2xl p-2 relative overflow-hidden shrink-0">
        <svg
          ref={svgRef}
          viewBox={`0 0 ${SVG_W} ${SVG_H}`}
          onPointerMove={handleGraphPointerMove}
          onPointerUp={() => setDraggingIdx(null)}
          onDoubleClick={(e) => {
            const pt = clientToSvgPoint(e.clientX, e.clientY);
            if (!pt) return;
            addBand(xToFreq(pt.x), yToDb(pt.y));
          }}
          className="w-full h-[235px] select-none touch-none"
        >
          <defs>
            <linearGradient id="eqCurveFill" x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stopColor="var(--sf-accent)" stopOpacity="0.22" />
              <stop offset="50%" stopColor="var(--sf-accent)" stopOpacity="0.04" />
              <stop offset="100%" stopColor="var(--sf-secondary)" stopOpacity="0.16" />
            </linearGradient>
            <pattern
              id="cutHatch"
              width="6"
              height="6"
              patternTransform="rotate(45 0 0)"
              patternUnits="userSpaceOnUse"
            >
              <line x1="0" y1="0" x2="0" y2="6" stroke="var(--sf-secondary)" strokeOpacity="0.35" strokeWidth="2" />
            </pattern>
            <filter id="neonGlow" x="-10%" y="-20%" width="120%" height="140%">
              <feGaussianBlur stdDeviation="2.5" result="blur" />
              <feMerge>
                <feMergeNode in="blur" />
                <feMergeNode in="SourceGraphic" />
              </feMerge>
            </filter>
          </defs>

          {/* Horizontal dB grid */}
          {GRID_DBS.map((db) => {
            const y = dbToY(db);
            return (
              <g key={db}>
                <line
                  x1={PAD_L}
                  y1={y}
                  x2={PAD_L + PLOT_W}
                  y2={y}
                  stroke={db === 0 ? "var(--sf-border-strong)" : "var(--sf-border)"}
                  strokeWidth={db === 0 ? 1.2 : 1}
                />
                <text
                  x={PAD_L - 6}
                  y={y + 3}
                  textAnchor="end"
                  fill="var(--sf-text-dim)"
                  fontSize="9"
                  fontFamily="monospace"
                >
                  {db > 0 ? `+${db}` : db}
                </text>
              </g>
            );
          })}

          {/* Vertical Frequency grid */}
          {GRID_FREQS.map((f) => {
            const x = freqToX(f);
            return (
              <g key={f}>
                <line
                  x1={x}
                  y1={PAD_T}
                  x2={x}
                  y2={PAD_T + PLOT_H}
                  stroke="var(--sf-border)"
                  strokeWidth="1"
                />
                <text
                  x={x}
                  y={SVG_H - 6}
                  textAnchor="middle"
                  fill="var(--sf-text-dim)"
                  fontSize="9"
                  fontFamily="monospace"
                >
                  {f >= 1000 ? `${f / 1000}k` : f}
                </text>
              </g>
            );
          })}

          {/* Live Pre-EQ hatched spectrum (shows what was attenuated) */}
          {preArea && <polygon points={preArea} fill="url(#cutHatch)" />}

          {/* Live Post-EQ translucent accent spectrum */}
          {postArea && (
            <polygon points={postArea} fill="var(--sf-accent)" fillOpacity="0.20" />
          )}
          {postLine && (
            <polyline
              fill="none"
              stroke="var(--sf-accent)"
              strokeOpacity="0.55"
              strokeWidth="1.2"
              points={postLine}
            />
          )}

          {/* EQ Curve Fill + Glowing Line */}
          <polygon points={curveArea} fill="url(#eqCurveFill)" />
          <polyline
            fill="none"
            stroke="var(--sf-accent)"
            strokeWidth="2.5"
            filter="url(#neonGlow)"
            points={curveLine}
          />

          {/* Interactive Band Nodes */}
          {bands.map((b, idx) => {
            const color = b.color ?? EQ_BAND_COLORS[idx % EQ_BAND_COLORS.length];
            const cx = freqToX(b.freq_hz);
            const hasGain = filterSupportsGain(b.filter_type);
            const cy = hasGain ? dbToY(b.gain_db) : dbToY(0);
            const isSel = selectedIdx === idx;
            return (
              <g
                key={idx}
                style={{ cursor: "grab" }}
                onPointerDown={(e) => {
                  e.stopPropagation();
                  e.currentTarget.ownerSVGElement?.setPointerCapture(e.pointerId);
                  setSelectedIdx(idx);
                  setDraggingIdx(idx);
                }}
                onWheel={(e) => {
                  e.preventDefault();
                  const delta = e.deltaY < 0 ? 0.15 : -0.15;
                  updateBand(idx, {
                    q: Math.round(Math.max(0.1, Math.min(18, b.q + delta)) * 10) / 10,
                  });
                }}
              >
                {isSel && (
                  <circle
                    cx={cx}
                    cy={cy}
                    r={11}
                    fill={color}
                    fillOpacity={0.22}
                    stroke={color}
                    strokeOpacity={0.7}
                    strokeWidth={1.2}
                  />
                )}
                <circle
                  cx={cx}
                  cy={cy}
                  r={isSel ? 6 : 5}
                  fill={b.enabled ? color : "var(--sf-border-strong)"}
                  stroke="var(--sf-input)"
                  strokeWidth={1.5}
                />
              </g>
            );
          })}
        </svg>
        <div className="absolute top-2 right-3 text-[9px] font-mono text-sf-text-dim pointer-events-none">
          DRAG NODES · SCROLL = Q · DOUBLE-CLICK = ADD BAND
        </div>
      </div>

      {/* Band Vertical Strip Cards */}
      <div className="flex gap-2.5 overflow-x-auto sf-no-scrollbar pb-2 flex-1 min-h-[210px]">
        {bands.map((b, idx) => {
          const color = b.color ?? EQ_BAND_COLORS[idx % EQ_BAND_COLORS.length];
          const isSel = selectedIdx === idx;
          const hasGain = filterSupportsGain(b.filter_type);
          const ft = b.filter_type ?? "Peak";
          const ftLabel =
            EQ_FILTER_TYPES.find((x) => x.id === ft)?.label.toUpperCase() ?? "PEAK";

          const freqFrac =
            Math.log10(Math.max(MIN_FREQ, Math.min(MAX_FREQ, b.freq_hz)) / MIN_FREQ) /
            Math.log10(MAX_FREQ / MIN_FREQ);
          const gainFrac = (Math.max(-18, Math.min(18, b.gain_db)) + 18) / 36;
          const qFrac =
            Math.log10(Math.max(0.1, Math.min(18, b.q)) / 0.1) /
            Math.log10(18 / 0.1);

          return (
            <div
              key={idx}
              onClick={() => setSelectedIdx(idx)}
              style={{ borderLeftColor: color, borderLeftWidth: "3px" }}
              className={`w-[152px] shrink-0 rounded-xl p-2.5 flex flex-col justify-between relative transition duration-150 ease-sf-out ${
                isSel ? "bg-sf-glass-active ring-1 ring-sf-rim" : "bg-sf-glass hover:bg-sf-glass-hover"
              }`}
            >
              {/* Card Header */}
              <div className="flex items-center justify-between mb-2">
                <button
                  onClick={(e) => {
                    e.stopPropagation();
                    updateBand(idx, { enabled: !b.enabled });
                  }}
                  className="flex items-center gap-1.5"
                  title="Toggle Band On/Off"
                >
                  <span
                    style={{
                      backgroundColor: b.enabled ? color : "var(--sf-border-strong)",
                      boxShadow: b.enabled ? `0 0 6px ${color}` : undefined,
                    }}
                    className="w-2.5 h-2.5 rounded-full inline-block"
                  />
                  <span className="text-[10px] font-mono text-sf-text-muted">
                    B{idx + 1}
                  </span>
                </button>
                <button
                  onClick={(e) => {
                    e.stopPropagation();
                    removeBand(idx);
                  }}
                  className="text-sf-text-dim hover:text-sf-danger p-0.5"
                  title="Remove Band"
                >
                  <X className="w-3.5 h-3.5" />
                </button>
              </div>

              {/* 3 Vertical Studio Faders: FREQ / GAIN / Q */}
              <div className="flex gap-1.5 items-end justify-between mb-2.5">
                <VerticalMiniSlider
                  label="FREQ"
                  valueText={formatHz(b.freq_hz)}
                  frac={freqFrac}
                  glowColor={isSel ? color : undefined}
                  onFracChange={(f) =>
                    updateBand(idx, {
                      freq_hz: Math.round(MIN_FREQ * Math.pow(MAX_FREQ / MIN_FREQ, f)),
                    })
                  }
                />
                <VerticalMiniSlider
                  label="GAIN"
                  valueText={hasGain ? `${b.gain_db > 0 ? "+" : ""}${b.gain_db.toFixed(1)}` : "—"}
                  frac={hasGain ? gainFrac : 0.5}
                  disabled={!hasGain}
                  glowColor={isSel && hasGain ? color : undefined}
                  onFracChange={(f) =>
                    updateBand(idx, {
                      gain_db: Math.round((-18 + f * 36) * 10) / 10,
                    })
                  }
                />
                <VerticalMiniSlider
                  label="Q"
                  valueText={b.q.toFixed(1)}
                  frac={qFrac}
                  glowColor={isSel ? color : undefined}
                  onFracChange={(f) =>
                    updateBand(idx, {
                      q: Math.round(0.1 * Math.pow(18 / 0.1, f) * 10) / 10,
                    })
                  }
                />
              </div>

              {/* Filter Type Selector Pill + Dropdown Menu */}
              <div className="relative">
                <button
                  onClick={(e) => {
                    e.stopPropagation();
                    setOpenTypeIdx((prev) => (prev === idx ? null : idx));
                  }}
                  style={{
                    backgroundColor: openTypeIdx === idx ? "var(--sf-elevated)" : color,
                    color: openTypeIdx === idx ? "var(--sf-text)" : "#07090D",
                    borderColor: openTypeIdx === idx ? "var(--sf-accent)" : color,
                  }}
                  className="w-full py-1.5 px-2 rounded text-[10px] font-mono font-bold tracking-wider border flex items-center justify-center gap-1 transition"
                >
                  <span className="truncate">{ftLabel}</span>
                  {openTypeIdx === idx ? (
                    <ChevronUp className="w-3 h-3 shrink-0" />
                  ) : (
                    <ChevronDown className="w-3 h-3 shrink-0" />
                  )}
                </button>

                {openTypeIdx === idx && (
                  <div
                    onClick={(e) => e.stopPropagation()}
                    className="absolute bottom-full left-0 right-0 mb-1 sf-fluid-panel rounded-xl z-50 py-1 max-h-48 overflow-y-auto sf-no-scrollbar"
                  >
                    {EQ_FILTER_TYPES.map((item) => (
                      <button
                        key={item.id}
                        onClick={() => {
                          updateBand(idx, { filter_type: item.id as EqFilterType });
                          setOpenTypeIdx(null);
                        }}
                        className={`w-full text-left px-2.5 py-1.5 text-[11px] font-sans transition duration-150 ease-sf-out ${
                          ft === item.id
                            ? "bg-sf-accent/15 text-sf-accent rounded-md mx-1 w-[calc(100%-8px)] font-semibold"
                            : "text-sf-text hover:bg-sf-glass-hover"
                        }`}
                      >
                        {item.label}
                      </button>
                    ))}
                  </div>
                )}
              </div>
            </div>
          );
        })}

        {/* + ADD BAND card */}
        {bands.length < 12 && (
          <button
            onClick={() => addBand(1000, 0)}
            className="w-[120px] shrink-0 rounded-xl bg-sf-glass hover:bg-sf-glass-hover hover:ring-1 hover:ring-sf-accent/40 active:scale-[0.985] flex flex-col items-center justify-center gap-1.5 text-[11px] font-mono text-sf-text-muted hover:text-sf-accent transition duration-150 ease-sf-out"
          >
            <Plus className="w-4 h-4" />
            <span>+ ADD BAND</span>
          </button>
        )}
      </div>
    </div>
  );
};
