import React, { useCallback, useEffect, useRef, useState } from "react";
import { invoke } from "@tauri-apps/api/core";
import { listen } from "@tauri-apps/api/event";
import { Minus, Plus, Wand2 } from "lucide-react";
import {
  AppMixEntry,
  AudioAppInfo,
  AudioDeviceInfo,
  BusConfig,
  ChannelStripConfig,
  DspNodeConfig,
  GlobalHotkey,
  HwOutputConfig,
  LatencyProfile,
  MediaState,
  MeterFrame,
  MixerConfig,
  RemoteInfo,
  UiSettings,
  UserMixerPreset,
} from "./types/mixer";

import {
  applyUiTheme,
  loadUiSettings,
  saveUiSettings,
  toUiThemeSnapshot,
  type UiThemeSnapshot,
} from "./theme/themeEngine";
import {
  extractAlbumAmbient,
  type AlbumAmbientPalette,
} from "./utils/albumAmbient";
import { TopBar } from "./components/TopBar";
import { InputStrip, SubmixTarget } from "./components/InputStrip";
import { BusStrip, HwOutputStrip } from "./components/OutputStrip";
import { DspModal } from "./components/DspModal";
import { QrConnectModal } from "./components/QrConnectModal";
import { SettingsModal } from "./components/SettingsModal";
import { BusStatsPanel } from "./components/BusStatsPanel";
import { AppRouterModal } from "./components/AppRouterModal";
import { AppMixerModal } from "./components/AppMixerModal";
import { AppsMixerView } from "./components/AppsMixerView";
import { SfxView } from "./components/SfxView";
import { PersonaModal } from "./components/PersonaModal";
import { OnboardingModal } from "./components/OnboardingModal";
import { LyricsModal } from "./components/LyricsModal";
import { RightClickCat } from "./components/RightClickCat";
import { useHorizontalWheel } from "./utils/useHorizontalWheel";

const EMPTY_MEDIA: MediaState = {
  available: false,
  source_app: "",
  title: "",
  artist: "",
  album: "",
  is_playing: false,
  thumbnail_b64: null,
};

const EMPTY_METERS: MeterFrame = {
  inputs: {},
  hw_outputs: {},
  buses: {},
  engine_latency_ms: 5.0,
  sample_rate: 48000,
  online: true,
};

const HWheelMain: React.FC<React.HTMLAttributes<HTMLElement>> = (props) => {
  const ref = useHorizontalWheel<HTMLElement>();
  return <main ref={ref} {...props} />;
};

const HWheelDiv: React.FC<React.HTMLAttributes<HTMLDivElement>> = (props) => {
  const ref = useHorizontalWheel<HTMLDivElement>();
  return <div ref={ref} {...props} />;
};

export default function App() {
  const [config, setConfig] = useState<MixerConfig | null>(null);
  const [devices, setDevices] = useState<AudioDeviceInfo[]>([]);
  const [apps, setApps] = useState<AudioAppInfo[]>([]);
  const [meters, setMeters] = useState<MeterFrame>(EMPTY_METERS);
  const [media, setMedia] = useState<MediaState>(EMPTY_MEDIA);
  const [remoteInfo, setRemoteInfo] = useState<RemoteInfo | null>(null);

  const [dspChannelId, setDspChannelId] = useState<string | null>(null);
  const [activeStatsBusId, setActiveStatsBusId] = useState<string | null>(null);
  const [submixTargetId, setSubmixTargetId] = useState<string | null>(null);
  const [appRouterChannelId, setAppRouterChannelId] = useState<string | null>(null);
  const [showAppRouter, setShowAppRouter] = useState(false);
  const [showAppMixer, setShowAppMixer] = useState(false);
  const [activeView, setActiveView] = useState<"mixer" | "apps" | "sfx">("mixer");
  const [showPersonas, setShowPersonas] = useState(false);
  const [showQr, setShowQr] = useState(false);
  const [showSettings, setShowSettings] = useState(false);
  const [showOnboarding, setShowOnboarding] = useState(false);
  const [showLyrics, setShowLyrics] = useState(false);
  const [lyricsWindowOpen, setLyricsWindowOpen] = useState(false);
  const [uiSettings, setUiSettings] = useState<UiSettings>(loadUiSettings);
  const [ambient, setAmbient] = useState<AlbumAmbientPalette | null>(null);
  const lastAmbientWashRef = useRef<string | null>(null);
  const resolvedThemeRef = useRef<UiThemeSnapshot | null>(null);

  if (ambient?.subtleTopRgba) {
    lastAmbientWashRef.current = ambient.subtleTopRgba;
  }

  useEffect(() => {
    const resolved = applyUiTheme(uiSettings);
    saveUiSettings(uiSettings);
    const snapshot = toUiThemeSnapshot(resolved);
    resolvedThemeRef.current = snapshot;
    invoke("set_ui_theme_snapshot", { theme: snapshot }).catch(() => {
      // ignore if backend not ready yet
    });
  }, [uiSettings]);

  useEffect(() => {
    if (uiSettings.interfaceMode === "simple" && activeView === "apps") {
      setActiveView("mixer");
    }
  }, [uiSettings.interfaceMode, activeView]);

  useEffect(() => {
    let cancelled = false;
    if (!media.thumbnail_b64) {
      setAmbient(null);
      return;
    }
    extractAlbumAmbient(media.thumbnail_b64)
      .then((pal) => {
        if (!cancelled) setAmbient(pal);
      })
      .catch(() => {
        if (!cancelled) setAmbient(null);
      });
    return () => {
      cancelled = true;
    };
  }, [media.thumbnail_b64]);

  const saveTimerRef = useRef<number | null>(null);
  const liveTimerRef = useRef<number | null>(null);
  const lastLiveSentRef = useRef<number>(0);
  const latestConfigRef = useRef<MixerConfig | null>(null);

  const refreshSources = useCallback(async () => {
    try {
      const [devs, running] = await Promise.all([
        invoke<AudioDeviceInfo[]>("get_audio_devices"),
        invoke<AudioAppInfo[]>("get_audio_apps"),
      ]);
      setDevices(devs);
      setApps(running);
    } catch (err) {
      console.error("Failed to refresh audio sources", err);
    }
  }, []);

  useEffect(() => {
    (async () => {
      try {
        const [cfg, med, rem] = await Promise.all([
          invoke<MixerConfig>("get_mixer_config"),
          invoke<MediaState>("get_media_state"),
          invoke<RemoteInfo>("get_remote_info"),
        ]);
        setConfig(cfg);
        setMedia(med);
        setRemoteInfo(rem);
        if (resolvedThemeRef.current) {
          invoke("set_ui_theme_snapshot", { theme: resolvedThemeRef.current }).catch(() => {
            // ignore if backend not ready yet
          });
        }
        await refreshSources();
      } catch (err) {
        console.error("Init error:", err);
      }
    })();

    const unlistenPromise = listen<MixerConfig>("mixer-state-changed", (ev) => {
      setConfig(ev.payload);
    });

    const unlistenDevices = listen("audio-devices-changed", () => {
      refreshSources();
    });

    const unlistenLyricsState = listen<boolean>("lyrics-window-state", (ev) => {
      setLyricsWindowOpen(ev.payload);
    });

    const unlistenDockLyrics = listen("dock-lyrics", () => {
      setLyricsWindowOpen(false);
      setShowLyrics(true);
    });

    const meterTimer = window.setInterval(async () => {
      try {
        const m = await invoke<MeterFrame>("get_meters");
        setMeters(m);
      } catch {
        // ignore transient poll error
      }
    }, 45);

    const mediaTimer = window.setInterval(async () => {
      try {
        const [med, rem] = await Promise.all([
          invoke<MediaState>("get_media_state"),
          invoke<RemoteInfo>("get_remote_info"),
        ]);
        setMedia(med);
        setRemoteInfo(rem);
      } catch {
        // ignore
      }
    }, 600);

    return () => {
      window.clearInterval(meterTimer);
      window.clearInterval(mediaTimer);
      if (liveTimerRef.current) {
        window.clearTimeout(liveTimerRef.current);
        liveTimerRef.current = null;
      }
      if (saveTimerRef.current) {
        window.clearTimeout(saveTimerRef.current);
        saveTimerRef.current = null;
      }
      unlistenPromise.then((u) => u());
      unlistenDevices.then((u) => u());
      unlistenLyricsState.then((u) => u());
      unlistenDockLyrics.then((u) => u());
    };
  }, [refreshSources]);

  useEffect(() => {
    if (activeView !== "apps") return;
    let cancelled = false;
    const pollLiveApps = async () => {
      try {
        const live = await invoke<AudioAppInfo[]>("get_live_audio_apps");
        if (cancelled) return;
        setApps((prev) => {
          const map = new Map<string, AudioAppInfo>();
          for (const a of prev) {
            map.set(a.process_name.toLowerCase(), a);
          }
          const liveKeys = new Set<string>();
          for (const la of live) {
            const key = la.process_name.toLowerCase();
            liveKeys.add(key);
            const existing = map.get(key);
            if (existing) {
              map.set(key, {
                ...existing,
                pid: la.pid > 0 ? la.pid : existing.pid,
                display_name: la.display_name || existing.display_name,
                is_open: la.is_open ?? existing.is_open ?? true,
                is_playing: la.is_playing ?? existing.is_playing,
                volume: la.volume ?? existing.volume,
                muted: la.muted ?? existing.muted,
                peak_db: la.peak_db ?? -60,
                device_name: la.device_name || existing.device_name,
                routed_device_id: la.routed_device_id ?? existing.routed_device_id,
                routed_device_name: la.routed_device_name ?? existing.routed_device_name,
                registry_key: la.registry_key ?? existing.registry_key,
              });
            } else {
              map.set(key, la);
            }
          }
          for (const [k, a] of map.entries()) {
            if (!liveKeys.has(k) && ((a.peak_db ?? -60) > -60 || a.is_playing)) {
              map.set(k, { ...a, peak_db: -60, is_playing: false });
            }
          }
          return Array.from(map.values());
        });
      } catch {
        // ignore transient poll error
      }
    };
    pollLiveApps();
    const timer = window.setInterval(pollLiveApps, 250);
    return () => {
      cancelled = true;
      window.clearInterval(timer);
    };
  }, [activeView]);

  const syncConfig = useCallback((next: MixerConfig) => {
    setConfig(next);
    latestConfigRef.current = next;
  }, []);

  const commitConfig = useCallback((next: MixerConfig) => {
    setConfig(next);
    latestConfigRef.current = next;

    // Live audio update: leading + 16ms throttle (~60 Hz) while dragging
    const now = performance.now();
    const elapsed = now - lastLiveSentRef.current;
    if (elapsed >= 16) {
      if (liveTimerRef.current) {
        window.clearTimeout(liveTimerRef.current);
        liveTimerRef.current = null;
      }
      lastLiveSentRef.current = now;
      invoke("update_mixer_config_live", { config: next }).catch((err) => {
        console.error("Live update error", err);
      });
    } else if (!liveTimerRef.current) {
      liveTimerRef.current = window.setTimeout(() => {
        liveTimerRef.current = null;
        const latest = latestConfigRef.current;
        if (!latest) return;
        lastLiveSentRef.current = performance.now();
        invoke("update_mixer_config_live", { config: latest }).catch((err) => {
          console.error("Live update error", err);
        });
      }, Math.max(1, 16 - elapsed));
    }

    // Debounced disk persistence & Android sync
    if (saveTimerRef.current) {
      window.clearTimeout(saveTimerRef.current);
    }
    saveTimerRef.current = window.setTimeout(async () => {
      saveTimerRef.current = null;
      const latest = latestConfigRef.current ?? next;
      try {
        await invoke("save_mixer_config", { config: latest });
      } catch (err) {
        console.error("Save error", err);
      }
    }, 250);
  }, []);

  const openLyricsWindow = useCallback(async () => {
    let alwaysOnTop = false;
    try {
      alwaysOnTop = window.localStorage.getItem("soundflow_lyrics_always_on_top") === "true";
    } catch {
      // ignore
    }
    try {
      await invoke("open_lyrics_window", { alwaysOnTop });
      setShowLyrics(false);
      setLyricsWindowOpen(true);
    } catch (err) {
      console.error("Failed to open lyrics window", err);
    }
  }, []);

  if (!config) {
    return (
      <div className="h-screen w-screen bg-sf-bg flex items-center justify-center text-xs font-medium tracking-wide text-sf-text-muted">
        Inicializando SoundFlow…
      </div>
    );
  }

  const renderDevices = devices.filter((d) => d.kind === "render");
  const hideThirdPartyDevices = config.hide_third_party_audio_devices ?? true;

  const addInputChannel = () => {
    const idx = config.inputs.length + 1;
    const nextStrip: ChannelStripConfig = {
      id: `in-${Date.now()}`,
      name: `INPUT ${idx}`,
      source: { kind: "None" },
      volume_db: 0,
      muted: false,
      solo: false,
      fx_enabled: true,
      hw_routes: config.hw_outputs[0] ? [config.hw_outputs[0].id] : [],
      bus_routes: [],
      dsp_chain: [],
      active_persona: null,
    };
    commitConfig({ ...config, inputs: [...config.inputs, nextStrip] });
  };

  const submixTarget: SubmixTarget | null = (() => {
    if (!submixTargetId) return null;
    const hw = config.hw_outputs.find((h) => h.id === submixTargetId);
    if (hw) return { id: hw.id, name: hw.name, kind: "hw" };
    const bus = config.buses.find((b) => b.id === submixTargetId);
    if (bus) return { id: bus.id, name: bus.name, kind: "bus" };
    return null;
  })();

  const clearOrphanSidechain = (
    inputs: ChannelStripConfig[],
    removedId: string
  ): ChannelStripConfig[] =>
    inputs.map((ch) => ({
      ...ch,
      dsp_chain: ch.dsp_chain.map((node) => {
        if (
          (node.params.type === "Compressor" || node.params.type === "Gate") &&
          node.params.sidechain_source_id === removedId
        ) {
          return {
            ...node,
            params: { ...node.params, sidechain_source_id: null },
          };
        }
        return node;
      }),
    }));

  const removeLastInput = () => {
    if (config.inputs.length <= 1) return;
    const removed = config.inputs[config.inputs.length - 1];
    commitConfig({
      ...config,
      inputs: clearOrphanSidechain(config.inputs.slice(0, -1), removed.id),
    });
  };

  const addHwOutput = () => {
    const idx = config.hw_outputs.length + 1;
    const nextHw: HwOutputConfig = {
      id: `hw-${Date.now()}`,
      name: `OUT ${idx}`,
      device_id: null,
      device_name: "Select output...",
      volume_db: 0,
      muted: false,
      exclusive_mode: false,
    };
    commitConfig({ ...config, hw_outputs: [...config.hw_outputs, nextHw] });
  };

  const removeLastHw = () => {
    if (config.hw_outputs.length <= 1) return;
    const removed = config.hw_outputs[config.hw_outputs.length - 1];
    if (submixTargetId === removed.id) {
      setSubmixTargetId(null);
    }
    commitConfig({
      ...config,
      hw_outputs: config.hw_outputs.slice(0, -1),
      inputs: config.inputs.map((c) => {
        const nextGains = { ...(c.route_gains ?? {}) };
        delete nextGains[removed.id];
        return {
          ...c,
          hw_routes: c.hw_routes.filter((r) => r !== removed.id),
          route_gains: nextGains,
        };
      }),
    });
  };

  const addBus = () => {
    const idx = config.buses.length + 1;
    const nextBus: BusConfig = {
      id: `bus-${Date.now()}`,
      name: `BUS ${idx}`,
      device_id: null,
      device_name: "Select virtual bus...",
      volume_db: 0,
      muted: false,
      target_lufs: null,
    };
    commitConfig({ ...config, buses: [...config.buses, nextBus] });
  };

  const removeBus = (busId: string) => {
    if (config.buses.length <= 1) return;
    if (submixTargetId === busId) {
      setSubmixTargetId(null);
    }
    commitConfig({
      ...config,
      buses: config.buses.filter((b) => b.id !== busId),
      inputs: config.inputs.map((c) => {
        const nextGains = { ...(c.route_gains ?? {}) };
        delete nextGains[busId];
        return {
          ...c,
          bus_routes: c.bus_routes.filter((r) => r !== busId),
          route_gains: nextGains,
        };
      }),
    });
    if (activeStatsBusId === busId) {
      setActiveStatsBusId(null);
    }
  };

  const removeLastBus = () => {
    if (config.buses.length <= 1) return;
    removeBus(config.buses[config.buses.length - 1].id);
  };

  const dspChannel = config.inputs.find((i) => i.id === dspChannelId) ?? null;
  const statsBus = config.buses.find((b) => b.id === activeStatsBusId) ?? null;
  const activePersonaName =
    (config.user_presets ?? []).find((p) => p.id === config.active_user_preset)
      ?.name ?? null;

  const cloneNodes = (nodes: DspNodeConfig[]): DspNodeConfig[] =>
    nodes.map((n) => ({
      ...n,
      id: crypto.randomUUID ? crypto.randomUUID() : `${n.kind}-${Date.now()}-${Math.random()}`,
      params: JSON.parse(JSON.stringify(n.params)),
    }));

  const handleRouteAppWindows = async (
    app: AudioAppInfo,
    targetDeviceId: string | null
  ) => {
    const updatedApps = await invoke<AudioAppInfo[]>("set_app_audio_output", {
      pid: app.pid > 0 ? app.pid : null,
      processName: app.process_name,
      registryKey: app.registry_key ?? null,
      deviceId: targetDeviceId,
    });
    setApps(updatedApps);
  };

  const handleSetLassoRule = async (
    app: AudioAppInfo,
    channelId: string | null,
    silentSinkId: string | null
  ) => {
    const [updatedCfg, updatedApps] = await invoke<[MixerConfig, AudioAppInfo[]]>(
      "set_lasso_rule",
      {
        processName: app.process_name,
        displayName: app.display_name,
        pid: app.pid > 0 ? app.pid : null,
        registryKey: app.registry_key ?? null,
        channelId,
        silentSinkId,
      }
    );
    setConfig(updatedCfg);
    setApps(updatedApps);
  };

  const handleCreateChannelForApp = async (
    app: AudioAppInfo,
    silentSinkId: string | null
  ) => {
    const [updatedCfg, updatedApps] = await invoke<[MixerConfig, AudioAppInfo[]]>(
      "create_channel_for_app",
      {
        processName: app.process_name,
        displayName: app.display_name,
        pid: app.pid > 0 ? app.pid : null,
        registryKey: app.registry_key ?? null,
        silentSinkId,
      }
    );
    setConfig(updatedCfg);
    setApps(updatedApps);
  };

  const handleSetAppSessionVolume = async (
    processName: string,
    volume?: number,
    muted?: boolean
  ) => {
    setApps((prev) =>
      prev.map((a) =>
        a.process_name.toLowerCase() === processName.toLowerCase()
          ? {
              ...a,
              volume: volume !== undefined ? volume : a.volume,
              muted: muted !== undefined ? muted : a.muted,
            }
          : a
      )
    );
    await invoke("set_app_session_volume", {
      processName,
      volume: volume ?? null,
      muted: muted ?? null,
    });
  };

  const handleUpdateChannelAppMix = (
    channelId: string,
    processName: string,
    entry: AppMixEntry
  ) => {
    const exeKey = processName.toLowerCase();
    commitConfig({
      ...config,
      inputs: config.inputs.map((ch) =>
        ch.id === channelId
          ? {
              ...ch,
              app_mix: {
                ...(ch.app_mix ?? {}),
                [exeKey]: entry,
              },
            }
          : ch
      ),
    });
  };

  const handleBindChannelDevice = (
    channelId: string,
    device: AudioDeviceInfo
  ) => {
    commitConfig({
      ...config,
      inputs: config.inputs.map((ch) =>
        ch.id === channelId
          ? {
              ...ch,
              source: {
                kind: "SystemLoopback",
                device_id: device.id,
                device_name: device.name,
              },
            }
          : ch
      ),
    });
  };

  const washColor = ambient?.subtleTopRgba ?? lastAmbientWashRef.current;

  return (
    <div className="h-screen w-screen bg-sf-bg text-sf-text flex flex-col overflow-hidden relative">
      {/* Subtle, calibrated album-art top wash — keeps OKLCH palette dominant */}
      <div
        aria-hidden="true"
        className="pointer-events-none fixed inset-x-0 top-0 h-[340px] z-0"
        style={{
          background: washColor
            ? `radial-gradient(ellipse 92% 78% at 50% -14%, ${washColor} 0%, transparent 72%)`
            : undefined,
          opacity: ambient ? 1 : 0,
          transition: "opacity 480ms var(--sf-ease-in-out)",
        }}
      />

      <TopBar
        sampleRate={meters.sample_rate}
        latencyMs={meters.engine_latency_ms}
        busLatencyMs={meters.bus_latency_ms ?? meters.engine_latency_ms}
        latencyBreakdown={meters.latency}
        online={meters.online}
        media={media}
        connectedClients={remoteInfo?.connected_clients ?? 0}
        activePersonaName={activePersonaName}
        lyricsOpen={showLyrics || lyricsWindowOpen}
        lyricsWindowOpen={lyricsWindowOpen}
        onMediaAction={async (action) => {
          const next = await invoke<MediaState>("control_media", { action });
          setMedia(next);
        }}
        onToggleLyrics={async () => {
          try {
            const focused = await invoke<boolean>("focus_lyrics_window_if_open");
            if (focused) {
              setLyricsWindowOpen(true);
              return;
            }
          } catch {
            // ignore
          }
          setShowLyrics((v) => !v);
        }}
        onOpenLyricsWindow={openLyricsWindow}
        openAppsCount={apps.filter((a) => a.is_open !== false).length}
        sfxCount={config.sfx_clips?.length ?? 0}
        activeView={activeView}
        interfaceMode={uiSettings.interfaceMode}
        onSelectView={(v) => {
          if (v === "apps") {
            refreshSources();
          }
          setActiveView(v);
        }}
        onOpenAppMixer={() => {
          refreshSources();
          setShowAppMixer(true);
        }}
        onOpenAppRouter={() => {
          refreshSources();
          setAppRouterChannelId(null);
          setShowAppRouter(true);
        }}
        onOpenPersonas={() => setShowPersonas(true)}
        onOpenQr={async () => {
          const rem = await invoke<RemoteInfo>("get_remote_info");
          setRemoteInfo(rem);
          setShowQr(true);
        }}
        onOpenSettings={() => setShowSettings(true)}
      />

      {/* Main View: Full-Height Apps Mixer OR 3-Column Borderless Studio Mixer */}
      <HWheelMain
        className="relative z-10 flex-1 flex min-h-0 overflow-x-auto sf-no-scrollbar px-4 pb-4 pt-2 gap-5"
      >
        {activeView === "apps" ? (
          <AppsMixerView
            channels={config.inputs}
            apps={apps}
            lassoRules={config.lasso_rules ?? []}
            renderDevices={renderDevices}
            hwOutputs={config.hw_outputs}
            buses={config.buses}
            savedSilentSinkId={config.silent_sink_device_id ?? null}
            density={uiSettings.density}
            corners={uiSettings.corners}
            showFaderTicks={uiSettings.showFaderTicks}
            onRefreshApps={refreshSources}
            onSetAppSessionVolume={handleSetAppSessionVolume}
            onUpdateChannelAppMix={handleUpdateChannelAppMix}
            onSetLassoRule={handleSetLassoRule}
            onCreateChannelForApp={handleCreateChannelForApp}
            onOpenWindowsMixer={() => invoke("open_windows_volume_mixer")}
            onBackToMixer={() => setActiveView("mixer")}
          />
        ) : activeView === "sfx" ? (
          <SfxView
            config={config}
            meters={meters}
            corners={uiSettings.corners}
            onConfigSync={syncConfig}
            onUpdateChannel={(updated) =>
              commitConfig({
                ...config,
                inputs: config.inputs.map((x) =>
                  x.id === updated.id ? updated : x
                ),
              })
            }
            onOpenDsp={(channelId) => setDspChannelId(channelId)}
          />
        ) : (
        <>
        {/* INPUTS SECTION */}
        <section className="flex flex-col min-w-fit min-h-0 flex-1">
          <div className="flex flex-wrap items-center justify-between gap-2.5 mb-3 px-0.5">
            <div className="flex items-center gap-2.5 flex-wrap min-w-0">
              <div className="flex items-center gap-2 shrink-0">
                <span className="text-[11px] font-semibold tracking-[0.12em] uppercase text-sf-text-muted">
                  Inputs
                </span>
                <div className="flex items-center gap-1 bg-sf-glass rounded-full px-1 py-0.5 text-[11px] font-mono sf-tabular">
                  <button
                    onClick={removeLastInput}
                    className="w-5 h-5 rounded-full flex items-center justify-center text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-hover transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.92]"
                    title="Remove last input"
                  >
                    <Minus className="w-3 h-3" />
                  </button>
                  <span className="px-1 text-sf-text min-w-[16px] text-center">{config.inputs.length}</span>
                  <button
                    onClick={addInputChannel}
                    className="w-5 h-5 rounded-full flex items-center justify-center text-sf-text-muted hover:text-sf-accent hover:bg-sf-glass-hover transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.92]"
                    title="Add input channel"
                  >
                    <Plus className="w-3 h-3" />
                  </button>
                </div>
              </div>
              {/* Minimalist borderless submix focus pills */}
              <HWheelDiv
                className="flex items-center gap-0.5 bg-sf-glass rounded-full p-0.5 sf-no-scrollbar overflow-x-auto max-w-full"
              >
                <button
                  onClick={() => setSubmixTargetId(null)}
                  className={`px-2.5 py-1 rounded-full text-[10px] font-semibold whitespace-nowrap transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.96] ${
                    submixTarget === null
                      ? "bg-sf-glass-active text-sf-text"
                      : "text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-hover"
                  }`}
                >
                  Mix Geral
                </button>
                {config.hw_outputs.map((hw) => {
                  const active = submixTarget?.id === hw.id;
                  return (
                    <button
                      key={hw.id}
                      onClick={() => setSubmixTargetId(active ? null : hw.id)}
                      className={`px-2.5 py-1 rounded-full text-[10px] font-semibold whitespace-nowrap transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.96] ${
                        active
                          ? "bg-sf-accent text-sf-accent-fg"
                          : "text-sf-text-muted hover:text-sf-accent hover:bg-sf-glass-hover"
                      }`}
                      title={`Ajustar send independente para ${hw.name}`}
                    >
                      {hw.name}
                    </button>
                  );
                })}
                {config.buses.map((bus) => {
                  const active = submixTarget?.id === bus.id;
                  return (
                    <button
                      key={bus.id}
                      onClick={() => setSubmixTargetId(active ? null : bus.id)}
                      className={`px-2.5 py-1 rounded-full text-[10px] font-semibold whitespace-nowrap transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.96] ${
                        active
                          ? "bg-sf-secondary text-sf-secondary-fg"
                          : "text-sf-text-muted hover:text-sf-secondary hover:bg-sf-glass-hover"
                      }`}
                      title={`Ajustar send independente para ${bus.name}`}
                    >
                      {bus.name}
                    </button>
                  );
                })}
              </HWheelDiv>
            </div>
            {uiSettings.interfaceMode === "default" && (
              <button
                onClick={async () => {
                  try {
                    const patched = await invoke<MixerConfig>("auto_patch_all");
                    setConfig(patched);
                    await refreshSources();
                  } catch (err) {
                    console.error("Auto-patch error", err);
                  }
                }}
                className="flex items-center gap-1.5 px-2.5 py-1 rounded-full bg-sf-glass hover:bg-sf-glass-hover text-[10px] font-semibold text-sf-accent shrink-0 transition-[background-color,transform] duration-150 ease-sf-out active:scale-[0.96]"
                title="Auto-patch all inputs, outputs, and buses"
              >
                <Wand2 className="w-3 h-3" />
                <span>Auto-Patch</span>
              </button>
            )}
          </div>

          <HWheelDiv
            className="flex gap-2.5 overflow-x-auto pb-1 flex-1 min-h-0 sf-no-scrollbar"
          >
            {config.inputs.map((ch) => (
              <InputStrip
                key={ch.id}
                channel={ch}
                meter={meters.inputs[ch.id]}
                devices={devices}
                apps={apps}
                hwOutputs={config.hw_outputs}
                buses={config.buses}
                lassoRules={config.lasso_rules ?? []}
                submixTarget={submixTarget}
                density={uiSettings.density}
                corners={uiSettings.corners}
                showFaderTicks={uiSettings.showFaderTicks}
                hideThirdPartyDevices={hideThirdPartyDevices}
                canRemove={config.inputs.length > 1}
                onRefreshSources={refreshSources}
                onUpdate={(updated) =>
                  commitConfig({
                    ...config,
                    inputs: config.inputs.map((x) =>
                      x.id === updated.id ? updated : x
                    ),
                  })
                }
                onRemove={() =>
                  commitConfig({
                    ...config,
                    inputs: clearOrphanSidechain(
                      config.inputs.filter((x) => x.id !== ch.id),
                      ch.id
                    ),
                  })
                }
                onOpenDsp={() => setDspChannelId(ch.id)}
                onOpenAppRouter={() => {
                  refreshSources();
                  setAppRouterChannelId(ch.id);
                  setShowAppRouter(true);
                }}
              />
            ))}
          </HWheelDiv>
        </section>

        {/* Subtle open-air divider */}
        <div className="w-px self-stretch bg-sf-rim my-2 shrink-0" aria-hidden="true" />

        {/* HW OUTPUTS SECTION */}
        <section className="flex flex-col shrink-0 min-h-0">
          <div className="flex items-center justify-between gap-2 mb-3 px-0.5">
            <span className="text-[11px] font-semibold tracking-[0.12em] uppercase text-sf-accent">
              HW Out
            </span>
            <div className="flex items-center gap-1 bg-sf-glass rounded-full px-1 py-0.5 text-[11px] font-mono sf-tabular">
              <button
                onClick={removeLastHw}
                className="w-5 h-5 rounded-full flex items-center justify-center text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-hover transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.92]"
                title="Remove last HW output"
              >
                <Minus className="w-3 h-3" />
              </button>
              <span className="px-1 text-sf-text min-w-[16px] text-center">{config.hw_outputs.length}</span>
              <button
                onClick={addHwOutput}
                className="w-5 h-5 rounded-full flex items-center justify-center text-sf-text-muted hover:text-sf-accent hover:bg-sf-glass-hover transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.92]"
                title="Add HW output (e.g. Speakers / 2nd Headphones)"
              >
                <Plus className="w-3 h-3" />
              </button>
            </div>
          </div>

          <HWheelDiv
            className="flex gap-2.5 overflow-x-auto sf-no-scrollbar flex-1 min-h-0 pb-1"
          >
            {config.hw_outputs.map((hw) => (
              <HwOutputStrip
                key={hw.id}
                hw={hw}
                sourceCount={
                  config.inputs.filter((c) => c.hw_routes.includes(hw.id)).length
                }
                meter={meters.hw_outputs[hw.id]}
                renderDevices={renderDevices}
                density={uiSettings.density}
                corners={uiSettings.corners}
                showFaderTicks={uiSettings.showFaderTicks}
                hideThirdPartyDevices={hideThirdPartyDevices}
                canRemove={config.hw_outputs.length > 1}
                onUpdate={(updated) =>
                  commitConfig({
                    ...config,
                    hw_outputs: config.hw_outputs.map((x) =>
                      x.id === updated.id ? updated : x
                    ),
                  })
                }
                onRemove={() => {
                  if (submixTargetId === hw.id) setSubmixTargetId(null);
                  commitConfig({
                    ...config,
                    hw_outputs: config.hw_outputs.filter((x) => x.id !== hw.id),
                    inputs: config.inputs.map((c) => {
                      const nextGains = { ...(c.route_gains ?? {}) };
                      delete nextGains[hw.id];
                      return {
                        ...c,
                        hw_routes: c.hw_routes.filter((r) => r !== hw.id),
                        route_gains: nextGains,
                      };
                    }),
                  });
                }}
              />
            ))}
          </HWheelDiv>
        </section>

        {/* Subtle open-air divider */}
        <div className="w-px self-stretch bg-sf-rim my-2 shrink-0" aria-hidden="true" />

        {/* BUSES SECTION (Virtual Buses) */}
        <section className="flex flex-col shrink-0 min-h-0">
          <div className="flex items-center justify-between gap-2 mb-3 px-0.5">
            <span className="text-[11px] font-semibold tracking-[0.12em] uppercase text-sf-secondary">
              Buses
            </span>
            <div className="flex items-center gap-1 bg-sf-glass rounded-full px-1 py-0.5 text-[11px] font-mono sf-tabular">
              <button
                onClick={removeLastBus}
                className="w-5 h-5 rounded-full flex items-center justify-center text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-hover transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.92]"
                title="Remove last bus"
              >
                <Minus className="w-3 h-3" />
              </button>
              <span className="px-1 text-sf-text min-w-[16px] text-center">{config.buses.length}</span>
              <button
                onClick={addBus}
                className="w-5 h-5 rounded-full flex items-center justify-center text-sf-text-muted hover:text-sf-secondary hover:bg-sf-glass-hover transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.92]"
                title="Add virtual bus"
              >
                <Plus className="w-3 h-3" />
              </button>
            </div>
          </div>

          <HWheelDiv
            className="flex gap-2.5 overflow-x-auto sf-no-scrollbar flex-1 min-h-0 pb-1"
          >
            {config.buses.map((bus) => (
              <BusStrip
                key={bus.id}
                bus={bus}
                sourceCount={
                  config.inputs.filter((c) => c.bus_routes.includes(bus.id)).length
                }
                meter={meters.buses[bus.id]}
                renderDevices={renderDevices}
                density={uiSettings.density}
                corners={uiSettings.corners}
                showFaderTicks={uiSettings.showFaderTicks}
                hideThirdPartyDevices={hideThirdPartyDevices}
                statsActive={activeStatsBusId === bus.id}
                canRemove={config.buses.length > 1}
                onToggleStats={() =>
                  setActiveStatsBusId((prev) => (prev === bus.id ? null : bus.id))
                }
                onUpdate={(updated) =>
                  commitConfig({
                    ...config,
                    buses: config.buses.map((x) =>
                      x.id === updated.id ? updated : x
                    ),
                  })
                }
                onRemove={() => removeBus(bus.id)}
              />
            ))}
          </HWheelDiv>
        </section>
        </>
        )}
      </HWheelMain>

      {statsBus && (
        <div className="fixed top-16 right-4 z-40">
          <BusStatsPanel
            bus={statsBus}
            stats={meters.bus_stats?.[statsBus.id]}
            routedInputs={config.inputs.filter((c) =>
              c.bus_routes.includes(statsBus.id)
            )}
            inputMeters={meters.inputs}
            onChangeTarget={(target) =>
              commitConfig({
                ...config,
                buses: config.buses.map((b) =>
                  b.id === statsBus.id ? { ...b, target_lufs: target } : b
                ),
              })
            }
            onReset={async () => {
              try {
                await invoke("reset_bus_stats", { busId: statsBus.id });
              } catch (err) {
                console.error("Failed to reset bus stats", err);
              }
            }}
            onClose={() => setActiveStatsBusId(null)}
          />
        </div>
      )}

      {dspChannel && (
        <DspModal
          channel={dspChannel}
          allChannels={config.inputs}
          meter={meters.inputs[dspChannel.id]}
          onUpdate={(updated) =>
            commitConfig({
              ...config,
              inputs: config.inputs.map((x) =>
                x.id === updated.id ? updated : x
              ),
            })
          }
          onCopyToChannel={(targetId, nodes, mode) => {
            const cloned = cloneNodes(nodes);
            commitConfig({
              ...config,
              inputs: config.inputs.map((x) =>
                x.id === targetId
                  ? {
                      ...x,
                      fx_enabled: true,
                      dsp_chain:
                        mode === "replace"
                          ? cloned
                          : [...x.dsp_chain, ...cloned],
                    }
                  : x
              ),
            });
          }}
          onClose={() => setDspChannelId(null)}
        />
      )}

      {showAppMixer && (
        <AppMixerModal
          channels={config.inputs}
          apps={apps}
          lassoRules={config.lasso_rules ?? []}
          renderDevices={renderDevices}
          hwOutputs={config.hw_outputs}
          buses={config.buses}
          savedSilentSinkId={config.silent_sink_device_id ?? null}
          onRefreshApps={refreshSources}
          onSetAppSessionVolume={handleSetAppSessionVolume}
          onUpdateChannelAppMix={handleUpdateChannelAppMix}
          onSetLassoRule={handleSetLassoRule}
          onCreateChannelForApp={handleCreateChannelForApp}
          onOpenWindowsMixer={() => invoke("open_windows_volume_mixer")}
          onClose={() => setShowAppMixer(false)}
        />
      )}

      {showAppRouter && (
        <AppRouterModal
          channels={config.inputs}
          renderDevices={renderDevices}
          hwOutputs={config.hw_outputs}
          buses={config.buses}
          lassoRules={config.lasso_rules ?? []}
          savedSilentSinkId={config.silent_sink_device_id ?? null}
          initialChannelId={appRouterChannelId}
          apps={apps}
          onRefreshApps={refreshSources}
          onRouteAppWindows={handleRouteAppWindows}
          onSetLassoRule={handleSetLassoRule}
          onCreateChannelForApp={handleCreateChannelForApp}
          onChangeSilentSink={(deviceId) =>
            commitConfig({
              ...config,
              silent_sink_device_id: deviceId,
            })
          }
          onBindChannelDevice={handleBindChannelDevice}
          onOpenWindowsMixer={() => invoke("open_windows_volume_mixer")}
          onClose={() => setShowAppRouter(false)}
        />
      )}

      {showPersonas && (
        <PersonaModal
          config={config}
          onSaveNew={(name) => {
            const id = crypto.randomUUID ? crypto.randomUUID() : `preset-${Date.now()}`;
            const snapshot: UserMixerPreset = {
              id,
              name,
              inputs: JSON.parse(JSON.stringify(config.inputs)),
              hw_outputs: JSON.parse(JSON.stringify(config.hw_outputs)),
              buses: JSON.parse(JSON.stringify(config.buses)),
            };
            commitConfig({
              ...config,
              user_presets: [...(config.user_presets ?? []), snapshot],
              active_user_preset: id,
            });
          }}
          onImportPreset={(preset) => {
            commitConfig({
              ...config,
              user_presets: [...(config.user_presets ?? []), preset],
            });
          }}
          onLoad={(presetId) => {
            const found = (config.user_presets ?? []).find((p) => p.id === presetId);
            if (!found) return;
            commitConfig({
              ...config,
              inputs: JSON.parse(JSON.stringify(found.inputs)),
              hw_outputs: JSON.parse(JSON.stringify(found.hw_outputs)),
              buses: JSON.parse(JSON.stringify(found.buses)),
              active_user_preset: found.id,
            });
          }}
          onOverwrite={(presetId) => {
            commitConfig({
              ...config,
              user_presets: (config.user_presets ?? []).map((p) =>
                p.id === presetId
                  ? {
                      ...p,
                      inputs: JSON.parse(JSON.stringify(config.inputs)),
                      hw_outputs: JSON.parse(JSON.stringify(config.hw_outputs)),
                      buses: JSON.parse(JSON.stringify(config.buses)),
                    }
                  : p
              ),
              active_user_preset: presetId,
            });
          }}
          onRename={(presetId, name) => {
            commitConfig({
              ...config,
              user_presets: (config.user_presets ?? []).map((p) =>
                p.id === presetId ? { ...p, name } : p
              ),
            });
          }}
          onDelete={(presetId) => {
            commitConfig({
              ...config,
              user_presets: (config.user_presets ?? []).filter((p) => p.id !== presetId),
              active_user_preset:
                config.active_user_preset === presetId
                  ? null
                  : config.active_user_preset,
            });
          }}
          onClose={() => setShowPersonas(false)}
        />
      )}

      {showQr && remoteInfo && (
        <QrConnectModal
          info={remoteInfo}
          onRegenerateToken={async () => {
            const rem = await invoke<RemoteInfo>("regenerate_remote_token");
            setRemoteInfo(rem);
          }}
          onClose={() => setShowQr(false)}
        />
      )}

      {showLyrics && (
        <LyricsModal
          media={media}
          onMediaAction={async (action) => {
            const next = await invoke<MediaState>("control_media", { action });
            setMedia(next);
          }}
          onSeek={async (positionMs) => {
            const next = await invoke<MediaState>("seek_media", { positionMs });
            setMedia(next);
          }}
          onPopOut={openLyricsWindow}
          onClose={() => setShowLyrics(false)}
        />
      )}

      {showSettings && (
        <SettingsModal
          config={config}
          renderDevices={renderDevices}
          uiSettings={uiSettings}
          onChangeUiSettings={setUiSettings}
          onChangeSilentSink={(deviceId) =>
            commitConfig({
              ...config,
              silent_sink_device_id: deviceId,
            })
          }
          onChangeHideThirdPartyDevices={(hide) =>
            commitConfig({
              ...config,
              hide_third_party_audio_devices: hide,
            })
          }
          onChangeLatencyProfile={(profile: LatencyProfile) =>
            commitConfig({
              ...config,
              latency_profile: profile,
            })
          }
          onChangeTraySettings={(patch) =>
            commitConfig({
              ...config,
              ...patch,
            })
          }
          onChangeHotkeys={(hotkeys: GlobalHotkey[]) =>
            commitConfig({
              ...config,
              hotkeys,
            })
          }
          onChangeUpdateServerUrl={(update_server_url) =>
            commitConfig({
              ...config,
              update_server_url,
            })
          }
          onReopenOnboarding={() => setShowOnboarding(true)}
          onRemoveRule={async (processName) => {
            try {
              const [updatedCfg, updatedApps] = await invoke<[MixerConfig, AudioAppInfo[]]>(
                "set_lasso_rule",
                {
                  processName,
                  displayName: processName,
                  pid: null,
                  registryKey: null,
                  channelId: null,
                  silentSinkId: null,
                }
              );
              setConfig(updatedCfg);
              setApps(updatedApps);
            } catch (err) {
              console.error("Failed to remove rule", err);
            }
          }}
          onAutoPatch={async () => {
            try {
              const patched = await invoke<MixerConfig>("auto_patch_all");
              setConfig(patched);
              await refreshSources();
            } catch (err) {
              console.error("Auto-patch error", err);
            }
          }}
          onOpenWindowsMixer={() => invoke("open_windows_volume_mixer")}
          onClose={() => setShowSettings(false)}
        />
      )}

      {(showOnboarding || config.onboarding_completed === false) && (
        <OnboardingModal
          config={config}
          devices={devices}
          onRefreshDevices={refreshSources}
          onAutoPatch={async () => {
            const patched = await invoke<MixerConfig>("auto_patch_all");
            setConfig(patched);
            await refreshSources();
          }}
          onChangeTraySettings={(patch) =>
            commitConfig({
              ...config,
              ...patch,
            })
          }
          onOpenQr={async () => {
            const rem = await invoke<RemoteInfo>("get_remote_info");
            setRemoteInfo(rem);
            setShowQr(true);
          }}
          onFinish={() => {
            setShowOnboarding(false);
            commitConfig({
              ...config,
              onboarding_completed: true,
            });
          }}
        />
      )}
      <RightClickCat />
    </div>
  );
}
