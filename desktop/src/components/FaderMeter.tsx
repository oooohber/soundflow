import React, { useCallback, useRef, useState } from "react";
import { dbToPercent, percentToDb } from "../utils/dspMath";

interface FaderMeterProps {
  valueDb: number;
  peakLDb: number;
  peakRDb: number;
  onChange: (db: number) => void;
  accent?: "primary" | "secondary" | "mint" | "cyan";
  heightClass?: string;
  showTicks?: boolean;
}

const TICKS = [12, 6, 0, -6, -12, -20, -40, -60];
const PEAK_HOLD_MS = 700;
const PEAK_DECAY_DB_PER_SEC = 24;
const PEAK_FLOOR_DB = -58;

interface PeakHoldState {
  db: number;
  holdUntil: number;
  lastTs: number;
}

function advancePeakHold(state: PeakHoldState, liveDb: number, now: number): number {
  const dtSec = state.lastTs > 0 ? Math.min(0.25, Math.max(0, (now - state.lastTs) / 1000)) : 0;
  state.lastTs = now;

  if (liveDb >= state.db) {
    state.db = liveDb;
    state.holdUntil = now + PEAK_HOLD_MS;
  } else if (now >= state.holdUntil && state.db > PEAK_FLOOR_DB) {
    const decayed = state.db - dtSec * PEAK_DECAY_DB_PER_SEC;
    state.db = Math.max(liveDb, decayed);
    if (state.db <= PEAK_FLOOR_DB && liveDb <= PEAK_FLOOR_DB) {
      state.db = -60;
    }
  } else if (state.db <= PEAK_FLOOR_DB && liveDb <= PEAK_FLOOR_DB) {
    state.db = -60;
  }
  return state.db;
}

function peakCapColor(db: number, isSecondary: boolean): string {
  if (db >= 0) return "var(--sf-danger)";
  if (db > -6) return "var(--sf-warn)";
  return isSecondary ? "var(--sf-secondary)" : "var(--sf-accent)";
}

export const FaderMeter: React.FC<FaderMeterProps> = ({
  valueDb,
  peakLDb,
  peakRDb,
  onChange,
  accent = "primary",
  heightClass = "flex-1 min-h-[150px]",
  showTicks = true,
}) => {
  const trackRef = useRef<HTMLDivElement>(null);
  const peakHoldLRef = useRef<PeakHoldState>({ db: -60, holdUntil: 0, lastTs: 0 });
  const peakHoldRRef = useRef<PeakHoldState>({ db: -60, holdUntil: 0, lastTs: 0 });
  const [isDragging, setIsDragging] = useState(false);

  const now = typeof performance !== "undefined" ? performance.now() : Date.now();
  const holdLDb = advancePeakHold(peakHoldLRef.current, peakLDb, now);
  const holdRDb = advancePeakHold(peakHoldRRef.current, peakRDb, now);

  const updateFromClientY = useCallback(
    (clientY: number) => {
      const el = trackRef.current;
      if (!el) return;
      const rect = el.getBoundingClientRect();
      const pct = ((rect.bottom - clientY) / rect.height) * 100;
      const db = Math.round(percentToDb(pct) * 10) / 10;
      onChange(db);
    },
    [onChange]
  );

  const handlePointerDown = (e: React.PointerEvent<HTMLDivElement>) => {
    e.currentTarget.setPointerCapture(e.pointerId);
    setIsDragging(true);
    updateFromClientY(e.clientY);
  };

  const handlePointerMove = (e: React.PointerEvent<HTMLDivElement>) => {
    if (e.buttons !== 1) return;
    updateFromClientY(e.clientY);
  };

  const handlePointerUpOrCancel = () => {
    setIsDragging(false);
  };

  const handleWheel = (e: React.WheelEvent<HTMLDivElement>) => {
    e.preventDefault();
    e.stopPropagation();
    const delta = e.deltaY < 0 ? 1.0 : -1.0;
    onChange(Math.max(-60, Math.min(12, Math.round((valueDb + delta) * 10) / 10)));
  };

  const thumbPct = dbToPercent(valueDb);
  const meterLPct = dbToPercent(peakLDb);
  const meterRPct = dbToPercent(peakRDb);
  const holdLPct = dbToPercent(holdLDb);
  const holdRPct = dbToPercent(holdRDb);
  const atUnity = Math.abs(valueDb) <= 0.05;

  const isSecondary = accent === "secondary" || accent === "cyan";
  const accentRgbVar = isSecondary ? "var(--sf-secondary-rgb)" : "var(--sf-accent-rgb)";
  const accentVar = isSecondary ? "var(--sf-secondary)" : "var(--sf-accent)";

  const barGradient = isSecondary
    ? "linear-gradient(to top, var(--sf-meter-secondary-low) 0%, var(--sf-meter-secondary-high) 72%, var(--sf-warn) 90%, var(--sf-danger) 100%)"
    : "linear-gradient(to top, var(--sf-meter-primary-low) 0%, var(--sf-meter-primary-high) 72%, var(--sf-warn) 90%, var(--sf-danger) 100%)";

  return (
    <div className={`relative flex items-stretch justify-center w-full ${heightClass} py-3 my-1 min-h-0`}>
      {/* Crisp tabular dB ticks */}
      {showTicks && (
        <div className="relative h-full w-6 mr-1.5 text-[8.5px] font-mono sf-tabular select-none">
          {TICKS.map((t) => (
            <span
              key={t}
              style={{ bottom: `${dbToPercent(t)}%` }}
              className={`absolute right-0.5 translate-y-1/2 leading-none ${
                t === 0 ? "text-sf-text-muted font-semibold" : "text-sf-text-dim"
              }`}
            >
              {t > 0 ? `+${t}` : t}
            </span>
          ))}
        </div>
      )}

      {/* Track + dual stereo meter */}
      <div
        ref={trackRef}
        data-fader-wheel="true"
        onPointerDown={handlePointerDown}
        onPointerMove={handlePointerMove}
        onPointerUp={handlePointerUpOrCancel}
        onPointerCancel={handlePointerUpOrCancel}
        onLostPointerCapture={handlePointerUpOrCancel}
        onDoubleClick={() => onChange(0)}
        onWheel={handleWheel}
        title="Drag to adjust · Double-click to reset 0 dB"
        className="relative h-full w-9 flex items-center justify-center cursor-ns-resize touch-none"
      >
        {/* Subtle 0 dB unity hairline tick */}
        <div
          style={{ bottom: `${dbToPercent(0)}%` }}
          className="absolute left-0 right-0 h-px bg-white/[0.16] pointer-events-none"
        />

        {/* Borderless recessed stereo VU trough */}
        <div className="relative h-full flex gap-[2.5px] items-end bg-sf-input/90 rounded-full px-[3.5px] py-[3px]">
          <div className="relative w-[4.5px] h-full rounded-full overflow-hidden">
            <div
              className="absolute bottom-0 left-0 right-0 rounded-full transition-[height] duration-75"
              style={{ height: `${meterLPct}%`, background: barGradient }}
            />
            {holdLDb > PEAK_FLOOR_DB && (
              <div
                className="absolute left-0 right-0 h-[2px] rounded-full pointer-events-none"
                style={{
                  bottom: `min(calc(100% - 2px), ${holdLPct}%)`,
                  backgroundColor: peakCapColor(holdLDb, isSecondary),
                }}
              />
            )}
          </div>
          <div className="relative w-[4.5px] h-full rounded-full overflow-hidden">
            <div
              className="absolute bottom-0 left-0 right-0 rounded-full transition-[height] duration-75"
              style={{ height: `${meterRPct}%`, background: barGradient }}
            />
            {holdRDb > PEAK_FLOOR_DB && (
              <div
                className="absolute left-0 right-0 h-[2px] rounded-full pointer-events-none"
                style={{
                  bottom: `min(calc(100% - 2px), ${holdRPct}%)`,
                  backgroundColor: peakCapColor(holdRDb, isSecondary),
                }}
              />
            )}
          </div>
        </div>

        {/* Brushed metallic floating pill thumb */}
        <div
          style={{
            bottom: `calc(${thumbPct}% - 8px)`,
            boxShadow: isDragging
              ? `0 0 0 3px rgb(${accentRgbVar} / 0.28), 0 0 12px rgb(${accentRgbVar} / 0.22), 0 3px 10px rgba(0,0,0,0.55)`
              : "0 2px 8px rgba(0,0,0,0.5), inset 0 1px 0 rgba(255,255,255,0.8)",
          }}
          className={`absolute left-1/2 -translate-x-1/2 w-[28px] h-[16px] rounded-full bg-gradient-to-b from-[#F4F7FB] via-[#D8E0EA] to-[#B6C1CF] flex items-center justify-center pointer-events-none transition-[transform,box-shadow] duration-150 ease-sf-out ${
            isDragging ? "scale-[1.08]" : "scale-100"
          }`}
        >
          <div
            className="w-3 h-[2px] rounded-full transition-[background-color] duration-150 ease-sf-out"
            style={{
              backgroundColor: isDragging
                ? accentVar
                : atUnity
                  ? `rgb(${accentRgbVar} / 0.65)`
                  : "rgba(20, 24, 31, 0.72)",
            }}
          />
        </div>
      </div>
    </div>
  );
};
