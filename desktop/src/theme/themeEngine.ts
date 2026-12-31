import {
  BgTone,
  ColorIntensity,
  InterfaceMode,
  PaletteHarmony,
  PalettePreset,
  UiSettings,
} from "../types/mixer";

export type Rgb = [number, number, number];
export type Oklch = [number, number, number]; // [L (0..1), C (0..~0.4), H (0..360)]

export interface PalettePresetDef {
  id: Exclude<PalettePreset, "custom">;
  label: string;
  desc: string;
  primary: string;
  secondary: string;
  tertiary: string;
}

export interface SurfacePalette {
  bg: string;
  panel: string;
  surface: string;
  elevated: string;
  input: string;
  border: string;
  borderStrong: string;
  text: string;
  textMuted: string;
  textDim: string;
}

export interface ResolvedTheme extends SurfacePalette {
  accent: string;
  accentFg: string;
  secondary: string;
  secondaryFg: string;
  tertiary: string;
  tertiaryFg: string;
  ok: string;
  warn: string;
  danger: string;
  meterPrimaryLow: string;
  meterPrimaryHigh: string;
  meterSecondaryLow: string;
  meterSecondaryHigh: string;
}

export interface UiThemeSnapshot {
  bg: string;
  panel: string;
  surface: string;
  elevated: string;
  input: string;
  border: string;
  border_strong: string;
  text: string;
  text_muted: string;
  text_dim: string;
  accent: string;
  accent_fg: string;
  secondary: string;
  secondary_fg: string;
  tertiary: string;
  tertiary_fg: string;
  ok: string;
  warn: string;
  danger: string;
}

export function toUiThemeSnapshot(theme: ResolvedTheme): UiThemeSnapshot {
  return {
    bg: theme.bg,
    panel: theme.panel,
    surface: theme.surface,
    elevated: theme.elevated,
    input: theme.input,
    border: theme.border,
    border_strong: theme.borderStrong,
    text: theme.text,
    text_muted: theme.textMuted,
    text_dim: theme.textDim,
    accent: theme.accent,
    accent_fg: theme.accentFg,
    secondary: theme.secondary,
    secondary_fg: theme.secondaryFg,
    tertiary: theme.tertiary,
    tertiary_fg: theme.tertiaryFg,
    ok: theme.ok,
    warn: theme.warn,
    danger: theme.danger,
  };
}

export const STORAGE_KEY = "soundflow_ui_settings";

export const PALETTE_PRESETS: PalettePresetDef[] = [
  {
    id: "studio",
    label: "Studio Mint",
    desc: "Equilibrado • Pro Audio",
    primary: "#2DD4A0",
    secondary: "#4FA8D8",
    tertiary: "#9089E8",
  },
  {
    id: "linear",
    label: "Indigo Linear",
    desc: "Frio • Minimalista",
    primary: "#6E7BF2",
    secondary: "#56A8E8",
    tertiary: "#B084F5",
  },
  {
    id: "nord",
    label: "Nordic Ice",
    desc: "Ártico • Suave",
    primary: "#67C6D6",
    secondary: "#7A9EE6",
    tertiary: "#A799D8",
  },
  {
    id: "amber",
    label: "Analog Warm",
    desc: "Hardware • Quente",
    primary: "#E89B3C",
    secondary: "#D97757",
    tertiary: "#D4B46A",
  },
  {
    id: "rose",
    label: "Crimson Dusk",
    desc: "Elegante • Noturno",
    primary: "#E86B86",
    secondary: "#A87CE8",
    tertiary: "#E59572",
  },
  {
    id: "violet",
    label: "Velvet Pulse",
    desc: "Estúdio • Profundo",
    primary: "#A484F5",
    secondary: "#6C98F0",
    tertiary: "#D97CC4",
  },
  {
    id: "sage",
    label: "Forest Sage",
    desc: "Orgânico • Calmo",
    primary: "#5CC489",
    secondary: "#C9A45C",
    tertiary: "#55AEB0",
  },
  {
    id: "mono",
    label: "Monochrome Pro",
    desc: "Grafite • Puro",
    primary: "#DCE2EC",
    secondary: "#8E9AB0",
    tertiary: "#B5AA9C",
  },
];

export const HARMONY_OPTIONS: { id: PaletteHarmony; label: string }[] = [
  { id: "preset", label: "Padrão" },
  { id: "analogous", label: "Análoga" },
  { id: "complementary", label: "Complementar" },
  { id: "triadic", label: "Tríade" },
  { id: "monochrome", label: "Monocromática" },
];

export const BG_TONE_OPTIONS: {
  id: BgTone;
  label: string;
  desc: string;
  swatch: string;
}[] = [
  { id: "obsidian", label: "Obsidian", desc: "Slate escuro", swatch: "#0B0D11" },
  { id: "carbon", label: "Carbon", desc: "Neutro puro", swatch: "#101113" },
  { id: "midnight", label: "Midnight", desc: "Azul profundo", swatch: "#070A12" },
  { id: "tinted", label: "Adaptativo", desc: "Segue a cor", swatch: "#13171D" },
];

export const INTENSITY_OPTIONS: {
  id: ColorIntensity;
  label: string;
  multiplier: number;
}[] = [
  { id: "soft", label: "Suave", multiplier: 0.7 },
  { id: "balanced", label: "Equilibrado", multiplier: 1.0 },
  { id: "vibrant", label: "Vibrante", multiplier: 1.18 },
];

const FIXED_SURFACES: Record<Exclude<BgTone, "tinted">, SurfacePalette> = {
  obsidian: {
    bg: "#0B0D11",
    panel: "#0F1217",
    surface: "#14181F",
    elevated: "#1B212B",
    input: "#080A0D",
    border: "#212834",
    borderStrong: "#313B4C",
    text: "#E8EDF4",
    textMuted: "#8C96A6",
    textDim: "#5D6777",
  },
  carbon: {
    bg: "#101113",
    panel: "#151619",
    surface: "#1B1C20",
    elevated: "#23252A",
    input: "#0C0D0F",
    border: "#282A30",
    borderStrong: "#3A3D46",
    text: "#ECEEF2",
    textMuted: "#93969F",
    textDim: "#646770",
  },
  midnight: {
    bg: "#070A12",
    panel: "#0B101D",
    surface: "#101728",
    elevated: "#172136",
    input: "#060910",
    border: "#1D2940",
    borderStrong: "#2E3F5E",
    text: "#E6ECF7",
    textMuted: "#8896B0",
    textDim: "#596782",
  },
};

export const DEFAULT_UI_SETTINGS: UiSettings = {
  palette: "studio",
  customColor: "#2DD4A0",
  harmony: "preset",
  bgTone: "obsidian",
  intensity: "balanced",
  density: "compact",
  corners: "rounded",
  showFaderTicks: true,
  interfaceMode: "default",
};

// ---------------- Color Math (sRGB <-> Linear <-> OKLab <-> OKLCH) ----------------

function clamp(v: number, min: number, max: number): number {
  return Math.min(max, Math.max(min, v));
}

function wrapHue(h: number): number {
  const m = h % 360;
  return m < 0 ? m + 360 : m;
}

export function normalizeHex(hex: string | undefined, fallback = "#2DD4A0"): string {
  if (!hex) return fallback;
  const cleaned = hex.trim().replace(/^#/, "");
  if (/^[0-9a-fA-F]{6}$/.test(cleaned)) {
    return `#${cleaned.toUpperCase()}`;
  }
  if (/^[0-9a-fA-F]{3}$/.test(cleaned)) {
    const expanded = cleaned
      .split("")
      .map((c) => c + c)
      .join("");
    return `#${expanded.toUpperCase()}`;
  }
  return fallback;
}

export function isValidHex(hex: string): boolean {
  return /^#?([0-9a-fA-F]{3}|[0-9a-fA-F]{6})$/.test(hex.trim());
}

export function hexToRgb(hex: string): Rgb {
  const norm = normalizeHex(hex);
  const n = parseInt(norm.slice(1), 16);
  return [(n >> 16) & 255, (n >> 8) & 255, n & 255];
}

export function rgbToHex(r: number, g: number, b: number): string {
  const toByte = (v: number) =>
    clamp(Math.round(v), 0, 255).toString(16).padStart(2, "0").toUpperCase();
  return `#${toByte(r)}${toByte(g)}${toByte(b)}`;
}

/** Space-separated RGB triplet required by Tailwind v3 rgb(var(--sf-*-rgb) / <alpha-value>) */
export function rgbToTriplet(r: number, g: number, b: number): string {
  return `${clamp(Math.round(r), 0, 255)} ${clamp(Math.round(g), 0, 255)} ${clamp(Math.round(b), 0, 255)}`;
}

function hexToTriplet(hex: string): string {
  const [r, g, b] = hexToRgb(hex);
  return rgbToTriplet(r, g, b);
}

function srgbToLinear(c: number): number {
  return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
}

function linearToSrgb(c: number): number {
  const v = clamp(c, 0, 1);
  return v <= 0.0031308 ? 12.92 * v : 1.055 * Math.pow(v, 1 / 2.4) - 0.055;
}

function linearRgbToOklab(r: number, g: number, b: number): [number, number, number] {
  const l = 0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b;
  const m = 0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b;
  const s = 0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b;

  const l_ = Math.cbrt(l);
  const m_ = Math.cbrt(m);
  const s_ = Math.cbrt(s);

  return [
    0.2104542553 * l_ + 0.793617785 * m_ - 0.0040720468 * s_,
    1.9779984951 * l_ - 2.428592205 * m_ + 0.4505937099 * s_,
    0.0259040371 * l_ + 0.7827717662 * m_ - 0.808675766 * s_,
  ];
}

function oklabToLinearRgb(L: number, a: number, b: number): [number, number, number] {
  const l_ = L + 0.3963377774 * a + 0.2158037573 * b;
  const m_ = L - 0.1055613458 * a - 0.0638541728 * b;
  const s_ = L - 0.0894841775 * a - 1.291485548 * b;

  const l = l_ * l_ * l_;
  const m = m_ * m_ * m_;
  const s = s_ * s_ * s_;

  return [
    4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s,
    -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
    -0.0041960863 * l - 0.7034186147 * m + 1.707614701 * s,
  ];
}

function inLinearGamut(r: number, g: number, b: number): boolean {
  const eps = 1e-4;
  return r >= -eps && r <= 1 + eps && g >= -eps && g <= 1 + eps && b >= -eps && b <= 1 + eps;
}

export function hexToOklch(hex: string): Oklch {
  const [r, g, b] = hexToRgb(hex);
  const [L, a, ob] = linearRgbToOklab(
    srgbToLinear(r / 255),
    srgbToLinear(g / 255),
    srgbToLinear(b / 255)
  );
  const C = Math.hypot(a, ob);
  const H = C < 1e-4 ? 0 : wrapHue((Math.atan2(ob, a) * 180) / Math.PI);
  return [L, C, H];
}

export function oklchToRgb(L: number, C: number, H: number): Rgb {
  const clampedL = clamp(L, 0, 1);
  const safeC = Math.max(0, C);
  const rad = (wrapHue(H) * Math.PI) / 180;
  const cosH = Math.cos(rad);
  const sinH = Math.sin(rad);

  const test = (chroma: number) =>
    oklabToLinearRgb(clampedL, chroma * cosH, chroma * sinH);

  let rgbLin = test(safeC);
  if (!inLinearGamut(rgbLin[0], rgbLin[1], rgbLin[2])) {
    let lo = 0;
    let hi = safeC;
    for (let i = 0; i < 18; i++) {
      const mid = (lo + hi) * 0.5;
      const cand = test(mid);
      if (inLinearGamut(cand[0], cand[1], cand[2])) {
        lo = mid;
        rgbLin = cand;
      } else {
        hi = mid;
      }
    }
  }

  return [
    Math.round(linearToSrgb(rgbLin[0]) * 255),
    Math.round(linearToSrgb(rgbLin[1]) * 255),
    Math.round(linearToSrgb(rgbLin[2]) * 255),
  ];
}

export function oklchToHex(L: number, C: number, H: number): string {
  const [r, g, b] = oklchToRgb(L, C, H);
  return rgbToHex(r, g, b);
}

/** WCAG relative luminance contrast picker for text on solid accent buttons */
export function pickContrastForeground(hex: string): string {
  const [r, g, b] = hexToRgb(hex);
  const lum =
    0.2126 * srgbToLinear(r / 255) +
    0.7152 * srgbToLinear(g / 255) +
    0.0722 * srgbToLinear(b / 255);
  return lum > 0.33 ? "#070A0D" : "#F4F7FB";
}

function clampAccentL(L: number): number {
  return clamp(L, 0.58, 0.84);
}

// ---------------- Theme Resolver & Applicator ----------------

function getPreset(palette: PalettePreset): PalettePresetDef {
  return (
    PALETTE_PRESETS.find((p) => p.id === palette) ?? PALETTE_PRESETS[0]
  );
}

export function resolveTheme(settings: UiSettings): ResolvedTheme {
  const preset = getPreset(settings.palette);
  const isCustom = settings.palette === "custom";
  const basePrimary = isCustom
    ? normalizeHex(settings.customColor, preset.primary)
    : preset.primary;

  const mult =
    INTENSITY_OPTIONS.find((i) => i.id === settings.intensity)?.multiplier ?? 1.0;

  let primaryOklch: Oklch;
  let secondaryOklch: Oklch;
  let tertiaryOklch: Oklch;

  if (!isCustom && settings.harmony === "preset") {
    primaryOklch = hexToOklch(preset.primary);
    secondaryOklch = hexToOklch(preset.secondary);
    tertiaryOklch = hexToOklch(preset.tertiary);
  } else {
    const [rawL, rawC, rawH] = hexToOklch(basePrimary);
    const L = clampAccentL(rawL);
    const C = rawC;
    const H = rawH;
    const effectiveHarmony: PaletteHarmony =
      settings.harmony === "preset" ? "analogous" : settings.harmony;

    primaryOklch = [L, C, H];
    switch (effectiveHarmony) {
      case "analogous":
        secondaryOklch = [L, C * 0.88, wrapHue(H + 34)];
        tertiaryOklch = [clampAccentL(L + 0.02), C * 0.84, wrapHue(H - 34)];
        break;
      case "complementary":
        secondaryOklch = [clampAccentL(L + 0.02), C * 0.78, wrapHue(H + 165)];
        tertiaryOklch = [L, C * 0.82, wrapHue(H + 38)];
        break;
      case "triadic":
        secondaryOklch = [L, C * 0.82, wrapHue(H + 115)];
        tertiaryOklch = [L, C * 0.8, wrapHue(H - 115)];
        break;
      case "monochrome":
      default:
        secondaryOklch = [Math.min(0.86, L + 0.06), C * 0.42, H];
        tertiaryOklch = [Math.max(0.54, L - 0.07), C * 0.65, H];
        break;
    }
  }

  // Apply intensity chroma scaling (keep mono subtle even in balanced/soft)
  const scaleC = (o: Oklch): Oklch => {
    if (!isCustom && settings.palette === "mono") {
      const cap = settings.intensity === "vibrant" ? 0.06 : 0.03;
      return [o[0], Math.min(o[1] * mult, cap), o[2]];
    }
    return [o[0], o[1] * mult, o[2]];
  };

  const p = scaleC(primaryOklch);
  const s = scaleC(secondaryOklch);
  const t = scaleC(tertiaryOklch);

  const accent = oklchToHex(p[0], p[1], p[2]);
  const secondary = oklchToHex(s[0], s[1], s[2]);
  const tertiary = oklchToHex(t[0], t[1], t[2]);

  const accentFg = pickContrastForeground(accent);
  const secondaryFg = pickContrastForeground(secondary);
  const tertiaryFg = pickContrastForeground(tertiary);

  let surfaces: SurfacePalette;
  if (settings.bgTone === "tinted") {
    const baseHue = p[1] < 0.02 ? 250 : p[2];
    surfaces = {
      bg: oklchToHex(0.145, 0.009, baseHue),
      panel: oklchToHex(0.172, 0.011, baseHue),
      surface: oklchToHex(0.202, 0.013, baseHue),
      elevated: oklchToHex(0.245, 0.016, baseHue),
      input: oklchToHex(0.125, 0.008, baseHue),
      border: oklchToHex(0.275, 0.018, baseHue),
      borderStrong: oklchToHex(0.355, 0.022, baseHue),
      text: oklchToHex(0.935, 0.006, baseHue),
      textMuted: oklchToHex(0.675, 0.012, baseHue),
      textDim: oklchToHex(0.505, 0.012, baseHue),
    };
  } else {
    surfaces = FIXED_SURFACES[settings.bgTone] ?? FIXED_SURFACES.obsidian;
  }

  const meterPrimaryLow = oklchToHex(Math.max(0.45, p[0] - 0.13), p[1] * 0.88, p[2]);
  const meterSecondaryLow = oklchToHex(Math.max(0.45, s[0] - 0.13), s[1] * 0.88, s[2]);

  return {
    ...surfaces,
    accent,
    accentFg,
    secondary,
    secondaryFg,
    tertiary,
    tertiaryFg,
    ok: "#34D399",
    warn: "#F0A83C",
    danger: "#E8535B",
    meterPrimaryLow,
    meterPrimaryHigh: accent,
    meterSecondaryLow,
    meterSecondaryHigh: secondary,
  };
}

export function applyUiTheme(settings: UiSettings): ResolvedTheme {
  const theme = resolveTheme(settings);
  const root = document.documentElement;
  const style = root.style;

  const setColor = (name: string, hex: string) => {
    style.setProperty(`--sf-${name}`, hex);
    style.setProperty(`--sf-${name}-rgb`, hexToTriplet(hex));
  };

  setColor("bg", theme.bg);
  setColor("panel", theme.panel);
  setColor("surface", theme.surface);
  setColor("elevated", theme.elevated);
  setColor("input", theme.input);
  setColor("border", theme.border);
  setColor("border-strong", theme.borderStrong);
  setColor("text", theme.text);
  setColor("text-muted", theme.textMuted);
  setColor("text-dim", theme.textDim);
  setColor("accent", theme.accent);
  setColor("accent-fg", theme.accentFg);
  setColor("secondary", theme.secondary);
  setColor("secondary-fg", theme.secondaryFg);
  setColor("tertiary", theme.tertiary);
  setColor("tertiary-fg", theme.tertiaryFg);
  setColor("ok", theme.ok);
  setColor("warn", theme.warn);
  setColor("danger", theme.danger);

  style.setProperty("--sf-meter-primary-low", theme.meterPrimaryLow);
  style.setProperty("--sf-meter-primary-high", theme.meterPrimaryHigh);
  style.setProperty("--sf-meter-secondary-low", theme.meterSecondaryLow);
  style.setProperty("--sf-meter-secondary-high", theme.meterSecondaryHigh);

  // Calibrated fluid glass tokens harmonizing with any chosen background tone
  if (settings.bgTone === "tinted") {
    const [ar, ag, ab] = hexToRgb(theme.accent);
    style.setProperty("--sf-glass", `rgba(${Math.round(ar * 0.14 + 255 * 0.86)}, ${Math.round(ag * 0.14 + 255 * 0.86)}, ${Math.round(ab * 0.14 + 255 * 0.86)}, 0.052)`);
    style.setProperty("--sf-glass-hover", `rgba(${Math.round(ar * 0.18 + 255 * 0.82)}, ${Math.round(ag * 0.18 + 255 * 0.82)}, ${Math.round(ab * 0.18 + 255 * 0.82)}, 0.088)`);
    style.setProperty("--sf-glass-active", `rgba(${Math.round(ar * 0.22 + 255 * 0.78)}, ${Math.round(ag * 0.22 + 255 * 0.78)}, ${Math.round(ab * 0.22 + 255 * 0.78)}, 0.13)`);
    style.setProperty("--sf-rim", `rgba(${Math.round(ar * 0.25 + 255 * 0.75)}, ${Math.round(ag * 0.25 + 255 * 0.75)}, ${Math.round(ab * 0.25 + 255 * 0.75)}, 0.08)`);
  } else {
    style.setProperty("--sf-glass", "rgba(255, 255, 255, 0.045)");
    style.setProperty("--sf-glass-hover", "rgba(255, 255, 255, 0.08)");
    style.setProperty("--sf-glass-active", "rgba(255, 255, 255, 0.12)");
    style.setProperty("--sf-rim", "rgba(255, 255, 255, 0.065)");
  }

  root.setAttribute("data-palette", settings.palette);
  root.setAttribute("data-bg", settings.bgTone);

  return theme;
}

// ---------------- Persistence & Legacy Migration ----------------

function migrateLegacyAccent(accent: string | undefined): PalettePreset {
  switch (accent) {
    case "mint":
      return "studio";
    case "cyan":
      return "nord";
    case "violet":
      return "violet";
    case "amber":
      return "amber";
    case "rose":
      return "rose";
    default:
      return "studio";
  }
}

export function loadUiSettings(): UiSettings {
  try {
    const raw = window.localStorage.getItem(STORAGE_KEY);
    if (!raw) return { ...DEFAULT_UI_SETTINGS };
    const parsed = JSON.parse(raw) as Partial<UiSettings>;

    const validPalettes: PalettePreset[] = [
      "studio",
      "linear",
      "nord",
      "amber",
      "rose",
      "violet",
      "sage",
      "mono",
      "custom",
    ];
    const validHarmonies: PaletteHarmony[] = [
      "preset",
      "analogous",
      "complementary",
      "triadic",
      "monochrome",
    ];
    const validBgs: BgTone[] = ["obsidian", "carbon", "midnight", "tinted"];
    const validIntensities: ColorIntensity[] = ["soft", "balanced", "vibrant"];
    const validModes: InterfaceMode[] = ["default", "simple", "ruler"];

    const palette: PalettePreset =
      parsed.palette && validPalettes.includes(parsed.palette)
        ? parsed.palette
        : migrateLegacyAccent(parsed.accent);

    const harmony: PaletteHarmony =
      parsed.harmony && validHarmonies.includes(parsed.harmony)
        ? parsed.harmony
        : palette === "custom"
          ? "analogous"
          : "preset";

    const bgTone: BgTone =
      parsed.bgTone && validBgs.includes(parsed.bgTone) ? parsed.bgTone : "obsidian";

    const intensity: ColorIntensity =
      parsed.intensity && validIntensities.includes(parsed.intensity)
        ? parsed.intensity
        : "balanced";

    return {
      palette,
      customColor: normalizeHex(parsed.customColor, DEFAULT_UI_SETTINGS.customColor),
      harmony,
      bgTone,
      intensity,
      density: parsed.density ?? DEFAULT_UI_SETTINGS.density,
      corners: parsed.corners ?? DEFAULT_UI_SETTINGS.corners,
      showFaderTicks:
        typeof parsed.showFaderTicks === "boolean"
          ? parsed.showFaderTicks
          : DEFAULT_UI_SETTINGS.showFaderTicks,
      interfaceMode:
        parsed.interfaceMode && validModes.includes(parsed.interfaceMode)
          ? parsed.interfaceMode
          : DEFAULT_UI_SETTINGS.interfaceMode,
    };
  } catch {
    return { ...DEFAULT_UI_SETTINGS };
  }
}

export function saveUiSettings(settings: UiSettings): void {
  try {
    const clean: UiSettings = {
      palette: settings.palette,
      customColor: normalizeHex(settings.customColor, DEFAULT_UI_SETTINGS.customColor),
      harmony: settings.harmony,
      bgTone: settings.bgTone,
      intensity: settings.intensity,
      density: settings.density,
      corners: settings.corners,
      showFaderTicks: settings.showFaderTicks,
      interfaceMode: settings.interfaceMode,
    };
    window.localStorage.setItem(STORAGE_KEY, JSON.stringify(clean));
  } catch {
    // ignore storage errors
  }
}
