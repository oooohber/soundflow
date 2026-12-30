import React, { useEffect, useState } from "react";
import { invoke } from "@tauri-apps/api/core";
import {
  AlertTriangle,
  CheckCircle2,
  Download,
  ExternalLink,
  Loader2,
  Power,
  QrCode,
  RefreshCw,
  Smartphone,
  Wand2,
  X,
} from "lucide-react";
import { BRAND } from "../config/brand";
import { AudioDeviceInfo, AudioHealthReport, MixerConfig } from "../types/mixer";
import { SoundFlowLogo } from "./SoundFlowLogo";

interface OnboardingModalProps {
  config: MixerConfig;
  devices: AudioDeviceInfo[];
  onRefreshDevices: () => void;
  onAutoPatch: () => Promise<void>;
  onChangeTraySettings: (patch: {
    minimize_to_tray?: boolean;
    start_minimized?: boolean;
  }) => void;
  onOpenQr: () => void;
  onFinish: () => void;
}

const CABLE_CHECKS = [
  {
    id: "vbcable",
    label: "VB-CABLE (MIC Processado / BUS 1)",
    url: "https://vb-audio.com/Cable/",
    match: (name: string) =>
      /cable (input|output)/i.test(name) && !/hi-fi|16\s*ch/i.test(name),
  },
  {
    id: "hifi",
    label: "VB-Audio Hi-Fi Cable (DESKTOP)",
    url: "https://vb-audio.com/Cable/index.htm#DownloadASIOBridge",
    match: (name: string) => /hi-fi cable/i.test(name),
  },
  {
    id: "vac",
    label: "VAC Lite — Line 1 (CALL / Discord)",
    url: "https://vac.muzychenko.net/en/download.htm",
    match: (name: string) => /line 1/i.test(name),
  },
];

export const OnboardingModal: React.FC<OnboardingModalProps> = ({
  config,
  devices,
  onRefreshDevices,
  onAutoPatch,
  onChangeTraySettings,
  onOpenQr,
  onFinish,
}) => {
  const [step, setStep] = useState<0 | 1 | 2>(0);
  const [busy, setBusy] = useState(false);
  const [installingCableId, setInstallingCableId] = useState<string | null>(null);
  const [cableStatusMsg, setCableStatusMsg] = useState<{
    type: "ok" | "error";
    text: string;
  } | null>(null);
  const [health, setHealth] = useState<AudioHealthReport | null>(null);
  const [startupEnabled, setStartupEnabled] = useState(false);
  const [statusMsg, setStatusMsg] = useState<string | null>(null);

  useEffect(() => {
    invoke<boolean>("get_startup_enabled")
      .then((v) => setStartupEnabled(v))
      .catch(() => setStartupEnabled(false));
  }, []);

  const refreshHealth = async () => {
    try {
      const r = await invoke<AudioHealthReport>("check_audio_health");
      setHealth(r);
    } catch {
      // ignore
    }
  };

  useEffect(() => {
    if (step === 1) {
      refreshHealth();
    }
  }, [step]);

  const handleAutoPatchAndFix = async () => {
    setBusy(true);
    setStatusMsg(null);
    try {
      await onAutoPatch();
      const report = await invoke<AudioHealthReport>("fix_windows_audio_defaults");
      setHealth(report);
      setStatusMsg(
        report.all_ok
          ? "Tudo configurado automaticamente!"
          : "Canais configurados — verifique os avisos abaixo."
      );
    } catch (err) {
      setStatusMsg(`Aviso: ${String(err)}`);
    } finally {
      setBusy(false);
    }
  };

  const toggleStartup = async () => {
    try {
      const next = await invoke<boolean>("set_startup_enabled", {
        enabled: !startupEnabled,
      });
      setStartupEnabled(next);
    } catch {
      // ignore
    }
  };

  const openUrl = (url: string) => {
    invoke("open_external_url", { url }).catch(() => {});
  };

  const handleInstallVbCable = async () => {
    setInstallingCableId("vbcable");
    setCableStatusMsg(null);
    try {
      const msg = await invoke<string>("install_vb_cable");
      onRefreshDevices();
      await refreshHealth();
      setCableStatusMsg({
        type: "ok",
        text: msg || "VB-CABLE instalado com sucesso! (www.vb-cable.com)",
      });
    } catch (err) {
      setCableStatusMsg({
        type: "error",
        text: `${String(err)} — Você também pode baixar manualmente em www.vb-cable.com.`,
      });
    } finally {
      setInstallingCableId(null);
    }
  };

  return (
    <div className="fixed inset-0 bg-black/70 backdrop-blur-md z-50 flex items-center justify-center p-4">
      <div className="w-full max-w-xl sf-fluid-panel rounded-2xl overflow-hidden flex flex-col">
        {/* Header */}
        <div className="px-5 py-4 border-b border-white/[0.06] flex items-center justify-between">
          <div className="flex items-center gap-2.5">
            <SoundFlowLogo size={22} className="shrink-0" />
            <span className="text-xs font-mono tracking-widest text-sf-text font-bold">
              BEM-VINDO AO {BRAND.name.toUpperCase()} · CONFIGURAÇÃO RÁPIDA
            </span>
          </div>
          <button
            onClick={onFinish}
            className="text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-hover p-1.5 rounded-lg transition duration-150 ease-sf-out active:scale-[0.97]"
            title="Pular assistente"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        {/* Stepper pills */}
        <div className="px-5 pt-4 flex items-center gap-2">
          {["1. Cabos Virtuais", "2. Auto-Configurar", "3. Bandeja & App"].map(
            (label, idx) => (
              <button
                key={label}
                onClick={() => setStep(idx as 0 | 1 | 2)}
                className={`flex-1 py-1.5 rounded-lg text-[10px] font-mono font-bold transition duration-150 ease-sf-out active:scale-[0.98] sf-tabular ${
                  step === idx
                    ? "bg-sf-accent text-sf-accent-fg"
                    : step > idx
                      ? "bg-sf-accent/12 text-sf-accent ring-1 ring-sf-accent/30"
                      : "bg-sf-glass text-sf-text-muted hover:bg-sf-glass-hover hover:text-sf-text"
                }`}
              >
                {label}
              </button>
            )
          )}
        </div>

        {/* Body */}
        <div className="p-5 space-y-4 text-xs text-sf-text-muted">
          {step === 0 && (
            <>
              <p className="leading-relaxed">
                Para separar <strong className="text-sf-text">Mic</strong>,{" "}
                <strong className="text-sf-text">Desktop</strong> e{" "}
                <strong className="text-sf-text">Call</strong> em canais independentes,
                recomendamos estes 3 cabos virtuais gratuitos e assinados (100%
                seguros para Vanguard/VAC/EAC):
              </p>

              <div className="space-y-2">
                {CABLE_CHECKS.map((cable) => {
                  const found = devices.some((d) => cable.match(d.name));
                  return (
                    <div
                      key={cable.id}
                      className={`p-3 rounded-xl flex items-center justify-between gap-3 ${
                        found
                          ? "bg-sf-ok/10 ring-1 ring-sf-ok/25"
                          : "bg-sf-warn/10 ring-1 ring-sf-warn/25"
                      }`}
                    >
                      <div className="flex items-center gap-2.5 min-w-0">
                        {found ? (
                          <CheckCircle2 className="w-4 h-4 text-sf-ok shrink-0" />
                        ) : (
                          <AlertTriangle className="w-4 h-4 text-sf-warn shrink-0" />
                        )}
                        <div className="min-w-0">
                          <div className="text-sf-text font-medium truncate">
                            {cable.label}
                          </div>
                          <div className="text-[10px] font-mono text-sf-text-muted">
                            {found ? "Detectado no Windows" : "Não detectado"}
                          </div>
                        </div>
                      </div>
                      {!found && (
                        <div className="flex items-center gap-1.5 shrink-0">
                          {cable.id === "vbcable" && (
                            <button
                              disabled={installingCableId !== null}
                              onClick={handleInstallVbCable}
                              className="px-2.5 py-1.5 rounded-lg bg-sf-accent hover:opacity-90 active:scale-[0.97] disabled:opacity-60 text-sf-accent-fg text-[10px] font-mono font-bold flex items-center gap-1 shrink-0 transition duration-150 ease-sf-out"
                              title="Baixar e instalar VB-CABLE (www.vb-cable.com)"
                            >
                              {installingCableId === "vbcable" ? (
                                <Loader2 className="w-3 h-3 animate-spin" />
                              ) : (
                                <Download className="w-3 h-3" />
                              )}
                              <span>
                                {installingCableId === "vbcable"
                                  ? "Instalando..."
                                  : "Instalar VB-CABLE"}
                              </span>
                            </button>
                          )}
                          <button
                            onClick={() => openUrl(cable.url)}
                            className="px-2.5 py-1.5 rounded-lg bg-sf-glass hover:bg-sf-glass-hover active:scale-[0.97] text-[10px] font-mono text-sf-secondary flex items-center gap-1 shrink-0 transition duration-150 ease-sf-out"
                          >
                            <span>Baixar</span>
                            <ExternalLink className="w-3 h-3" />
                          </button>
                        </div>
                      )}
                    </div>
                  );
                })}
              </div>

              {cableStatusMsg && (
                <div
                  className={`px-3 py-2 rounded-xl text-[11px] font-mono ${
                    cableStatusMsg.type === "ok"
                      ? "bg-sf-ok/12 text-sf-ok ring-1 ring-sf-ok/25"
                      : "bg-sf-danger/12 text-sf-danger ring-1 ring-sf-danger/25"
                  }`}
                >
                  {cableStatusMsg.text}
                </div>
              )}

              <div className="flex items-center justify-between gap-2 flex-wrap">
                <button
                  onClick={onRefreshDevices}
                  className="px-3 py-1.5 rounded-lg bg-sf-glass hover:bg-sf-glass-hover active:scale-[0.97] text-[10px] font-mono text-sf-text flex items-center gap-1.5 transition duration-150 ease-sf-out"
                >
                  <RefreshCw className="w-3 h-3" />
                  <span>Re-verificar dispositivos</span>
                </button>
                <span className="text-[10px] text-sf-text-dim">
                  VB-CABLE por VB-Audio ({" "}
                  <button
                    type="button"
                    onClick={() => openUrl("https://www.vb-cable.com")}
                    className="underline hover:text-sf-secondary transition"
                  >
                    www.vb-cable.com
                  </button>{" "}
                  )
                </span>
              </div>
            </>
          )}

          {step === 1 && (
            <>
              <p className="leading-relaxed">
                Clique abaixo para o {BRAND.name} mapear automaticamente seu microfone,
                fone, cabos virtuais e corrigir os padrões de áudio do Windows em 1
                clique.
              </p>

              <button
                disabled={busy}
                onClick={handleAutoPatchAndFix}
                className="w-full py-2.5 rounded-xl bg-sf-accent hover:opacity-90 active:scale-[0.985] disabled:opacity-50 text-sf-accent-fg font-mono font-bold text-xs flex items-center justify-center gap-2 transition duration-150 ease-sf-out"
              >
                <Wand2 className="w-4 h-4" />
                <span>
                  {busy ? "Configurando..." : "Auto-Patch Canais + Corrigir Windows"}
                </span>
              </button>

              {statusMsg && (
                <div className="text-[11px] font-mono text-sf-accent">
                  {statusMsg}
                </div>
              )}

              {health && (
                <div className="space-y-1.5">
                  {health.items.map((item) => {
                    const ok = item.status === "ok";
                    return (
                      <div
                        key={item.id}
                        className="px-3 py-2 rounded-xl bg-sf-glass flex items-center justify-between gap-2"
                      >
                        <div className="flex items-center gap-2 min-w-0">
                          {ok ? (
                            <CheckCircle2 className="w-3.5 h-3.5 text-sf-ok shrink-0" />
                          ) : (
                            <AlertTriangle className="w-3.5 h-3.5 text-sf-warn shrink-0" />
                          )}
                          <span className="text-sf-text text-[11px] truncate">
                            {item.label}
                          </span>
                        </div>
                        <span className="text-[10px] font-mono text-sf-text-muted truncate max-w-[48%] sf-tabular">
                          {item.current}
                        </span>
                      </div>
                    );
                  })}
                </div>
              )}
            </>
          )}

          {step === 2 && (
            <>
              <div className="bg-sf-glass rounded-xl p-3.5 flex items-center justify-between gap-3">
                <div className="flex items-center gap-3">
                  <Power className="w-4 h-4 text-sf-accent" />
                  <div>
                    <div className="text-sf-text font-semibold">
                      Iniciar com o Windows
                    </div>
                    <div className="text-[11px] text-sf-text-muted">
                      Mantém seu áudio pronto assim que ligar o PC.
                    </div>
                  </div>
                </div>
                <button
                  onClick={toggleStartup}
                  className={`px-3 py-1 rounded-full text-[10px] font-mono font-bold transition duration-150 ease-sf-out active:scale-[0.95] ${
                    startupEnabled
                      ? "bg-sf-accent text-sf-accent-fg"
                      : "bg-sf-glass-active text-sf-text-muted hover:text-sf-text"
                  }`}
                >
                  {startupEnabled ? "ATIVO" : "OFF"}
                </button>
              </div>

              <div className="bg-sf-glass rounded-xl p-3.5 flex items-center justify-between gap-3">
                <div>
                  <div className="text-sf-text font-semibold">
                    Minimizar para a bandeja ao fechar
                  </div>
                  <div className="text-[11px] text-sf-text-muted">
                    Fechar no X mantém o som rodando perto do relógio.
                  </div>
                </div>
                <button
                  onClick={() =>
                    onChangeTraySettings({
                      minimize_to_tray: !(config.minimize_to_tray ?? true),
                    })
                  }
                  className={`px-3 py-1 rounded-full text-[10px] font-mono font-bold transition duration-150 ease-sf-out active:scale-[0.95] ${
                    (config.minimize_to_tray ?? true)
                      ? "bg-sf-accent text-sf-accent-fg"
                      : "bg-sf-glass-active text-sf-text-muted hover:text-sf-text"
                  }`}
                >
                  {(config.minimize_to_tray ?? true) ? "ON" : "OFF"}
                </button>
              </div>

              <div className="bg-sf-secondary/12 ring-1 ring-sf-secondary/30 rounded-xl p-3.5 flex items-center justify-between gap-3">
                <div className="flex items-center gap-3">
                  <Smartphone className="w-4 h-4 text-sf-secondary" />
                  <div>
                    <div className="text-sf-text font-semibold">
                      Conectar celular (Audio Deck)
                    </div>
                    <div className="text-[11px] text-sf-text-muted">
                      Use seu Android como mesa de som e Stream Deck sem fio.
                    </div>
                  </div>
                </div>
                <button
                  onClick={onOpenQr}
                  className="px-3 py-1.5 rounded-lg bg-sf-secondary hover:opacity-90 active:scale-[0.97] text-sf-secondary-fg text-[10px] font-mono font-bold flex items-center gap-1 transition duration-150 ease-sf-out"
                >
                  <QrCode className="w-3.5 h-3.5" />
                  <span>Abrir QR</span>
                </button>
              </div>
            </>
          )}
        </div>

        {/* Footer */}
        <div className="px-5 py-3.5 border-t border-white/[0.06] flex items-center justify-between">
          <button
            onClick={() => (step === 0 ? onFinish() : setStep((step - 1) as 0 | 1 | 2))}
            className="px-3 py-1.5 rounded-lg text-[11px] font-mono text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-hover transition duration-150 ease-sf-out active:scale-[0.97]"
          >
            {step === 0 ? "Pular" : "Voltar"}
          </button>
          <button
            onClick={() => (step === 2 ? onFinish() : setStep((step + 1) as 0 | 1 | 2))}
            className="px-4 py-1.5 rounded-lg bg-sf-accent hover:opacity-90 active:scale-[0.97] text-sf-accent-fg font-mono font-bold text-[11px] transition duration-150 ease-sf-out"
          >
            {step === 2 ? "Finalizar" : "Próximo"}
          </button>
        </div>
      </div>
    </div>
  );
};
