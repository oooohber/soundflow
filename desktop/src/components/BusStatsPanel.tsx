import React from "react";
import { Minus, Plus, X } from "lucide-react";
import {
  BusConfig,
  BusStatsSnapshot,
  ChannelMeter,
  ChannelStripConfig,
} from "../types/mixer";

interface BusStatsPanelProps {
  bus: BusConfig;
  stats?: BusStatsSnapshot;
  routedInputs: ChannelStripConfig[];
  inputMeters: Record<string, ChannelMeter>;
  onChangeTarget: (target: number | null) => void;
  onReset: () => void;
  onClose: () => void;
}

const TARGET_STEPS: Array<number | null> = [null, -24, -23, -20, -18, -16, -14, -12];

function formatDuration(secs: number): string {
  const h = Math.floor(secs / 3600);
  const m = Math.floor((secs % 3600) / 60);
  const s = secs % 60;
  if (h > 0) return `${h}h ${m}m`;
  if (m > 0) return `${m}m ${s}s`;
  return `${s}s`;
}

function fmtLufs(v: number | null | undefined): string {
  if (v === null || v === undefined || v <= -139.0) return "--";
  return `${v.toFixed(1)} LUFS`;
}

export const BusStatsPanel: React.FC<BusStatsPanelProps> = ({
  bus,
  stats,
  routedInputs,
  inputMeters,
  onChangeTarget,
  onReset,
  onClose,
}) => {
  const target = bus.target_lufs ?? null;
  const currentStepIdx = TARGET_STEPS.findIndex((t) => t === target);

  const stepTarget = (dir: -1 | 1) => {
    if (currentStepIdx === -1) {
      onChangeTarget(dir > 0 ? -24 : null);
      return;
    }
    const nextIdx = Math.max(0, Math.min(TARGET_STEPS.length - 1, currentStepIdx + dir));
    onChangeTarget(TARGET_STEPS[nextIdx]);
  };

  const momentary = stats?.momentary_lufs ?? -140.0;
  const barMin = -30;
  const barMax = -6;
  const barFrac = Math.max(0, Math.min(1, (momentary - barMin) / (barMax - barMin)));
  const targetFrac =
    target !== null
      ? Math.max(0, Math.min(1, (target - barMin) / (barMax - barMin)))
      : null;

  // 5-min chart geometry
  const hist = stats?.history_5m ?? [];
  const W = 280;
  const H = 96;
  const padL = 24;
  const padT = 8;
  const padB = 14;
  const plotW = W - padL - 6;
  const plotH = H - padT - padB;
  const chartMin = -32;
  const chartMax = -4;
  const valToY = (v: number) => {
    const c = Math.max(chartMin, Math.min(chartMax, v));
    return padT + ((chartMax - c) / (chartMax - chartMin)) * plotH;
  };

  const points =
    hist.length > 1
      ? hist
          .map((v, i) => {
            const x = padL + (i / (hist.length - 1)) * plotW;
            const y = valToY(v);
            return `${x.toFixed(1)},${y.toFixed(1)}`;
          })
          .join(" ")
      : `${padL},${valToY(momentary).toFixed(1)} ${padL + plotW},${valToY(momentary).toFixed(1)}`;

  const drift = stats?.drift_db ?? null;
  const driftStr =
    drift === null
      ? "--"
      : `${drift >= 0 ? "+" : ""}${drift.toFixed(1)} dB`;

  return (
    <div className="w-[330px] sf-fluid-panel rounded-2xl p-4 text-xs select-none">
      {/* Header */}
      <div className="flex items-center justify-between gap-2 mb-2.5">
        <span className="text-sm font-bold text-sf-secondary tracking-wide">
          {bus.name}
        </span>

        <div className="flex items-center gap-1 text-[11px] font-mono">
          <span className="text-sf-text-muted">Target</span>
          <button
            onClick={() => stepTarget(-1)}
            className="p-1 rounded-md text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-hover transition duration-150 ease-sf-out active:scale-[0.95]"
            title="Lower Target LUFS"
          >
            <Minus className="w-3 h-3" />
          </button>
          <span className="px-2 py-0.5 rounded-lg bg-sf-glass text-sf-text min-w-[44px] text-center sf-tabular">
            {target === null ? "None" : target}
          </span>
          <button
            onClick={() => stepTarget(1)}
            className="p-1 rounded-md text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-hover transition duration-150 ease-sf-out active:scale-[0.95]"
            title="Raise Target LUFS"
          >
            <Plus className="w-3 h-3" />
          </button>
          <span className="text-sf-text-muted">LUFS</span>
        </div>

        <button
          onClick={onClose}
          className="text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-hover p-1 rounded-lg transition duration-150 ease-sf-out active:scale-[0.95]"
          title="Close Stats"
        >
          <X className="w-4 h-4" />
        </button>
      </div>

      {/* Big Momentary LUFS Readout */}
      <div className="flex items-baseline gap-2 mb-2.5">
        <span className="text-[34px] leading-none font-mono font-semibold text-sf-text tracking-tight sf-tabular">
          {momentary.toFixed(1)}
        </span>
        <span className="text-xs font-mono text-sf-text-muted">LUFS</span>
      </div>

      {/* Horizontal LUFS Meter Bar */}
      <div className="mb-3">
        <div className="relative h-2 bg-sf-input/85 rounded-full overflow-hidden">
          <div
            className="h-full transition-[width] duration-75"
            style={{
              width: `${barFrac * 100}%`,
              background:
                "linear-gradient(to right, var(--sf-meter-secondary-low), var(--sf-secondary), var(--sf-accent))",
            }}
          />
          {targetFrac !== null && (
            <div
              style={{ left: `${targetFrac * 100}%` }}
              className="absolute top-0 bottom-0 w-[2px] bg-sf-warn"
            />
          )}
        </div>
        <div className="flex justify-between text-[9px] font-mono text-sf-text-dim mt-1 sf-tabular">
          <span>-30</span>
          <span>-24</span>
          <span>-18</span>
          <span>-12</span>
          <span>-6</span>
        </div>
      </div>

      {/* 5-min History Line Graph */}
      <div className="bg-sf-input/80 rounded-xl p-2 mb-3">
        <svg viewBox={`0 0 ${W} ${H}`} className="w-full h-24">
          {[-6, -18, -30].map((v) => {
            const y = valToY(v);
            return (
              <g key={v}>
                <line
                  x1={padL}
                  y1={y}
                  x2={padL + plotW}
                  y2={y}
                  stroke="rgba(255,255,255,0.06)"
                  strokeDasharray="2 3"
                />
                <text
                  x={padL - 4}
                  y={y + 3}
                  textAnchor="end"
                  fill="var(--sf-text-dim)"
                  fontSize="8"
                  fontFamily="monospace"
                >
                  {v}
                </text>
              </g>
            );
          })}
          {target !== null && (
            <line
              x1={padL}
              y1={valToY(target)}
              x2={padL + plotW}
              y2={valToY(target)}
              stroke="var(--sf-warn)"
              strokeOpacity="0.65"
              strokeDasharray="3 3"
            />
          )}
          <polyline
            fill="none"
            stroke="var(--sf-secondary)"
            strokeWidth="1.6"
            points={points}
          />
        </svg>
        <div className="flex justify-between text-[9px] font-mono text-sf-text-dim px-1">
          <span>5 min ago</span>
          <span>Now</span>
        </div>
      </div>

      {/* Routed Inputs + Metrics */}
      <div className="space-y-1.5 text-[11px] font-mono border-t border-white/[0.06] pt-2.5 sf-tabular">
        {routedInputs.map((inp) => {
          const lufs = inputMeters[inp.id]?.lufs_momentary ?? -140.0;
          return (
            <div key={inp.id} className="flex items-center justify-between">
              <span className="text-sf-text-muted font-sans truncate max-w-[140px]">
                {inp.name}
              </span>
              <span className="text-sf-text">{lufs.toFixed(1)} LUFS</span>
            </div>
          );
        })}

        <div className="flex items-center justify-between pt-1">
          <span className="text-sf-text-muted font-sans">Peak</span>
          <span className="text-sf-text">
            {stats?.peak_db !== null && stats?.peak_db !== undefined
              ? `${stats.peak_db.toFixed(1)} dB`
              : "--"}
          </span>
        </div>

        <div className="flex items-center justify-between">
          <span className="text-sf-text-muted font-sans">Last 10 min</span>
          <span className="text-sf-text">{fmtLufs(stats?.last_10m_lufs)}</span>
        </div>

        <div className="flex items-center justify-between">
          <div className="flex items-center gap-2">
            <span className="text-sf-text-muted font-sans">Session</span>
            <span className="text-sf-text-dim">
              {formatDuration(stats?.session_secs ?? 0)}
            </span>
          </div>
          <div className="flex items-center gap-2">
            <span className="text-sf-text">{fmtLufs(stats?.session_lufs)}</span>
            <button
              onClick={onReset}
              className="text-sf-text-muted hover:text-sf-text underline text-[10px]"
            >
              Reset
            </button>
          </div>
        </div>

        <div className="flex items-center justify-between">
          <span className="text-sf-text-muted font-sans">Drift</span>
          <span
            className={
              drift === null
                ? "text-sf-text-muted"
                : Math.abs(drift) <= 1.5
                ? "text-sf-ok"
                : Math.abs(drift) <= 3.5
                ? "text-sf-warn"
                : "text-sf-danger"
            }
          >
            {driftStr}
          </span>
        </div>
      </div>
    </div>
  );
};
