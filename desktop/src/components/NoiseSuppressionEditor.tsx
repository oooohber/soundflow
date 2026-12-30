import React from "react";
import { ChannelMeter, DspParams } from "../types/mixer";

type NsParams = Extract<DspParams, { type: "NoiseSuppression" }>;

interface NoiseSuppressionEditorProps {
  params: NsParams;
  meter?: ChannelMeter;
  onChange: (next: NsParams) => void;
}

export const NoiseSuppressionEditor: React.FC<NoiseSuppressionEditorProps> = ({
  params,
  meter,
  onChange,
}) => {
  const peakDb = Math.max(meter?.peak_l_db ?? -60, meter?.peak_r_db ?? -60);
  const levelNorm = Math.max(0, Math.min(1, (peakDb + 60) / 60));
  const effSuppress = params.strength * params.mix;

  // Render 24 harmonic/band activity bars visualizing voice pass-through vs noise floor suppression
  const bars = Array.from({ length: 24 }, (_, i) => {
    const voiceShape = Math.exp(-Math.pow((i - 8) / 6.5, 2));
    const noiseFloor = (1 - effSuppress * 0.88) * 0.35;
    const rawH = Math.min(1, noiseFloor + levelNorm * voiceShape * 0.95);
    const suppressedNoise = effSuppress * (1 - voiceShape) * 0.45;
    return { i, rawH, suppressedNoise };
  });

  return (
    <div className="flex flex-col lg:flex-row gap-6 h-full">
      <div className="flex-1 space-y-4 overflow-y-auto sf-no-scrollbar pr-2">
        <p className="text-xs text-sf-text-muted leading-relaxed">
          Powered by RNNoise neural network at 48 kHz. Isolates steady fans, keyboard clicks, and room hiss while preserving natural voice transients.
        </p>

        <div className="space-y-1">
          <div className="flex justify-between text-[11px] font-mono">
            <span className="text-sf-text-muted">SUPPRESSION STRENGTH</span>
            <span className="text-sf-text sf-tabular">{Math.round(params.strength * 100)}%</span>
          </div>
          <input
            type="range"
            min={0}
            max={1}
            step={0.01}
            value={params.strength}
            onChange={(e) => onChange({ ...params, strength: parseFloat(e.target.value) })}
            className="w-full accent-[var(--sf-accent)] h-1.5 bg-sf-glass-active rounded-full cursor-pointer"
          />
        </div>

        <div className="space-y-1">
          <div className="flex justify-between text-[11px] font-mono">
            <span className="text-sf-text-muted">DRY / WET MIX</span>
            <span className="text-sf-text sf-tabular">{Math.round(params.mix * 100)}%</span>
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
      </div>

      {/* Right Visual Panel */}
      <div className="w-full lg:w-[250px] shrink-0 bg-sf-input/80 rounded-2xl p-3 flex flex-col gap-3">
        <div className="flex items-center justify-between text-[10px] font-mono">
          <span className="text-sf-text-muted tracking-widest">RNNOISE AI MONITOR</span>
          <span className="text-sf-accent font-bold sf-tabular">
            {Math.round(effSuppress * 100)}% ACTIVE
          </span>
        </div>

        <div className="flex-1 min-h-[150px] bg-sf-bg/70 rounded-xl p-3 flex items-end gap-1">
          {bars.map((b) => (
            <div key={b.i} className="flex-1 h-full flex flex-col justify-end gap-[2px]">
              <div
                className="w-full rounded-t bg-sf-secondary/30 transition-all duration-75"
                style={{ height: `${Math.round(b.suppressedNoise * 100)}%` }}
              />
              <div
                className="w-full rounded-t bg-sf-accent transition-all duration-75"
                style={{ height: `${Math.max(4, Math.round(b.rawH * 100))}%` }}
              />
            </div>
          ))}
        </div>

        <div className="flex items-center justify-between text-[9px] font-mono text-sf-text-muted">
          <span className="flex items-center gap-1 text-sf-accent">
            <span className="w-2 h-2 rounded-sm bg-sf-accent" /> VOICE PASS
          </span>
          <span className="flex items-center gap-1 text-sf-secondary">
            <span className="w-2 h-2 rounded-sm bg-sf-secondary/60" /> NOISE REMOVED
          </span>
        </div>
      </div>
    </div>
  );
};
