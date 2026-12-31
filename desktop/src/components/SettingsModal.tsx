import React, { useEffect, useMemo, useState } from "react";
import { invoke } from "@tauri-apps/api/core";
import {
  AlertTriangle,
  CheckCircle2,
  Download,
  ExternalLink,
  Gauge,
  Keyboard,
  Minimize2,
  Palette,
  Plus,
  Power,
  RefreshCw,
  RotateCcw,
  ShieldCheck,
  Sliders,
  Sparkles,
  Trash2,
  Volume2,
  Wand2,
  X,
} from "lucide-react";
import { BRAND } from "../config/brand";
import {
  BG_TONE_OPTIONS,
  DEFAULT_UI_SETTINGS,
  HARMONY_OPTIONS,
  INTENSITY_OPTIONS,
  PALETTE_PRESETS,
  isValidHex,
  normalizeHex,
  resolveTheme,
} from "../theme/themeEngine";
import {
  AudioDeviceInfo,
  AudioHealthReport,
  BgTone,
  ColorIntensity,
  ColumnDensity,
  CornerStyle,
  GlobalHotkey,
  InterfaceMode,
  LatencyProfile,
  MixerConfig,
  PaletteHarmony,
  PalettePreset,
  UiSettings,
  UpdateCheckResult,
} from "../types/mixer";
import { filterSelectableDevices } from "../utils/audioDevices";

interface SettingsModalProps {
  config: MixerConfig;
  renderDevices: AudioDeviceInfo[];
  uiSettings: UiSettings;
  onChangeUiSettings: (next: UiSettings) => void;
  onChangeSilentSink: (deviceId: string | null) => void;
  onChangeHideThirdPartyDevices: (hide: boolean) => void;
  onChangeLatencyProfile: (profile: LatencyProfile) => void;
  onChangeTraySettings: (patch: {
    minimize_to_tray?: boolean;
    start_minimized?: boolean;
  }) => void;
  onChangeHotkeys: (hotkeys: GlobalHotkey[]) => void;
  onChangeUpdateServerUrl: (url: string | null) => void;
  onReopenOnboarding: () => void;
  onRemoveRule: (processName: string) => void;
  onAutoPatch: () => void;
  onOpenWindowsMixer: () => void;
  onClose: () => void;
}

type SettingsTab = "appearance" | "audio" | "hotkeys" | "system";

const MOD_ALT = 1;
const MOD_CONTROL = 2;
const MOD_SHIFT = 4;

function formatHotkeyDisplay(modifiers: number, keyLabel: string): string {
  const parts: string[] = [];
  if (modifiers & MOD_CONTROL) parts.push("Ctrl");
  if (modifiers & MOD_ALT) parts.push("Alt");
  if (modifiers & MOD_SHIFT) parts.push("Shift");
  if (keyLabel) parts.push(keyLabel);
  return parts.join(" + ");
}

function keyLabelFromEvent(e: KeyboardEvent): string {
  if (/^F\d{1,2}$/i.test(e.key)) return e.key.toUpperCase();
  if (e.code.startsWith("Key")) return e.code.slice(3);
  if (e.code.startsWith("Digit")) return e.code.slice(5);
  if (e.code.startsWith("Numpad")) return `Num ${e.code.slice(6)}`;
  const map: Record<string, string> = {
    Space: "Space",
    ArrowUp: "↑",
    ArrowDown: "↓",
    ArrowLeft: "←",
    ArrowRight: "→",
    PageUp: "PgUp",
    PageDown: "PgDn",
    Insert: "Ins",
    Delete: "Del",
    Home: "Home",
    End: "End",
    Pause: "Pause",
    ScrollLock: "ScrLk",
    MediaPlayPause: "Play/Pause",
    MediaTrackNext: "Next",
    MediaTrackPrevious: "Prev",
    AudioVolumeMute: "Vol Mute",
  };
  return map[e.code] || (e.key.length === 1 ? e.key.toUpperCase() : e.key);
}

const DENSITY_OPTIONS: { id: ColumnDensity; label: string; desc: string }[] = [
  { id: "compact", label: "Compacto", desc: "132 px" },
  { id: "normal", label: "Normal", desc: "154 px" },
  { id: "wide", label: "Largo", desc: "176 px" },
];

const CORNER_OPTIONS: { id: CornerStyle; label: string }[] = [
  { id: "rounded", label: "Arredondado" },
  { id: "pill", label: "Pílula" },
  { id: "sharp", label: "Reto" },
];

const INTERFACE_MODE_OPTIONS: { id: InterfaceMode; label: string; desc: string }[] = [
  { id: "default", label: "Padrão", desc: "Completo" },
  { id: "simple", label: "Simples", desc: "Sem Apps · Clean" },
  { id: "ruler", label: "Régua", desc: "Com Apps · Clean" },
];

export const SettingsModal: React.FC<SettingsModalProps> = ({
  config,
  renderDevices,
  uiSettings,
  onChangeUiSettings,
  onChangeSilentSink,
  onChangeHideThirdPartyDevices,
  onChangeLatencyProfile,
  onChangeTraySettings,
  onChangeHotkeys,
  onChangeUpdateServerUrl,
  onReopenOnboarding,
  onRemoveRule,
  onAutoPatch,
  onOpenWindowsMixer,
  onClose,
}) => {
  const [tab, setTab] = useState<SettingsTab>("appearance");
  const [customHexDraft, setCustomHexDraft] = useState<string>(
    normalizeHex(uiSettings.customColor)
  );
  const [startupEnabled, setStartupEnabled] = useState<boolean>(false);
  const [startupBusy, setStartupBusy] = useState(false);
  const [health, setHealth] = useState<AudioHealthReport | null>(null);
  const [healthBusy, setHealthBusy] = useState(false);
  const [healthMsg, setHealthMsg] = useState<string | null>(null);
  const [capturingId, setCapturingId] = useState<string | null>(null);
  const FIXED_UPDATE_REPO = "oooohber/soundflow";
  const [appVersion, setAppVersion] = useState<string>("0.9.2");
  const [updateBusy, setUpdateBusy] = useState(false);
  const [updateInfo, setUpdateInfo] = useState<UpdateCheckResult | null>(null);
  const [updateMsg, setUpdateMsg] = useState<string | null>(null);

  const hotkeys = config.hotkeys ?? [];

  useEffect(() => {
    setCustomHexDraft(normalizeHex(uiSettings.customColor));
  }, [uiSettings.customColor]);

  const previewTheme = useMemo(() => resolveTheme(uiSettings), [uiSettings]);

  const selectPreset = (presetId: PalettePreset, primary: string) => {
    onChangeUiSettings({
      ...uiSettings,
      palette: presetId,
      customColor: primary,
      harmony: "preset",
    });
  };

  const applyCustomColor = (rawHex: string) => {
    const normalized = normalizeHex(rawHex, uiSettings.customColor);
    const nextHarmony: PaletteHarmony =
      uiSettings.harmony === "preset" ? "analogous" : uiSettings.harmony;
    onChangeUiSettings({
      ...uiSettings,
      palette: "custom",
      customColor: normalized,
      harmony: nextHarmony,
    });
  };

  const handleHexInputChange = (val: string) => {
    setCustomHexDraft(val);
    if (isValidHex(val)) {
      applyCustomColor(val);
    }
  };

  const selectHarmony = (harmony: PaletteHarmony) => {
    if (uiSettings.palette === "custom" && harmony === "preset") return;
    onChangeUiSettings({ ...uiSettings, harmony });
  };

  const selectBgTone = (bgTone: BgTone) => {
    onChangeUiSettings({ ...uiSettings, bgTone });
  };

  const selectIntensity = (intensity: ColorIntensity) => {
    onChangeUiSettings({ ...uiSettings, intensity });
  };

  useEffect(() => {
    invoke<string>("get_app_version")
      .then((v) => setAppVersion(v))
      .catch(() => {});
  }, []);

  useEffect(() => {
    if (!capturingId) return;
    const onKeyDown = (e: KeyboardEvent) => {
      e.preventDefault();
      e.stopPropagation();
      if (e.key === "Escape") {
        setCapturingId(null);
        return;
      }
      if (["Control", "Alt", "Shift", "Meta"].includes(e.key)) {
        return;
      }
      const mods =
        (e.ctrlKey ? MOD_CONTROL : 0) |
        (e.altKey ? MOD_ALT : 0) |
        (e.shiftKey ? MOD_SHIFT : 0);
      const vk = e.keyCode || e.which;
      if (!vk) return;
      const keyLabel = keyLabelFromEvent(e);
      const display = formatHotkeyDisplay(mods, keyLabel);
      onChangeHotkeys(
        hotkeys.map((hk) =>
          hk.id === capturingId
            ? { ...hk, modifiers: mods, vk_code: vk, key_display: display }
            : hk
        )
      );
      setCapturingId(null);
    };
    window.addEventListener("keydown", onKeyDown, true);
    return () => window.removeEventListener("keydown", onKeyDown, true);
  }, [capturingId, hotkeys, onChangeHotkeys]);

  const addHotkey = () => {
    const firstInput = config.inputs[0]?.id ?? "";
    const next: GlobalHotkey = {
      id: `hk-${Date.now()}`,
      label: "Novo Atalho",
      modifiers: MOD_CONTROL | MOD_SHIFT,
      vk_code: 0,
      key_display: "Sem tecla",
      enabled: true,
      action_type: "TOGGLE_INPUT_MUTE",
      target_id: firstInput,
      target_kind: "hw",
      secondary_id: "play_pause",
      value_db: -3,
    };
    onChangeHotkeys([...hotkeys, next]);
    setCapturingId(next.id);
  };

  const updateHotkey = (id: string, patch: Partial<GlobalHotkey>) => {
    onChangeHotkeys(
      hotkeys.map((hk) => (hk.id === id ? { ...hk, ...patch } : hk))
    );
  };

  const handleCheckUpdates = async () => {
    onChangeUpdateServerUrl(null);
    setUpdateBusy(true);
    setUpdateMsg(null);
    try {
      const res = await invoke<UpdateCheckResult>("check_for_updates", {
        url: FIXED_UPDATE_REPO,
      });
      setUpdateInfo(res);
      setUpdateMsg(
        res.update_available
          ? `Nova versão disponível: v${res.latest_version}`
          : `Você já está na última versão (v${res.current_version}).`
      );
    } catch (err) {
      setUpdateInfo(null);
      setUpdateMsg(String(err));
    } finally {
      setUpdateBusy(false);
    }
  };

  const handleInstallUpdate = async () => {
    if (!updateInfo) return;
    setUpdateBusy(true);
    setUpdateMsg("Baixando e verificando instalador...");
    try {
      await invoke("install_update", {
        url: updateInfo.download_url,
        sha256: updateInfo.sha256 ?? null,
      });
    } catch (err) {
      setUpdateMsg(`Erro ao atualizar: ${String(err)}`);
      setUpdateBusy(false);
    }
  };

  const runHealthCheck = async () => {
    setHealthBusy(true);
    setHealthMsg(null);
    try {
      const report = await invoke<AudioHealthReport>("check_audio_health");
      setHealth(report);
    } catch (err) {
      setHealthMsg(`Erro ao verificar: ${String(err)}`);
    } finally {
      setHealthBusy(false);
    }
  };

  const runHealthFix = async () => {
    setHealthBusy(true);
    setHealthMsg(null);
    try {
      const report = await invoke<AudioHealthReport>("fix_windows_audio_defaults");
      setHealth(report);
      setHealthMsg(
        report.all_ok
          ? "Padrões do Windows corrigidos!"
          : "Padrões aplicados — confira itens de taxa de amostragem em mmsys.cpl."
      );
    } catch (err) {
      setHealthMsg(`Falha ao corrigir: ${String(err)}`);
    } finally {
      setHealthBusy(false);
    }
  };

  useEffect(() => {
    invoke<boolean>("get_startup_enabled")
      .then((val) => setStartupEnabled(val))
      .catch(() => setStartupEnabled(false));
  }, []);

  useEffect(() => {
    if (tab === "audio") {
      runHealthCheck();
    }
  }, [tab]);

  const toggleStartup = async () => {
    setStartupBusy(true);
    try {
      const next = await invoke<boolean>("set_startup_enabled", {
        enabled: !startupEnabled,
      });
      setStartupEnabled(next);
    } catch (err) {
      console.error("Failed to toggle startup", err);
    } finally {
      setStartupBusy(false);
    }
  };

  const hideThirdParty = config.hide_third_party_audio_devices ?? true;

  const silentSinkOptions = useMemo(() => {
    const reserved = new Set<string>();
    for (const hw of config.hw_outputs) {
      if (hw.device_id) reserved.add(hw.device_id.toLowerCase());
      for (const ex of hw.extra_devices ?? []) {
        reserved.add(ex.device_id.toLowerCase());
      }
    }
    for (const b of config.buses) {
      if (b.device_id) reserved.add(b.device_id.toLowerCase());
    }
    const base = renderDevices.filter(
      (d) =>
        !reserved.has(d.id.toLowerCase()) && !/(16\s*ch|patchd)/i.test(d.name)
    );
    return filterSelectableDevices(base, hideThirdParty, [
      config.silent_sink_device_id,
    ]);
  }, [
    config.hw_outputs,
    config.buses,
    config.silent_sink_device_id,
    renderDevices,
    hideThirdParty,
  ]);

  const rules = config.lasso_rules ?? [];

  const getChannelName = (chId: string) =>
    config.inputs.find((c) => c.id === chId)?.name ?? chId;

  return (
    <div className="fixed inset-0 bg-black/65 backdrop-blur-md z-50 flex items-center justify-center p-4">
      <div className="w-full max-w-2xl sf-fluid-panel rounded-2xl overflow-hidden flex flex-col max-h-[85vh]">
        {/* Header */}
        <div className="px-5 py-3.5 border-b border-white/[0.06] flex items-center justify-between">
          <span className="text-xs font-mono tracking-widest text-sf-text">
            {BRAND.name.toUpperCase()} · CONFIGURAÇÕES
          </span>
          <button
            onClick={onClose}
            className="text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-hover p-1.5 rounded-lg transition duration-150 ease-sf-out active:scale-[0.97]"
            title="Fechar"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        {/* Tab Bar */}
        <div className="px-5 pt-3 pb-2.5 border-b border-white/[0.06] flex flex-wrap gap-1.5">
          {[
            { id: "appearance" as const, label: "APARÊNCIA", icon: Palette },
            { id: "audio" as const, label: "ÁUDIO & ROUTING", icon: Volume2 },
            { id: "hotkeys" as const, label: "ATALHOS", icon: Keyboard },
            { id: "system" as const, label: "SISTEMA", icon: Sliders },
          ].map(({ id, label, icon: Icon }) => {
            const active = tab === id;
            return (
              <button
                key={id}
                onClick={() => setTab(id)}
                className={`px-3 py-1.5 rounded-lg text-[10px] font-mono font-bold flex items-center gap-1.5 transition duration-150 ease-sf-out active:scale-[0.97] ${
                  active
                    ? "bg-sf-accent text-sf-accent-fg"
                    : "bg-sf-glass text-sf-text-muted hover:bg-sf-glass-hover hover:text-sf-text"
                }`}
              >
                <Icon className="w-3.5 h-3.5" />
                <span>{label}</span>
              </button>
            );
          })}
        </div>

        {/* Content */}
        <div className="p-5 space-y-5 text-xs text-sf-text-muted overflow-y-auto sf-no-scrollbar flex-1">
          {tab === "appearance" && (
            <>
              {/* 1. Live Mini-Preview Card */}
              <div className="bg-sf-input/70 rounded-2xl p-3.5 space-y-2.5">
                <div className="flex items-center justify-between">
                  <span className="text-[10px] font-mono tracking-wider text-sf-text-muted uppercase">
                    Prévia ao vivo
                  </span>
                  <button
                    onClick={() => onChangeUiSettings({ ...DEFAULT_UI_SETTINGS })}
                    className="flex items-center gap-1 px-2.5 py-1 rounded-lg bg-sf-glass hover:bg-sf-glass-hover active:scale-[0.97] text-[10px] font-mono text-sf-text-muted hover:text-sf-text transition duration-150 ease-sf-out"
                  >
                    <RotateCcw className="w-2.5 h-2.5" />
                    <span>Restaurar padrão</span>
                  </button>
                </div>

                {/* Mini TopBar strip */}
                <div className="bg-sf-glass rounded-xl px-2.5 py-1.5 flex items-center justify-between gap-2">
                  <div className="flex items-center gap-1.5">
                    <span className="w-2 h-2 rounded-full bg-sf-accent" />
                    <span className="text-[10px] font-mono font-bold text-sf-text tracking-wide">
                      SoundFlow
                    </span>
                  </div>
                  <div className="flex items-center gap-1.5">
                    <span className="px-1.5 py-0.5 rounded-md text-[8px] font-mono font-bold bg-sf-tertiary/15 text-sf-tertiary">
                      PERSONA
                    </span>
                    <span className="px-1.5 py-0.5 rounded-md text-[8px] font-mono font-bold bg-sf-accent/15 text-sf-accent">
                      APPS
                    </span>
                    <span className="px-1.5 py-0.5 rounded-md text-[8px] font-mono font-bold bg-sf-secondary/15 text-sf-secondary">
                      ROUTING
                    </span>
                  </div>
                </div>

                {/* Mini Mixer row */}
                <div className="flex gap-2">
                  <div className="bg-sf-glass rounded-xl p-2.5 flex-1 space-y-2">
                    <div className="flex items-center justify-between text-[9px] font-mono">
                      <span className="text-sf-text font-bold">MIC</span>
                      <span className="text-sf-text-dim sf-tabular">-2.4 dB</span>
                    </div>
                    <div className="h-2 rounded-full bg-sf-input/85 overflow-hidden">
                      <div
                        className="h-full rounded-full"
                        style={{
                          width: "74%",
                          background:
                            "linear-gradient(to right, var(--sf-meter-primary-low), var(--sf-meter-primary-high), var(--sf-warn))",
                        }}
                      />
                    </div>
                    <div className="flex items-center gap-1.5">
                      <span className="px-2 py-0.5 rounded-md text-[8px] font-mono font-bold bg-sf-accent text-sf-accent-fg">
                        FONE
                      </span>
                      <span className="px-2 py-0.5 rounded-md text-[8px] font-mono font-bold bg-sf-secondary text-sf-secondary-fg">
                        BUS 1
                      </span>
                      <span className="px-2 py-0.5 rounded-md text-[8px] font-mono font-bold bg-sf-accent/15 text-sf-accent">
                        FX
                      </span>
                    </div>
                  </div>

                  <div className="bg-sf-glass rounded-xl p-2.5 w-[38%] flex flex-col justify-between gap-2">
                    <div className="flex items-center justify-between text-[9px] font-mono">
                      <span className="text-sf-secondary font-bold">BUS 1</span>
                      <span className="text-sf-text-dim sf-tabular">-14 LUFS</span>
                    </div>
                    <div className="h-2 rounded-full bg-sf-input/85 overflow-hidden">
                      <div
                        className="h-full rounded-full"
                        style={{
                          width: "62%",
                          background:
                            "linear-gradient(to right, var(--sf-meter-secondary-low), var(--sf-meter-secondary-high))",
                        }}
                      />
                    </div>
                    <div className="flex items-center justify-between text-[8px] font-mono text-sf-text-dim">
                      <span>STREAM</span>
                      <span className="text-sf-ok">OK</span>
                    </div>
                  </div>
                </div>

                {/* 3-chip resolved hex legend */}
                <div className="flex flex-wrap gap-1.5 pt-0.5">
                  <div className="flex items-center gap-1.5 px-2.5 py-1 rounded-lg bg-sf-glass text-[9px] font-mono text-sf-text-muted">
                    <span
                      className="w-2.5 h-2.5 rounded-full shrink-0"
                      style={{ backgroundColor: previewTheme.accent }}
                    />
                    <span>
                      Primária (HW): <span className="text-sf-text sf-tabular">{previewTheme.accent}</span>
                    </span>
                  </div>
                  <div className="flex items-center gap-1.5 px-2.5 py-1 rounded-lg bg-sf-glass text-[9px] font-mono text-sf-text-muted">
                    <span
                      className="w-2.5 h-2.5 rounded-full shrink-0"
                      style={{ backgroundColor: previewTheme.secondary }}
                    />
                    <span>
                      Secundária (BUS): <span className="text-sf-text sf-tabular">{previewTheme.secondary}</span>
                    </span>
                  </div>
                  <div className="flex items-center gap-1.5 px-2.5 py-1 rounded-lg bg-sf-glass text-[9px] font-mono text-sf-text-muted">
                    <span
                      className="w-2.5 h-2.5 rounded-full shrink-0"
                      style={{ backgroundColor: previewTheme.tertiary }}
                    />
                    <span>
                      Terciária (Persona): <span className="text-sf-text sf-tabular">{previewTheme.tertiary}</span>
                    </span>
                  </div>
                </div>
              </div>

              {/* 2. Paletas da Interface */}
              <div className="space-y-2">
                <div className="text-[10px] font-mono tracking-wider text-sf-text-muted uppercase">
                  Paletas da Interface
                </div>
                <div className="grid grid-cols-2 sm:grid-cols-4 gap-2">
                  {PALETTE_PRESETS.map((p) => {
                    const active = uiSettings.palette === p.id;
                    return (
                      <button
                        key={p.id}
                        onClick={() => selectPreset(p.id, p.primary)}
                        className={`p-2.5 rounded-xl text-left transition duration-150 ease-sf-out active:scale-[0.98] ${
                          active
                            ? "bg-sf-accent/12 ring-1 ring-sf-accent/40 text-sf-text"
                            : "bg-sf-glass hover:bg-sf-glass-hover text-sf-text-muted hover:text-sf-text"
                        }`}
                      >
                        <div className="flex items-center -space-x-1 mb-2">
                          <span
                            className="w-3.5 h-3.5 rounded-full border border-sf-bg"
                            style={{ backgroundColor: p.primary }}
                          />
                          <span
                            className="w-3.5 h-3.5 rounded-full border border-sf-bg"
                            style={{ backgroundColor: p.secondary }}
                          />
                          <span
                            className="w-3.5 h-3.5 rounded-full border border-sf-bg"
                            style={{ backgroundColor: p.tertiary }}
                          />
                        </div>
                        <div className="text-[11px] font-mono font-bold text-sf-text leading-tight">
                          {p.label}
                        </div>
                        <div className="text-[9px] text-sf-text-dim mt-0.5 leading-tight">
                          {p.desc}
                        </div>
                      </button>
                    );
                  })}
                </div>
              </div>

              {/* 3. Cor Personalizada + Harmonia da Paleta */}
              <div className="bg-sf-glass rounded-xl p-3.5 space-y-3">
                <div className="flex flex-wrap items-center justify-between gap-2.5">
                  <div>
                    <div className="text-[11px] font-semibold text-sf-text">
                      Cor base personalizada
                    </div>
                    <div className="text-[10px] text-sf-text-dim">
                      Escolha qualquer hex e o motor gera as cores secundária e terciária automaticamente.
                    </div>
                  </div>
                  <div className="flex items-center gap-2">
                    <label
                      className="w-8 h-8 rounded-lg ring-1 ring-sf-rim overflow-hidden cursor-pointer shrink-0 block"
                      style={{ backgroundColor: normalizeHex(uiSettings.customColor) }}
                      title="Abrir seletor de cor"
                    >
                      <input
                        type="color"
                        value={normalizeHex(uiSettings.customColor)}
                        onChange={(e) => {
                          setCustomHexDraft(e.target.value.toUpperCase());
                          applyCustomColor(e.target.value);
                        }}
                        className="opacity-0 w-full h-full cursor-pointer"
                      />
                    </label>
                    <input
                      type="text"
                      value={customHexDraft}
                      onChange={(e) => handleHexInputChange(e.target.value)}
                      onBlur={() =>
                        setCustomHexDraft(normalizeHex(uiSettings.customColor))
                      }
                      maxLength={7}
                      placeholder="#2DD4A0"
                      className="w-24 bg-sf-input/85 rounded-lg px-2.5 py-1.5 text-[11px] font-mono sf-tabular text-sf-text uppercase focus:outline-none focus:ring-1 focus:ring-sf-accent/50 transition duration-150 ease-sf-out"
                    />
                  </div>
                </div>

                <div className="space-y-1.5">
                  <div className="text-[10px] font-mono tracking-wider text-sf-text-muted uppercase">
                    Harmonia da Paleta
                  </div>
                  <div className="flex flex-wrap gap-1.5">
                    {HARMONY_OPTIONS.map((opt) => {
                      const disabled =
                        uiSettings.palette === "custom" && opt.id === "preset";
                      const active = uiSettings.harmony === opt.id && !disabled;
                      return (
                        <button
                          key={opt.id}
                          disabled={disabled}
                          onClick={() => selectHarmony(opt.id)}
                          className={`px-2.5 py-1.5 rounded-lg text-[10px] font-mono font-bold transition duration-150 ease-sf-out active:scale-[0.97] ${
                            active
                              ? "bg-sf-accent text-sf-accent-fg"
                              : disabled
                                ? "bg-sf-input/40 text-sf-text-dim opacity-40 cursor-not-allowed"
                                : "bg-sf-glass-active text-sf-text-muted hover:text-sf-text hover:bg-white/[0.16]"
                          }`}
                        >
                          {opt.label}
                        </button>
                      );
                    })}
                  </div>
                </div>
              </div>

              {/* 4. Tom do Fundo */}
              <div className="space-y-2">
                <div className="text-[10px] font-mono tracking-wider text-sf-text-muted uppercase">
                  Tom do Fundo
                </div>
                <div className="grid grid-cols-2 sm:grid-cols-4 gap-2">
                  {BG_TONE_OPTIONS.map((opt) => {
                    const active = uiSettings.bgTone === opt.id;
                    const isTinted = opt.id === "tinted";
                    return (
                      <button
                        key={opt.id}
                        onClick={() => selectBgTone(opt.id)}
                        className={`p-2.5 rounded-xl flex items-center gap-2.5 text-left transition duration-150 ease-sf-out active:scale-[0.98] ${
                          active
                            ? "bg-sf-accent/12 ring-1 ring-sf-accent/40 text-sf-text"
                            : "bg-sf-glass hover:bg-sf-glass-hover text-sf-text-muted hover:text-sf-text"
                        }`}
                      >
                        <span
                          className="w-6 h-6 rounded-md ring-1 ring-sf-rim shrink-0"
                          style={
                            isTinted
                              ? active
                                ? { backgroundColor: previewTheme.bg }
                                : {
                                    background: `linear-gradient(135deg, ${opt.swatch} 50%, rgb(var(--sf-accent-rgb) / 0.35) 50%)`,
                                  }
                              : { backgroundColor: opt.swatch }
                          }
                        />
                        <div className="min-w-0">
                          <div className="text-[11px] font-mono font-bold text-sf-text leading-tight">
                            {opt.label}
                          </div>
                          <div className="text-[9px] text-sf-text-dim truncate mt-0.5">
                            {opt.desc}
                          </div>
                        </div>
                      </button>
                    );
                  })}
                </div>
              </div>

              {/* 5. Intensidade das Cores */}
              <div className="space-y-2">
                <div className="text-[10px] font-mono tracking-wider text-sf-text-muted uppercase">
                  Intensidade das Cores
                </div>
                <div className="grid grid-cols-3 gap-2">
                  {INTENSITY_OPTIONS.map((opt) => {
                    const active = uiSettings.intensity === opt.id;
                    return (
                      <button
                        key={opt.id}
                        onClick={() => selectIntensity(opt.id)}
                        className={`py-2 px-3 rounded-xl text-[11px] font-mono font-bold text-center transition duration-150 ease-sf-out active:scale-[0.98] ${
                          active
                            ? "bg-sf-accent/12 ring-1 ring-sf-accent/40 text-sf-text"
                            : "bg-sf-glass hover:bg-sf-glass-hover text-sf-text-muted hover:text-sf-text"
                        }`}
                      >
                        {opt.label}
                      </button>
                    );
                  })}
                </div>
              </div>

              {/* 6. Layout & Faders */}
              <div className="space-y-3 pt-2 border-t border-white/[0.06]">
                <div className="space-y-2">
                  <div className="text-[10px] font-mono tracking-wider text-sf-text-muted uppercase">
                    Modelo de interface
                  </div>
                  <div className="grid grid-cols-3 gap-2">
                    {INTERFACE_MODE_OPTIONS.map((opt) => {
                      const active = uiSettings.interfaceMode === opt.id;
                      return (
                        <button
                          key={opt.id}
                          onClick={() =>
                            onChangeUiSettings({
                              ...uiSettings,
                              interfaceMode: opt.id,
                            })
                          }
                          className={`p-2.5 rounded-xl text-center transition duration-150 ease-sf-out active:scale-[0.98] ${
                            active
                              ? "bg-sf-accent/12 ring-1 ring-sf-accent/40 text-sf-text"
                              : "bg-sf-glass hover:bg-sf-glass-hover text-sf-text-muted hover:text-sf-text"
                          }`}
                        >
                          <div className="text-[11px] font-mono font-bold">
                            {opt.label}
                          </div>
                          <div className="text-[10px] text-sf-text-dim mt-0.5">
                            {opt.desc}
                          </div>
                        </button>
                      );
                    })}
                  </div>
                  <div className="text-[10px] text-sf-text-dim">
                    {uiSettings.interfaceMode === "simple"
                      ? "Oculta a aba Apps, o botão Auto-Patch e troca a telemetria por um único botão Latency."
                      : uiSettings.interfaceMode === "ruler"
                        ? "Mantém a aba Apps, oculta o botão Auto-Patch e troca a telemetria por um único botão Latency."
                        : "Exibe a aba Apps, telemetria completa na barra superior e o botão Auto-Patch."}
                  </div>
                </div>

                <div className="space-y-2">
                  <div className="text-[10px] font-mono tracking-wider text-sf-text-muted uppercase">
                    Largura das colunas
                  </div>
                  <div className="grid grid-cols-3 gap-2">
                    {DENSITY_OPTIONS.map((opt) => {
                      const active = uiSettings.density === opt.id;
                      return (
                        <button
                          key={opt.id}
                          onClick={() =>
                            onChangeUiSettings({ ...uiSettings, density: opt.id })
                          }
                          className={`p-2.5 rounded-xl text-center transition duration-150 ease-sf-out active:scale-[0.98] ${
                            active
                              ? "bg-sf-accent/12 ring-1 ring-sf-accent/40 text-sf-text"
                              : "bg-sf-glass hover:bg-sf-glass-hover text-sf-text-muted hover:text-sf-text"
                          }`}
                        >
                          <div className="text-[11px] font-mono font-bold">
                            {opt.label}
                          </div>
                          <div className="text-[10px] text-sf-text-dim mt-0.5 sf-tabular">
                            {opt.desc}
                          </div>
                        </button>
                      );
                    })}
                  </div>
                </div>

                <div className="space-y-2">
                  <div className="text-[10px] font-mono tracking-wider text-sf-text-muted uppercase">
                    Estilo das bordas
                  </div>
                  <div className="grid grid-cols-3 gap-2">
                    {CORNER_OPTIONS.map((opt) => {
                      const active = uiSettings.corners === opt.id;
                      return (
                        <button
                          key={opt.id}
                          onClick={() =>
                            onChangeUiSettings({ ...uiSettings, corners: opt.id })
                          }
                          className={`py-2 px-3 rounded-xl text-[11px] font-mono font-bold text-center transition duration-150 ease-sf-out active:scale-[0.98] ${
                            active
                              ? "bg-sf-accent/12 ring-1 ring-sf-accent/40 text-sf-text"
                              : "bg-sf-glass hover:bg-sf-glass-hover text-sf-text-muted hover:text-sf-text"
                          }`}
                        >
                          {opt.label}
                        </button>
                      );
                    })}
                  </div>
                </div>

                <div className="bg-sf-glass rounded-xl p-3.5 flex items-center justify-between">
                  <div>
                    <div className="text-sf-text font-semibold">
                      Mostrar escala dB nos faders
                    </div>
                    <div className="text-[11px] text-sf-text-muted">
                      Esconder deixa as colunas ainda mais limpas e compactas.
                    </div>
                  </div>
                  <button
                    onClick={() =>
                      onChangeUiSettings({
                        ...uiSettings,
                        showFaderTicks: !uiSettings.showFaderTicks,
                      })
                    }
                    className={`px-3 py-1 rounded-full text-[10px] font-mono font-bold transition duration-150 ease-sf-out active:scale-[0.95] ${
                      uiSettings.showFaderTicks
                        ? "bg-sf-accent text-sf-accent-fg"
                        : "bg-sf-glass-active text-sf-text-muted hover:text-sf-text"
                    }`}
                  >
                    {uiSettings.showFaderTicks ? "ON" : "OFF"}
                  </button>
                </div>
              </div>
            </>
          )}

          {tab === "audio" && (
            <>
              {/* Windows Audio Health Checker & 1-Click Fix */}
              <div className="bg-sf-glass rounded-xl p-3.5 space-y-2.5">
                <div className="flex items-center justify-between gap-2">
                  <div className="flex items-center gap-2">
                    <span className="text-sf-text font-semibold">
                      Saúde do Áudio do Windows
                    </span>
                    {health && (
                      <span
                        className={`px-2 py-0.5 rounded-full text-[9px] font-mono font-bold sf-tabular ${
                          health.all_ok
                            ? "bg-sf-ok/15 text-sf-ok"
                            : "bg-sf-warn/15 text-sf-warn"
                        }`}
                      >
                        {health.all_ok
                          ? "TUDO CERTO"
                          : `${health.issues_count} AJUSTE(S)`}
                      </span>
                    )}
                  </div>
                  <div className="flex items-center gap-1.5">
                    <button
                      disabled={healthBusy}
                      onClick={runHealthCheck}
                      className="p-1.5 rounded-lg bg-sf-glass-active hover:bg-white/[0.16] active:scale-[0.95] text-sf-text-muted hover:text-sf-text transition duration-150 ease-sf-out"
                      title="Verificar novamente"
                    >
                      <RefreshCw
                        className={`w-3.5 h-3.5 ${healthBusy ? "animate-spin" : ""}`}
                      />
                    </button>
                    <button
                      disabled={healthBusy}
                      onClick={runHealthFix}
                      className="px-2.5 py-1.5 rounded-lg bg-sf-accent hover:opacity-90 active:scale-[0.97] text-sf-accent-fg text-[10px] font-mono font-bold transition duration-150 ease-sf-out disabled:opacity-50"
                    >
                      Corrigir Windows
                    </button>
                  </div>
                </div>

                {health ? (
                  <div className="space-y-1.5">
                    {health.items.map((item) => {
                      const ok = item.status === "ok";
                      return (
                        <div
                          key={item.id}
                          className={`px-3 py-2 rounded-xl flex items-start justify-between gap-2 ${
                            ok
                              ? "bg-sf-ok/10 ring-1 ring-sf-ok/25"
                              : "bg-sf-warn/10 ring-1 ring-sf-warn/25"
                          }`}
                        >
                          <div className="flex items-start gap-2 min-w-0">
                            {ok ? (
                              <CheckCircle2 className="w-3.5 h-3.5 text-sf-ok shrink-0 mt-0.5" />
                            ) : (
                              <AlertTriangle className="w-3.5 h-3.5 text-sf-warn shrink-0 mt-0.5" />
                            )}
                            <div className="min-w-0">
                              <div className="text-[11px] text-sf-text font-medium">
                                {item.label}
                              </div>
                              <div className="text-[10px] text-sf-text-muted truncate">
                                Atual: <span className="text-sf-text sf-tabular">{item.current}</span>
                              </div>
                              {!ok && (
                                <div className="text-[10px] text-sf-warn/90 mt-0.5">
                                  {item.detail}
                                </div>
                              )}
                            </div>
                          </div>
                          <span
                            className={`text-[9px] font-mono font-bold px-1.5 py-0.5 rounded-md shrink-0 ${
                              ok
                                ? "text-sf-ok bg-sf-ok/15"
                                : "text-sf-warn bg-sf-warn/15"
                            }`}
                          >
                            {ok ? "OK" : "AVISO"}
                          </span>
                        </div>
                      );
                    })}
                  </div>
                ) : (
                  <div className="text-[11px] text-sf-text-dim py-1">
                    {healthBusy ? "Verificando dispositivos do Windows..." : "Clique em atualizar para verificar."}
                  </div>
                )}

                {healthMsg && (
                  <div className="text-[10px] font-mono text-sf-accent">
                    {healthMsg}
                  </div>
                )}
              </div>

              {/* Latency Profile Selector */}
              <div className="bg-sf-glass rounded-xl p-3.5 space-y-2.5">
                <div className="flex items-center gap-2 text-sf-text font-semibold">
                  <Gauge className="w-3.5 h-3.5 text-sf-accent" />
                  <span>Perfil de Latência / Buffer</span>
                </div>
                <div className="grid grid-cols-3 gap-2">
                  {(
                    [
                      {
                        id: "ultra_low" as LatencyProfile,
                        label: "Ultra Baixa",
                        desc: "~12–15 ms • Competitivo",
                      },
                      {
                        id: "balanced" as LatencyProfile,
                        label: "Balanceada",
                        desc: "~15–18 ms • Recomendado",
                      },
                      {
                        id: "stable" as LatencyProfile,
                        label: "Estável",
                        desc: "~20–25 ms • Edição",
                      },
                    ]
                  ).map((opt) => {
                    const active = (config.latency_profile ?? "balanced") === opt.id;
                    return (
                      <button
                        key={opt.id}
                        onClick={() => onChangeLatencyProfile(opt.id)}
                        className={`p-2.5 rounded-xl text-center transition duration-150 ease-sf-out active:scale-[0.98] ${
                          active
                            ? "bg-sf-accent/12 ring-1 ring-sf-accent/40 text-sf-text"
                            : "bg-sf-input/65 hover:bg-sf-glass-hover text-sf-text-muted hover:text-sf-text"
                        }`}
                      >
                        <div className="text-[11px] font-mono font-bold">
                          {opt.label}
                        </div>
                        <div className="text-[9px] text-sf-text-dim mt-0.5 sf-tabular">
                          {opt.desc}
                        </div>
                      </button>
                    );
                  })}
                </div>
              </div>

              <div className="bg-sf-glass rounded-xl p-3.5 flex items-center justify-between gap-3">
                <div>
                  <div className="text-sf-text font-semibold">
                    Ocultar dispositivos de outros programas de áudio
                  </div>
                  <div className="text-[11px] text-sf-text-muted">
                    Oculta entradas e saídas de Voicemeeter, Patchd, Sonar, Wave Link, Krisp, etc. nos seletores e no Auto-Patch. Cabos VB-CABLE e Virtual Audio Cable (Line 1) continuam visíveis.
                  </div>
                </div>
                <button
                  type="button"
                  onClick={() => onChangeHideThirdPartyDevices(!hideThirdParty)}
                  className={`px-3 py-1 rounded-full text-[10px] font-mono font-bold shrink-0 transition duration-150 ease-sf-out active:scale-[0.95] ${
                    hideThirdParty
                      ? "bg-sf-accent text-sf-accent-fg"
                      : "bg-sf-glass-active text-sf-text-muted hover:text-sf-text"
                  }`}
                >
                  {hideThirdParty ? "ON" : "OFF"}
                </button>
              </div>

              <div className="bg-sf-glass rounded-xl p-3.5 space-y-2">
                <div className="text-sf-text font-semibold">
                  Silent Sink padrão (evita som dobrado / eco)
                </div>
                <p className="text-[11px] text-sf-text-muted">
                  Saída silenciosa usada pelo Windows quando um app é capturado
                  diretamente pelo Routing. Nunca usa o <code className="text-sf-text">CABLE Input</code>{" "}
                  do seu microfone.
                </p>
                <select
                  value={config.silent_sink_device_id ?? ""}
                  onChange={(e) => onChangeSilentSink(e.target.value || null)}
                  className="w-full bg-sf-input/85 text-[11px] font-mono text-sf-text rounded-lg px-2.5 py-2 focus:outline-none focus:ring-1 focus:ring-sf-accent/50 transition duration-150 ease-sf-out"
                >
                  <option value="">Automático (preferir saída digital)</option>
                  {silentSinkOptions.map((d) => (
                    <option key={d.id} value={d.id}>
                      {d.name}
                    </option>
                  ))}
                </select>
              </div>

              <div className="bg-sf-glass rounded-xl p-3.5 space-y-2.5">
                <div className="flex items-center justify-between">
                  <div className="text-sf-text font-semibold sf-tabular">
                    Regras de Routing salvas ({rules.length})
                  </div>
                </div>
                {rules.length === 0 ? (
                  <div className="text-[11px] text-sf-text-dim py-2">
                    Nenhuma regra salva ainda. Use o botão de Routing em qualquer
                    canal.
                  </div>
                ) : (
                  <div className="space-y-1.5 max-h-48 overflow-y-auto sf-no-scrollbar pr-0.5">
                    {rules.map((r) => (
                      <div
                        key={r.process_name}
                        className="flex items-center justify-between gap-2 px-3 py-1.5 rounded-xl bg-sf-input/65"
                      >
                        <div className="min-w-0">
                          <span className="text-sf-text font-medium">
                            {r.display_name}
                          </span>
                          <span className="text-[10px] font-mono text-sf-text-dim ml-2">
                            {r.process_name}
                          </span>
                        </div>
                        <div className="flex items-center gap-2 shrink-0">
                          <span className="px-2 py-0.5 rounded-md bg-sf-secondary/15 text-sf-secondary text-[10px] font-mono font-bold">
                            {getChannelName(r.channel_id)}
                          </span>
                          <button
                            onClick={() => onRemoveRule(r.process_name)}
                            className="text-sf-text-dim hover:text-sf-danger p-1 rounded-md hover:bg-sf-danger/10 transition duration-150 ease-sf-out"
                            title="Remover regra"
                          >
                            <Trash2 className="w-3.5 h-3.5" />
                          </button>
                        </div>
                      </div>
                    ))}
                  </div>
                )}
              </div>

              <div className="flex flex-wrap gap-2">
                <button
                  onClick={onAutoPatch}
                  className="px-3.5 py-2 rounded-xl bg-sf-glass hover:bg-sf-glass-hover active:scale-[0.97] text-[11px] font-mono text-sf-accent flex items-center gap-1.5 transition duration-150 ease-sf-out"
                >
                  <Wand2 className="w-3.5 h-3.5" />
                  <span>Auto-Patch Tudo</span>
                </button>
                <button
                  onClick={onOpenWindowsMixer}
                  className="px-3.5 py-2 rounded-xl bg-sf-glass hover:bg-sf-glass-hover active:scale-[0.97] text-[11px] font-mono text-sf-text flex items-center gap-1.5 transition duration-150 ease-sf-out"
                >
                  <ExternalLink className="w-3.5 h-3.5 text-sf-secondary" />
                  <span>Abrir Mixer de Volume do Windows</span>
                </button>
              </div>
            </>
          )}

          {tab === "hotkeys" && (
            <div className="space-y-3">
              <div className="flex items-center justify-between gap-2">
                <div>
                  <div className="text-sf-text font-semibold">
                    Atalhos Globais de Teclado (opcional)
                  </div>
                  <div className="text-[11px] text-sf-text-muted">
                    Usa <code className="text-sf-text">RegisterHotKey</code> oficial do Windows — seguro para anti-cheat (Vanguard/VAC/EAC).
                  </div>
                </div>
                <button
                  onClick={addHotkey}
                  className="px-3 py-1.5 rounded-lg bg-sf-accent text-sf-accent-fg hover:opacity-90 active:scale-[0.97] text-[10px] font-mono font-bold flex items-center gap-1 shrink-0 transition duration-150 ease-sf-out"
                >
                  <Plus className="w-3.5 h-3.5" />
                  <span>Novo Atalho</span>
                </button>
              </div>

              {hotkeys.length === 0 ? (
                <div className="bg-sf-glass rounded-xl p-6 text-center text-[11px] text-sf-text-dim">
                  Nenhum atalho configurado. Clique em <strong className="text-sf-text">Novo Atalho</strong> para mapear qualquer tecla.
                </div>
              ) : (
                <div className="space-y-2">
                  {hotkeys.map((hk) => {
                    const isCapturing = capturingId === hk.id;
                    return (
                      <div
                        key={hk.id}
                        className="bg-sf-glass rounded-xl p-3 space-y-2"
                      >
                        <div className="flex items-center gap-2">
                          <input
                            value={hk.label}
                            onChange={(e) => updateHotkey(hk.id, { label: e.target.value })}
                            className="flex-1 bg-sf-input/85 rounded-lg px-2.5 py-1 text-[11px] text-sf-text placeholder:text-sf-text-dim focus:outline-none focus:ring-1 focus:ring-sf-accent/50 transition duration-150 ease-sf-out"
                            placeholder="Descrição"
                          />
                          <button
                            onClick={() => setCapturingId(isCapturing ? null : hk.id)}
                            className={`px-2.5 py-1 rounded-lg text-[10px] font-mono font-bold min-w-[125px] text-center transition duration-150 ease-sf-out active:scale-[0.97] ${
                              isCapturing
                                ? "bg-sf-warn text-sf-accent-fg"
                                : "bg-sf-glass-active text-sf-accent hover:ring-1 hover:ring-sf-accent/40"
                            }`}
                          >
                            {isCapturing ? "Pressione tecla..." : hk.key_display || "Capturar Tecla"}
                          </button>
                          <button
                            onClick={() => updateHotkey(hk.id, { enabled: !hk.enabled })}
                            className={`px-2.5 py-1 rounded-full text-[9px] font-mono font-bold transition duration-150 ease-sf-out active:scale-[0.95] ${
                              hk.enabled
                                ? "bg-sf-accent text-sf-accent-fg"
                                : "bg-sf-glass-active text-sf-text-muted hover:text-sf-text"
                            }`}
                          >
                            {hk.enabled ? "ON" : "OFF"}
                          </button>
                          <button
                            onClick={() => onChangeHotkeys(hotkeys.filter((x) => x.id !== hk.id))}
                            className="p-1 rounded-md text-sf-text-dim hover:text-sf-danger hover:bg-sf-danger/10 transition duration-150 ease-sf-out"
                            title="Remover atalho"
                          >
                            <Trash2 className="w-3.5 h-3.5" />
                          </button>
                        </div>

                        <div className="flex flex-wrap items-center gap-2">
                          <select
                            value={hk.action_type}
                            onChange={(e) => {
                              const act = e.target.value as GlobalHotkey["action_type"];
                              const patch: Partial<GlobalHotkey> = { action_type: act };
                              if (
                                act === "TOGGLE_INPUT_MUTE" ||
                                act === "TOGGLE_INPUT_FX" ||
                                act === "ADJUST_INPUT_VOLUME"
                              ) {
                                patch.target_id = config.inputs[0]?.id ?? "";
                              } else if (act === "TOGGLE_OUTPUT_MUTE") {
                                patch.target_kind = "hw";
                                patch.target_id = config.hw_outputs[0]?.id ?? "";
                              } else if (act === "APPLY_USER_PRESET") {
                                patch.target_id = config.user_presets?.[0]?.id ?? "";
                              } else if (act === "MEDIA") {
                                patch.secondary_id = "play_pause";
                              }
                              updateHotkey(hk.id, patch);
                            }}
                            className="bg-sf-input/85 rounded-lg px-2 py-1 text-[10px] font-mono text-sf-text focus:outline-none focus:ring-1 focus:ring-sf-accent/50 transition duration-150 ease-sf-out"
                          >
                            <option value="TOGGLE_INPUT_MUTE">Mutar/Desmutar Canal</option>
                            <option value="TOGGLE_INPUT_FX">Ligar/Desligar FX</option>
                            <option value="TOGGLE_OUTPUT_MUTE">Mutar Saída / Bus</option>
                            <option value="ADJUST_INPUT_VOLUME">Volume Relativo (±dB)</option>
                            <option value="MEDIA">Controle de Mídia</option>
                            <option value="APPLY_USER_PRESET">Aplicar Preset</option>
                          </select>

                          {(hk.action_type === "TOGGLE_INPUT_MUTE" ||
                            hk.action_type === "TOGGLE_INPUT_FX" ||
                            hk.action_type === "ADJUST_INPUT_VOLUME") && (
                            <select
                              value={hk.target_id}
                              onChange={(e) => updateHotkey(hk.id, { target_id: e.target.value })}
                              className="bg-sf-input/85 rounded-lg px-2 py-1 text-[10px] font-mono text-sf-text focus:outline-none focus:ring-1 focus:ring-sf-accent/50 transition duration-150 ease-sf-out"
                            >
                              {config.inputs.map((c) => (
                                <option key={c.id} value={c.id}>
                                  {c.name}
                                </option>
                              ))}
                            </select>
                          )}

                          {hk.action_type === "ADJUST_INPUT_VOLUME" && (
                            <input
                              type="number"
                              step={1}
                              min={-24}
                              max={24}
                              value={hk.value_db}
                              onChange={(e) =>
                                updateHotkey(hk.id, { value_db: Number(e.target.value) || 0 })
                              }
                              className="w-16 bg-sf-input/85 rounded-lg px-2 py-1 text-[10px] font-mono sf-tabular text-sf-text focus:outline-none focus:ring-1 focus:ring-sf-accent/50 transition duration-150 ease-sf-out"
                              title="Passo em dB (ex.: -3 ou +3)"
                            />
                          )}

                          {hk.action_type === "TOGGLE_OUTPUT_MUTE" && (
                            <select
                              value={`${hk.target_kind}:${hk.target_id}`}
                              onChange={(e) => {
                                const [kind, id] = e.target.value.split(":");
                                updateHotkey(hk.id, {
                                  target_kind: kind === "bus" ? "bus" : "hw",
                                  target_id: id,
                                });
                              }}
                              className="bg-sf-input/85 rounded-lg px-2 py-1 text-[10px] font-mono text-sf-text focus:outline-none focus:ring-1 focus:ring-sf-accent/50 transition duration-150 ease-sf-out"
                            >
                              {config.hw_outputs.map((h) => (
                                <option key={h.id} value={`hw:${h.id}`}>
                                  HW: {h.name}
                                </option>
                              ))}
                              {config.buses.map((b) => (
                                <option key={b.id} value={`bus:${b.id}`}>
                                  BUS: {b.name}
                                </option>
                              ))}
                            </select>
                          )}

                          {hk.action_type === "MEDIA" && (
                            <select
                              value={hk.secondary_id || "play_pause"}
                              onChange={(e) => updateHotkey(hk.id, { secondary_id: e.target.value })}
                              className="bg-sf-input/85 rounded-lg px-2 py-1 text-[10px] font-mono text-sf-text focus:outline-none focus:ring-1 focus:ring-sf-accent/50 transition duration-150 ease-sf-out"
                            >
                              <option value="play_pause">Play / Pause</option>
                              <option value="next">Próxima Música</option>
                              <option value="previous">Música Anterior</option>
                            </select>
                          )}

                          {hk.action_type === "APPLY_USER_PRESET" && (
                            <select
                              value={hk.target_id}
                              onChange={(e) => updateHotkey(hk.id, { target_id: e.target.value })}
                              className="bg-sf-input/85 rounded-lg px-2 py-1 text-[10px] font-mono text-sf-text focus:outline-none focus:ring-1 focus:ring-sf-accent/50 transition duration-150 ease-sf-out"
                            >
                              {(config.user_presets ?? []).length === 0 && (
                                <option value="">Sem presets salvos</option>
                              )}
                              {(config.user_presets ?? []).map((p) => (
                                <option key={p.id} value={p.id}>
                                  {p.name}
                                </option>
                              ))}
                            </select>
                          )}
                        </div>
                      </div>
                    );
                  })}
                </div>
              )}
            </div>
          )}

          {tab === "system" && (
            <>
              {/* Self-Update Section (GitHub Releases) */}
              <div className="bg-sf-glass rounded-xl p-3.5 space-y-2.5">
                <div className="flex items-center justify-between gap-2">
                  <div className="flex items-center gap-2">
                    <Download className="w-4 h-4 text-sf-secondary" />
                    <span className="text-sf-text font-semibold">
                      Atualizações (GitHub Releases)
                    </span>
                  </div>
                  <span className="px-2 py-0.5 rounded-md bg-sf-secondary/15 text-sf-secondary text-[10px] font-mono font-bold sf-tabular">
                    v{appVersion}
                  </span>
                </div>
                <div className="flex items-center justify-between gap-2">
                  <div className="flex-1 min-w-0 bg-sf-input/85 rounded-lg px-2.5 py-1.5 flex items-center justify-between gap-2">
                    <span className="text-[11px] font-mono text-sf-text truncate">
                      {FIXED_UPDATE_REPO}
                    </span>
                    <span className="text-[9px] font-mono uppercase tracking-wider text-sf-accent shrink-0">
                      Fixo
                    </span>
                  </div>
                  <button
                    disabled={updateBusy}
                    onClick={handleCheckUpdates}
                    className="px-3 py-1.5 rounded-lg bg-sf-glass-active hover:bg-white/[0.16] active:scale-[0.97] text-[10px] font-mono text-sf-text font-bold shrink-0 disabled:opacity-50 transition duration-150 ease-sf-out"
                  >
                    {updateBusy ? "..." : "Verificar"}
                  </button>
                </div>
                <div className="text-[10px] text-sf-text-dim">
                  Canal oficial fixo · verificado via <code className="text-sf-text">HTTPS + SHA-256</code>.
                </div>
                {updateMsg && (
                  <div className="text-[10px] font-mono text-sf-text-muted">
                    {updateMsg}
                  </div>
                )}
                {updateInfo?.update_available && (
                  <div className="p-2.5 rounded-xl bg-sf-accent/12 ring-1 ring-sf-accent/30 flex items-center justify-between gap-2">
                    <div className="min-w-0">
                      <div className="text-[11px] text-sf-accent font-bold sf-tabular">
                        SoundFlow v{updateInfo.latest_version} disponível
                      </div>
                      {updateInfo.notes && (
                        <div className="text-[10px] text-sf-text-muted truncate">
                          {updateInfo.notes}
                        </div>
                      )}
                    </div>
                    <button
                      disabled={updateBusy}
                      onClick={handleInstallUpdate}
                      className="px-3 py-1.5 rounded-lg bg-sf-accent hover:opacity-90 active:scale-[0.97] text-sf-accent-fg text-[10px] font-mono font-bold shrink-0 transition duration-150 ease-sf-out"
                    >
                      Baixar e Instalar
                    </button>
                  </div>
                )}
              </div>

              <div className="bg-sf-glass rounded-xl p-3.5 flex items-center justify-between gap-3">
                <div className="flex items-center gap-3">
                  <Sparkles className="w-4 h-4 text-sf-accent" />
                  <div>
                    <div className="text-sf-text font-semibold">
                      Assistente de 1ª Configuração
                    </div>
                    <div className="text-[11px] text-sf-text-muted">
                      Reabre o passo a passo dos cabos virtuais e Auto-Patch.
                    </div>
                  </div>
                </div>
                <button
                  onClick={() => {
                    onClose();
                    onReopenOnboarding();
                  }}
                  className="px-3 py-1.5 rounded-lg bg-sf-glass-active hover:bg-white/[0.16] active:scale-[0.97] text-[10px] font-mono text-sf-text transition duration-150 ease-sf-out"
                >
                  Reabrir
                </button>
              </div>

              <div className="bg-sf-glass rounded-xl p-3.5 flex items-center justify-between gap-3">
                <div className="flex items-center gap-3">
                  <div className="w-9 h-9 rounded-lg bg-sf-glass-active flex items-center justify-center text-sf-accent">
                    <Power className="w-4 h-4" />
                  </div>
                  <div>
                    <div className="text-sf-text font-semibold">
                      Iniciar com o Windows
                    </div>
                    <div className="text-[11px] text-sf-text-muted">
                      Adiciona o SoundFlow em <code className="text-sf-text">HKCU\...\Run</code> (sem pedir admin).
                    </div>
                  </div>
                </div>
                <button
                  disabled={startupBusy}
                  onClick={toggleStartup}
                  className={`px-3.5 py-1.5 rounded-full text-[10px] font-mono font-bold transition duration-150 ease-sf-out active:scale-[0.95] ${
                    startupEnabled
                      ? "bg-sf-accent text-sf-accent-fg"
                      : "bg-sf-glass-active text-sf-text-muted hover:text-sf-text"
                  }`}
                >
                  {startupEnabled ? "ATIVO" : "INATIVO"}
                </button>
              </div>

              <div className="bg-sf-glass rounded-xl p-3.5 flex items-center justify-between gap-3">
                <div className="flex items-center gap-3">
                  <div className="w-9 h-9 rounded-lg bg-sf-glass-active flex items-center justify-center text-sf-secondary">
                    <Minimize2 className="w-4 h-4" />
                  </div>
                  <div>
                    <div className="text-sf-text font-semibold">
                      Minimizar para a bandeja ao fechar
                    </div>
                    <div className="text-[11px] text-sf-text-muted">
                      Clicar no X mantém o áudio ativo perto do relógio.
                    </div>
                  </div>
                </div>
                <button
                  onClick={() =>
                    onChangeTraySettings({
                      minimize_to_tray: !(config.minimize_to_tray ?? true),
                    })
                  }
                  className={`px-3.5 py-1.5 rounded-full text-[10px] font-mono font-bold transition duration-150 ease-sf-out active:scale-[0.95] ${
                    (config.minimize_to_tray ?? true)
                      ? "bg-sf-accent text-sf-accent-fg"
                      : "bg-sf-glass-active text-sf-text-muted hover:text-sf-text"
                  }`}
                >
                  {(config.minimize_to_tray ?? true) ? "ON" : "OFF"}
                </button>
              </div>

              <div className="bg-sf-glass rounded-xl p-3.5 flex items-center justify-between gap-3">
                <div>
                  <div className="text-sf-text font-semibold">
                    Iniciar minimizado na bandeja
                  </div>
                  <div className="text-[11px] text-sf-text-muted">
                    Ao abrir o SoundFlow, fica oculto até clicar no ícone perto do relógio.
                  </div>
                </div>
                <button
                  onClick={() =>
                    onChangeTraySettings({
                      start_minimized: !(config.start_minimized ?? false),
                    })
                  }
                  className={`px-3.5 py-1.5 rounded-full text-[10px] font-mono font-bold transition duration-150 ease-sf-out active:scale-[0.95] ${
                    (config.start_minimized ?? false)
                      ? "bg-sf-accent text-sf-accent-fg"
                      : "bg-sf-glass-active text-sf-text-muted hover:text-sf-text"
                  }`}
                >
                  {(config.start_minimized ?? false) ? "ON" : "OFF"}
                </button>
              </div>

              <div className="bg-sf-accent/10 ring-1 ring-sf-accent/25 rounded-xl p-3.5 space-y-1.5">
                <div className="flex items-center gap-2 text-sf-accent font-semibold">
                  <ShieldCheck className="w-4 h-4" />
                  <span>100% Seguro para Anti-Cheat (Vanguard / VAC / EAC)</span>
                </div>
                <p className="leading-relaxed text-sf-text-muted">
                  O {BRAND.name} captura áudio em modo usuário via{" "}
                  <code className="text-sf-text">WASAPI Process Loopback</code> — sem
                  injeção de DLL, sem hooks de API e sem drivers de kernel não
                  assinados.
                </p>
              </div>

              <div className="bg-sf-input/80 rounded-xl p-3.5 font-mono text-[11px] space-y-2 sf-tabular">
                <div className="flex justify-between">
                  <span className="text-sf-text-muted">REMOTE WS / UDP DISCOVERY</span>
                  <span className="text-sf-text">
                    TCP {config.remote_port} / UDP 9754
                  </span>
                </div>
                <div className="flex justify-between">
                  <span className="text-sf-text-muted">PAIRING TOKEN</span>
                  <span className="text-sf-accent font-bold">
                    {config.remote_token}
                  </span>
                </div>
              </div>
            </>
          )}
        </div>
      </div>
    </div>
  );
};
