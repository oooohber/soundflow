import {
  DspNodeConfig,
  DspNodeKind,
  DspParams,
  EqBand,
  EqFilterType,
  SaturatorType,
} from "../types/mixer";

export const EQ_BAND_COLORS = [
  "#3B82F6", // Blue
  "#A855F7", // Purple
  "#C084FC", // Violet
  "#EF4444", // Red
  "#2CE5A7", // Mint
  "#F59E0B", // Amber
  "#18BFFF", // Cyan
  "#EC4899", // Pink
];

export const EQ_FILTER_TYPES: { id: EqFilterType; label: string; usesGain: boolean }[] = [
  { id: "Peak", label: "Peak", usesGain: true },
  { id: "LowShelf", label: "Low Shelf", usesGain: true },
  { id: "HighShelf", label: "High Shelf", usesGain: true },
  { id: "HighPass", label: "High Pass", usesGain: false },
  { id: "LowPass", label: "Low Pass", usesGain: false },
  { id: "Notch", label: "Notch", usesGain: false },
  { id: "BandPass", label: "Band Pass", usesGain: false },
  { id: "AllPass", label: "All Pass", usesGain: false },
];

export function filterSupportsGain(t?: EqFilterType): boolean {
  const ft = t ?? "Peak";
  return ft === "Peak" || ft === "LowShelf" || ft === "HighShelf";
}

export function dbToPercent(db: number, min = -60, max = 12): number {
  const clamped = Math.max(min, Math.min(max, db));
  return ((clamped - min) / (max - min)) * 100;
}

export function percentToDb(pct: number, min = -60, max = 12): number {
  const clamped = Math.max(0, Math.min(100, pct));
  return min + (clamped / 100) * (max - min);
}

export function formatDb(db: number): string {
  if (db <= -59.5) return "-∞ dB";
  const sign = db > 0.05 ? "+" : "";
  return `${sign}${db.toFixed(1)} dB`;
}

export function formatHz(hz: number): string {
  if (hz >= 1000) {
    return `${(hz / 1000).toFixed(hz >= 10000 ? 0 : 1)}k`;
  }
  return `${Math.round(hz)}Hz`;
}

export function createDefaultNode(kind: DspNodeKind): DspNodeConfig {
  const id = crypto.randomUUID ? crypto.randomUUID() : `${kind}-${Date.now()}-${Math.random()}`;
  let params: DspParams;
  switch (kind) {
    case "Gain":
      params = { type: "Gain", gain_db: 0, pan: 0, mono: false };
      break;
    case "NoiseSuppression":
      params = { type: "NoiseSuppression", strength: 0.85, mix: 1.0 };
      break;
    case "Gate":
      params = {
        type: "Gate",
        threshold_db: -38,
        attack_ms: 8,
        hold_ms: 250,
        release_ms: 220,
        range_db: -80,
        hysteresis_db: 2,
        downward_expander: false,
        sidechain_hp_hz: 80,
        sidechain_lp_hz: 16000,
      };
      break;
    case "Compressor":
      params = {
        type: "Compressor",
        threshold_db: -20,
        ratio: 3.5,
        attack_ms: 10,
        release_ms: 120,
        knee_db: 6,
        makeup_db: 2,
        auto_makeup: false,
        sidechain_hp_hz: 20,
        sidechain_lp_hz: 20000,
      };
      break;
    case "Limiter":
      params = { type: "Limiter", ceiling_db: -1, release_ms: 60 };
      break;
    case "DeEsser":
      params = { type: "DeEsser", freq_hz: 6500, threshold_db: -24, range_db: -12 };
      break;
    case "Eq":
      params = {
        type: "Eq",
        hpf_enabled: false,
        hpf_hz: 85,
        bands: [
          { enabled: true, freq_hz: 85, gain_db: 0, q: 0.71, filter_type: "HighPass", color: "#3B82F6" },
          { enabled: true, freq_hz: 240, gain_db: -2.0, q: 1.1, filter_type: "Peak", color: "#A855F7" },
          { enabled: true, freq_hz: 1000, gain_db: 0, q: 1.0, filter_type: "Peak", color: "#C084FC" },
          { enabled: true, freq_hz: 7500, gain_db: 2.5, q: 0.8, filter_type: "HighShelf", color: "#EF4444" },
        ],
      };
      break;
    case "Saturator":
      params = {
        type: "Saturator",
        drive_db: 8,
        warmth: 0.35,
        tone_hz: 16000,
        mix: 0.65,
        output_db: 0,
        sat_type: "Transistor",
        bias: 0,
        oversampling: false,
      };
      break;
    case "Reverb":
      params = {
        type: "Reverb",
        room_size: 0.45,
        damping: 0.4,
        pre_delay_ms: 15,
        width: 0.85,
        low_cut_hz: 120,
        mix: 0.25,
      };
      break;
  }
  return { id, kind, bypassed: false, params };
}

export function evalSaturatorTransfer(
  x: number,
  driveDb: number,
  bias: number,
  warmth: number,
  satType: SaturatorType = "Tube"
): number {
  const b = bias * 0.45 + warmth * 0.12;
  const d = Math.pow(10, Math.max(0, Math.min(24, driveDb)) / 20);
  const norm = Math.max(1, Math.sqrt(d));
  const u = x * d + b;
  switch (satType) {
    case "Tape": {
      const y = u / (1 + Math.abs(u) * 0.55);
      const dc = b / (1 + Math.abs(b) * 0.55);
      return (y - dc) / norm;
    }
    case "Tube": {
      const asym = u >= 0 ? Math.tanh(u * 0.95) : Math.tanh(u * 1.15) * 0.92;
      const dc = b >= 0 ? Math.tanh(b * 0.95) : Math.tanh(b * 1.15) * 0.92;
      return (asym - dc) / norm;
    }
    case "Transistor":
      return (Math.tanh(u * 1.35) - Math.tanh(b * 1.35)) / norm;
    case "HardClip": {
      const y = Math.max(-0.85, Math.min(0.85, u));
      const dc = Math.max(-0.85, Math.min(0.85, b));
      return (y - dc) / norm;
    }
  }
}

export function evalCompressorTransferDb(
  inDb: number,
  thresholdDb: number,
  ratio: number,
  kneeDb: number
): number {
  const halfKnee = kneeDb * 0.5;
  const slope = 1 - 1 / Math.max(1, ratio);
  const over = inDb - thresholdDb;
  let gr = 0;
  if (kneeDb > 0.01 && Math.abs(over) < halfKnee) {
    const x = over + halfKnee;
    gr = (-slope * (x * x)) / (2 * kneeDb);
  } else if (over > 0) {
    gr = -slope * over;
  }
  return Math.max(-60, Math.min(0, inDb + gr));
}

export function nodeLabel(kind: DspNodeKind): string {
  switch (kind) {
    case "NoiseSuppression":
      return "NOISE SUPPRESSION";
    case "DeEsser":
      return "DE-ESSER";
    default:
      return kind.toUpperCase();
  }
}

interface BiquadCoeffs {
  b0: number;
  b1: number;
  b2: number;
  a1: number;
  a2: number;
}

const SR = 48000;

function bandToBiquad(band: EqBand, idx: number, total: number): BiquadCoeffs {
  const f = Math.max(20, Math.min(SR * 0.48, band.freq_hz));
  const q = Math.max(0.1, Math.min(20, band.q));
  const g = Math.max(-24, Math.min(24, band.gain_db));
  const ft: EqFilterType =
    band.filter_type ?? (idx === 0 ? "LowShelf" : idx === total - 1 && total >= 3 ? "HighShelf" : "Peak");

  const w0 = (2 * Math.PI * f) / SR;
  const cosW0 = Math.cos(w0);
  const sinW0 = Math.sin(w0);
  const alpha = sinW0 / (2 * q);
  const A = Math.pow(10, g / 40);

  let b0 = 1, b1 = 0, b2 = 0, a0 = 1, a1 = 0, a2 = 0;
  switch (ft) {
    case "Peak":
      a0 = 1 + alpha / A;
      b0 = (1 + alpha * A) / a0;
      b1 = (-2 * cosW0) / a0;
      b2 = (1 - alpha * A) / a0;
      a1 = (-2 * cosW0) / a0;
      a2 = (1 - alpha / A) / a0;
      break;
    case "LowShelf": {
      const al = (sinW0 / 2) * Math.sqrt(Math.max(0.01, (A + 1 / A) * (1 / Math.max(0.2, Math.min(4, q)) - 1) + 2));
      const k = 2 * Math.sqrt(A) * al;
      a0 = A + 1 + (A - 1) * cosW0 + k;
      b0 = (A * (A + 1 - (A - 1) * cosW0 + k)) / a0;
      b1 = (2 * A * (A - 1 - (A + 1) * cosW0)) / a0;
      b2 = (A * (A + 1 - (A - 1) * cosW0 - k)) / a0;
      a1 = (-2 * (A - 1 + (A + 1) * cosW0)) / a0;
      a2 = (A + 1 + (A - 1) * cosW0 - k) / a0;
      break;
    }
    case "HighShelf": {
      const al = (sinW0 / 2) * Math.sqrt(Math.max(0.01, (A + 1 / A) * (1 / Math.max(0.2, Math.min(4, q)) - 1) + 2));
      const k = 2 * Math.sqrt(A) * al;
      a0 = A + 1 - (A - 1) * cosW0 + k;
      b0 = (A * (A + 1 + (A - 1) * cosW0 + k)) / a0;
      b1 = (-2 * A * (A - 1 + (A + 1) * cosW0)) / a0;
      b2 = (A * (A + 1 + (A - 1) * cosW0 - k)) / a0;
      a1 = (2 * (A - 1 - (A + 1) * cosW0)) / a0;
      a2 = (A + 1 - (A - 1) * cosW0 - k) / a0;
      break;
    }
    case "HighPass":
      a0 = 1 + alpha;
      b0 = (1 + cosW0) * 0.5 / a0;
      b1 = -(1 + cosW0) / a0;
      b2 = (1 + cosW0) * 0.5 / a0;
      a1 = (-2 * cosW0) / a0;
      a2 = (1 - alpha) / a0;
      break;
    case "LowPass":
      a0 = 1 + alpha;
      b0 = (1 - cosW0) * 0.5 / a0;
      b1 = (1 - cosW0) / a0;
      b2 = (1 - cosW0) * 0.5 / a0;
      a1 = (-2 * cosW0) / a0;
      a2 = (1 - alpha) / a0;
      break;
    case "Notch":
      a0 = 1 + alpha;
      b0 = 1 / a0;
      b1 = (-2 * cosW0) / a0;
      b2 = 1 / a0;
      a1 = (-2 * cosW0) / a0;
      a2 = (1 - alpha) / a0;
      break;
    case "BandPass":
      a0 = 1 + alpha;
      b0 = alpha / a0;
      b1 = 0;
      b2 = -alpha / a0;
      a1 = (-2 * cosW0) / a0;
      a2 = (1 - alpha) / a0;
      break;
    case "AllPass":
      a0 = 1 + alpha;
      b0 = (1 - alpha) / a0;
      b1 = (-2 * cosW0) / a0;
      b2 = (1 + alpha) / a0;
      a1 = (-2 * cosW0) / a0;
      a2 = (1 - alpha) / a0;
      break;
  }
  return { b0, b1, b2, a1, a2 };
}

function evalBiquadMagDb(c: BiquadCoeffs, freq: number): number {
  const w = (2 * Math.PI * freq) / SR;
  const cw = Math.cos(w);
  const sw = Math.sin(w);
  const c2w = Math.cos(2 * w);
  const s2w = Math.sin(2 * w);

  const numRe = c.b0 + c.b1 * cw + c.b2 * c2w;
  const numIm = -c.b1 * sw - c.b2 * s2w;
  const denRe = 1 + c.a1 * cw + c.a2 * c2w;
  const denIm = -c.a1 * sw - c.a2 * s2w;

  const numSq = numRe * numRe + numIm * numIm;
  const denSq = Math.max(1e-12, denRe * denRe + denIm * denIm);
  const mag = Math.sqrt(numSq / denSq);
  return 20 * Math.log10(Math.max(1e-4, mag));
}

export function computeEqMagnitudeDb(
  freq: number,
  hpfEnabled: boolean,
  hpfHz: number,
  bands: EqBand[]
): number {
  let db = 0;
  if (hpfEnabled) {
    const hpfBiquad = bandToBiquad(
      { enabled: true, freq_hz: hpfHz, gain_db: 0, q: 0.707, filter_type: "HighPass" },
      0,
      1
    );
    db += evalBiquadMagDb(hpfBiquad, freq);
  }
  for (let i = 0; i < bands.length; i++) {
    const b = bands[i];
    if (!b.enabled) continue;
    db += evalBiquadMagDb(bandToBiquad(b, i, bands.length), freq);
  }
  return Math.max(-24, Math.min(24, db));
}
