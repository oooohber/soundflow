import React, { useMemo, useState } from "react";
import {
  AlertCircle,
  ExternalLink,
  Loader2,
  Plus,
  RefreshCw,
  Search,
  Volume2,
  X,
} from "lucide-react";
import {
  AudioAppInfo,
  AudioDeviceInfo,
  BusConfig,
  ChannelStripConfig,
  HwOutputConfig,
  InputSource,
  LassoRule,
} from "../types/mixer";

interface AppRouterModalProps {
  channels: ChannelStripConfig[];
  renderDevices: AudioDeviceInfo[];
  hwOutputs: HwOutputConfig[];
  buses: BusConfig[];
  lassoRules: LassoRule[];
  savedSilentSinkId: string | null;
  initialChannelId?: string | null;
  apps: AudioAppInfo[];
  onRefreshApps: () => void;
  onRouteAppWindows: (app: AudioAppInfo, targetDeviceId: string | null) => Promise<void>;
  onSetLassoRule: (
    app: AudioAppInfo,
    channelId: string | null,
    silentSinkId: string | null
  ) => Promise<void>;
  onCreateChannelForApp?: (
    app: AudioAppInfo,
    silentSinkId: string | null
  ) => Promise<void>;
  onChangeSilentSink: (deviceId: string | null) => void;
  onBindChannelDevice: (channelId: string, device: AudioDeviceInfo) => void;
  onOpenWindowsMixer: () => void;
  onClose: () => void;
}

const LassoIcon: React.FC<{ className?: string }> = ({ className = "w-4 h-4" }) => (
  <svg
    viewBox="0 0 24 24"
    fill="none"
    stroke="currentColor"
    strokeWidth="2.1"
    strokeLinecap="round"
    strokeLinejoin="round"
    className={className}
  >
    <ellipse cx="12" cy="7.5" rx="6.5" ry="2.8" />
    <path d="M8 12c2.5 1.4 5.5 1.4 8 0" />
    <path d="M9.5 16c1.6.9 3.4.9 5 0" />
    <path d="M12 19.5v-1.2" />
  </svg>
);

function normId(id?: string | null): string {
  return (id ?? "").trim().toLowerCase();
}

function appKey(app: AudioAppInfo): string {
  return `${app.process_name.toLowerCase()}|${app.registry_key ?? ""}|${app.pid}`;
}

function isVirtualCableCandidate(name: string): boolean {
  return /(cable|voicemeeter|vb-audio|virtual)/i.test(name) && !/(16\s*ch|patchd)/i.test(name);
}

function getChannelAppSources(
  ch: ChannelStripConfig
): Extract<InputSource, { kind: "AppProcess" }>[] {
  const list: Extract<InputSource, { kind: "AppProcess" }>[] = [];
  if (ch.source.kind === "AppProcess") list.push(ch.source);
  for (const ex of ch.extra_sources ?? []) {
    if (ex.kind === "AppProcess") list.push(ex);
  }
  return list;
}

export const AppRouterModal: React.FC<AppRouterModalProps> = ({
  channels,
  renderDevices,
  hwOutputs,
  buses,
  lassoRules,
  savedSilentSinkId,
  initialChannelId,
  apps,
  onRefreshApps,
  onRouteAppWindows,
  onSetLassoRule,
  onCreateChannelForApp,
  onChangeSilentSink,
  onBindChannelDevice,
  onOpenWindowsMixer,
  onClose,
}) => {
  const defaultTarget =
    initialChannelId && channels.some((c) => c.id === initialChannelId)
      ? initialChannelId
      : channels.find((c) => !c.name.toLowerCase().includes("mic"))?.id ??
        channels[0]?.id ??
        "";

  const [selectedChannelId, setSelectedChannelId] = useState<string>(defaultTarget);
  const [query, setQuery] = useState("");
  const [busyKey, setBusyKey] = useState<string | null>(null);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const activeChannel =
    channels.find((c) => c.id === selectedChannelId) ?? channels[0];

  const isCableMode = activeChannel?.source.kind === "SystemLoopback";
  const targetDeviceId =
    activeChannel?.source.kind === "SystemLoopback"
      ? activeChannel.source.device_id
      : null;
  const targetDeviceName =
    activeChannel?.source.kind === "SystemLoopback"
      ? activeChannel.source.device_name
      : null;

  const reservedOutputIds = useMemo(() => {
    const s = new Set<string>();
    for (const hw of hwOutputs) {
      if (hw.device_id) s.add(normId(hw.device_id));
      for (const ex of hw.extra_devices ?? []) {
        s.add(normId(ex.device_id));
      }
    }
    for (const bus of buses) {
      if (bus.device_id) s.add(normId(bus.device_id));
    }
    for (const ch of channels) {
      if (ch.source.kind === "SystemLoopback") {
        s.add(normId(ch.source.device_id));
      }
    }
    return s;
  }, [hwOutputs, buses, channels]);

  const silentSinkOptions = useMemo(() => {
    return renderDevices
      .filter(
        (d) =>
          !reservedOutputIds.has(normId(d.id)) &&
          !/(16\s*ch|patchd)/i.test(d.name)
      )
      .sort((a, b) => {
        const aDig = /(digital|s\/?pdif|optical)/i.test(a.name) ? 0 : 1;
        const bDig = /(digital|s\/?pdif|optical)/i.test(b.name) ? 0 : 1;
        if (aDig !== bDig) return aDig - bDig;
        const aVirt = isVirtualCableCandidate(a.name) ? 0 : 1;
        const bVirt = isVirtualCableCandidate(b.name) ? 0 : 1;
        if (aVirt !== bVirt) return aVirt - bVirt;
        return a.name.localeCompare(b.name);
      });
  }, [renderDevices, reservedOutputIds]);

  const silentSinkId = useMemo(() => {
    if (savedSilentSinkId === "") return "";
    if (
      savedSilentSinkId &&
      silentSinkOptions.some((d) => normId(d.id) === normId(savedSilentSinkId))
    ) {
      return savedSilentSinkId;
    }
    return silentSinkOptions[0]?.id ?? "";
  }, [savedSilentSinkId, silentSinkOptions]);

  const availableCableDevs = useMemo(() => {
    return renderDevices
      .filter(
        (d) =>
          !reservedOutputIds.has(normId(d.id)) &&
          isVirtualCableCandidate(d.name)
      )
      .sort((a, b) => a.name.localeCompare(b.name));
  }, [renderDevices, reservedOutputIds]);

  const appMatchesDirectChannel = (ch: ChannelStripConfig, app: AudioAppInfo): boolean => {
    const exeLower = app.process_name.toLowerCase();
    if (
      lassoRules.some(
        (r) =>
          r.channel_id === ch.id && r.process_name.toLowerCase() === exeLower
      )
    ) {
      return true;
    }
    return getChannelAppSources(ch).some(
      (s) =>
        (app.pid > 0 && s.pid === app.pid) ||
        s.process_name.toLowerCase() === exeLower
    );
  };

  const countRoutedToChannel = (ch: ChannelStripConfig): number => {
    if (ch.source.kind === "SystemLoopback") {
      const chDev = normId(ch.source.device_id);
      if (!chDev) return 0;
      return apps.filter((a) => normId(a.routed_device_id) === chDev).length;
    }
    const keys = new Set<string>();
    for (const s of getChannelAppSources(ch)) {
      keys.add(s.process_name.toLowerCase());
    }
    for (const r of lassoRules) {
      if (r.channel_id === ch.id) {
        keys.add(r.process_name.toLowerCase());
      }
    }
    return keys.size;
  };

  const findOtherChannelForApp = (app: AudioAppInfo): ChannelStripConfig | null => {
    const rid = normId(app.routed_device_id);
    return (
      channels.find((c) => {
        if (c.id === activeChannel?.id) return false;
        if (c.source.kind === "SystemLoopback") {
          return Boolean(rid) && normId(c.source.device_id) === rid;
        }
        return appMatchesDirectChannel(c, app);
      }) ?? null
    );
  };

  const filteredApps = useMemo(() => {
    const q = query.trim().toLowerCase();
    return apps.filter(
      (a) =>
        !q ||
        a.display_name.toLowerCase().includes(q) ||
        a.process_name.toLowerCase().includes(q)
    );
  }, [apps, query]);

  const openApps = useMemo(
    () => filteredApps.filter((a) => a.is_open !== false),
    [filteredApps]
  );
  const closedApps = useMemo(
    () => filteredApps.filter((a) => a.is_open === false),
    [filteredApps]
  );

  const handleToggleApp = async (app: AudioAppInfo) => {
    if (!activeChannel) return;
    const key = appKey(app);
    setErrorMsg(null);
    setBusyKey(key);
    try {
      if (isCableMode && targetDeviceId) {
        const isHere = normId(app.routed_device_id) === normId(targetDeviceId);
        await onRouteAppWindows(app, isHere ? null : targetDeviceId);
      } else {
        const isHereDirect = appMatchesDirectChannel(activeChannel, app);
        await onSetLassoRule(
          app,
          isHereDirect ? null : activeChannel.id,
          silentSinkId || null
        );
      }
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : String(err));
    } finally {
      setBusyKey(null);
    }
  };

  const handleCreateSoloChannel = async (app: AudioAppInfo) => {
    if (!onCreateChannelForApp) return;
    const key = appKey(app);
    setErrorMsg(null);
    setBusyKey(key);
    try {
      await onCreateChannelForApp(app, silentSinkId || null);
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : String(err));
    } finally {
      setBusyKey(null);
    }
  };

  const renderAppRow = (app: AudioAppInfo) => {
    const key = appKey(app);
    const isOpen = app.is_open !== false;
    const isHere = isCableMode
      ? Boolean(targetDeviceId) &&
        normId(app.routed_device_id) === normId(targetDeviceId)
      : Boolean(activeChannel) && appMatchesDirectChannel(activeChannel, app);
    const otherCh = !isHere ? findOtherChannelForApp(app) : null;
    const isBusy = busyKey === key;
    const canToggle = isCableMode ? Boolean(targetDeviceId) : Boolean(activeChannel);

    let statusText = isOpen ? "System default" : "Not playing right now";
    let statusClass = "text-sf-text-muted";
    if (isHere) {
      if (!isOpen) {
        statusText = "Saved here · auto-connects on launch";
      } else if (app.is_playing) {
        statusText = "Here, and playing";
      } else {
        statusText = isCableMode ? "Here" : "Here · auto-rebind active";
      }
      statusClass = "text-sf-secondary";
    } else if (otherCh) {
      statusText = app.is_playing
        ? `On ${otherCh.name}, and playing`
        : `On ${otherCh.name}`;
      statusClass = "text-sf-warn";
    } else if (app.routed_device_name) {
      statusText = app.is_playing
        ? `${app.routed_device_name} · playing`
        : app.routed_device_name;
      statusClass = "text-sf-text-muted";
    } else if (app.is_playing) {
      statusText = "System default · playing";
      statusClass = "text-sf-accent";
    }

    return (
      <div
        key={key}
        className={`px-3.5 py-2.5 rounded-xl flex items-center justify-between gap-3 transition duration-150 ease-sf-out ${
          isHere
            ? "bg-sf-secondary/12 ring-1 ring-sf-secondary/40"
            : isOpen
              ? "bg-sf-glass hover:bg-sf-glass-hover"
              : "bg-white/[0.02] hover:bg-sf-glass opacity-85"
        }`}
      >
        <div className="flex items-center gap-3 min-w-0">
          <div
            className={`w-9 h-9 rounded-lg flex items-center justify-center shrink-0 ${
              isHere
                ? "bg-sf-secondary/18 text-sf-secondary"
                : app.is_playing
                  ? "bg-sf-accent/15 text-sf-accent"
                  : "bg-sf-glass-active text-sf-text-muted"
            }`}
          >
            <Volume2 className="w-4 h-4" />
          </div>
          <div className="min-w-0">
            <div className="flex items-center gap-2">
              <span className="text-[13px] font-semibold text-sf-text truncate">
                {app.display_name}
              </span>
              <span className="text-[10px] font-mono text-sf-text-dim truncate hidden sm:inline">
                {app.process_name}
              </span>
            </div>
            <div className={`text-[11px] mt-0.5 truncate ${statusClass}`}>
              {statusText}
            </div>
          </div>
        </div>

        <div className="flex items-center gap-1.5 shrink-0">
          {onCreateChannelForApp && (
            <button
              onClick={() => handleCreateSoloChannel(app)}
              disabled={isBusy}
              title={`Criar canal individual para ${app.display_name}`}
              className="w-9 h-9 rounded-lg bg-sf-glass hover:bg-sf-accent/15 active:scale-[0.95] text-sf-accent flex items-center justify-center shrink-0 transition duration-150 ease-sf-out disabled:opacity-50"
            >
              <Plus className="w-4 h-4" />
            </button>
          )}
          <button
            onClick={() => handleToggleApp(app)}
            disabled={!canToggle || isBusy}
            title={
              !canToggle
                ? "Bind a virtual cable to this channel first"
                : isHere
                  ? "Remove rule and restore Windows System Default output"
                  : isCableMode
                    ? `Route ${app.display_name} to ${targetDeviceName} in Windows Volume Mixer`
                    : isOpen
                      ? `Route ${app.display_name} onto ${activeChannel?.name} (auto-rebinds on launch)`
                      : `Pre-route ${app.display_name} onto ${activeChannel?.name} (auto-connects on launch)`
            }
            className={`w-9 h-9 rounded-lg flex items-center justify-center shrink-0 transition duration-150 ease-sf-out active:scale-[0.95] ${
              isHere
                ? "bg-sf-secondary text-sf-secondary-fg hover:opacity-90 shadow-[0_0_12px_rgb(var(--sf-secondary-rgb)/0.28)]"
                : !canToggle
                  ? "bg-sf-glass text-sf-text-dim/50 cursor-not-allowed"
                  : "bg-sf-glass hover:bg-sf-glass-active text-sf-text-muted hover:text-sf-secondary"
            }`}
          >
            {isBusy ? (
              <Loader2 className="w-4 h-4 animate-spin" />
            ) : (
              <LassoIcon className="w-4 h-4" />
            )}
          </button>
        </div>
      </div>
    );
  };

  return (
    <div className="fixed inset-0 bg-black/65 backdrop-blur-md z-50 flex items-center justify-center p-4">
      <div className="w-full max-w-xl sf-fluid-panel rounded-2xl overflow-hidden flex flex-col max-h-[86vh]">
        {/* Header */}
        <div className="px-5 py-3.5 border-b border-white/[0.06] flex items-center justify-between">
          <div className="flex items-center gap-2 text-sf-text">
            <LassoIcon className="w-4 h-4 text-sf-secondary" />
            <span className="text-sm font-bold tracking-tight">SoundFlow</span>
            <span className="text-sf-text-dim">·</span>
            <span className="text-sm text-sf-text-muted">Routing</span>
          </div>
          <button
            onClick={onClose}
            className="text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-hover p-1.5 rounded-lg transition duration-150 ease-sf-out active:scale-[0.97]"
            title="Close"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        {/* Target Input Channel Selector */}
        <div className="px-5 pt-4 pb-3 border-b border-white/[0.06] space-y-3">
          <div className="flex items-start justify-between gap-3">
            <div>
              <div className="text-[10px] font-mono tracking-widest text-sf-text-muted uppercase">
                Route Apps Onto
              </div>
              <div className="flex items-baseline gap-2.5 mt-0.5">
                <span className="text-lg font-bold text-sf-text">
                  {activeChannel?.name ?? "—"}
                </span>
                <span className="text-xs text-sf-accent font-mono truncate">
                  {isCableMode
                    ? targetDeviceName
                    : "Direct Capture + Auto-Rebind"}
                </span>
              </div>
            </div>

            {!isCableMode && (
              <div className="shrink-0 max-w-[220px]">
                <div className="text-[9px] font-mono tracking-wider text-sf-text-dim uppercase mb-1">
                  Silent Sink (No Echo)
                </div>
                <select
                  value={silentSinkId}
                  onChange={(e) => onChangeSilentSink(e.target.value)}
                  className="w-full bg-sf-input/85 text-[10px] font-mono text-sf-text rounded-lg px-2 py-1 focus:outline-none focus:ring-1 focus:ring-sf-secondary/50 transition duration-150 ease-sf-out"
                >
                  {silentSinkOptions.map((d) => (
                    <option key={d.id} value={d.id}>
                      {d.name}
                    </option>
                  ))}
                  <option value="">None (keep Windows default)</option>
                </select>
              </div>
            )}
          </div>

          <div className="flex flex-wrap gap-1.5">
            {channels.map((ch) => {
              const count = countRoutedToChannel(ch);
              const isSel = ch.id === activeChannel?.id;
              return (
                <button
                  key={ch.id}
                  onClick={() => {
                    setSelectedChannelId(ch.id);
                    setErrorMsg(null);
                  }}
                  className={`px-2.5 py-1 rounded-lg text-[10px] font-mono transition duration-150 ease-sf-out active:scale-[0.97] flex items-center gap-1.5 ${
                    isSel
                      ? "bg-sf-secondary text-sf-secondary-fg font-bold"
                      : "bg-sf-glass text-sf-text-muted hover:bg-sf-glass-hover hover:text-sf-text"
                  }`}
                >
                  <span>{ch.name}</span>
                  {count > 0 && (
                    <span
                      className={`px-1.5 rounded-full text-[9px] font-bold sf-tabular ${
                        isSel
                          ? "bg-black/20 text-sf-secondary-fg"
                          : "bg-sf-secondary/15 text-sf-secondary"
                      }`}
                    >
                      {count}
                    </span>
                  )}
                </button>
              );
            })}
          </div>

          {activeChannel && !isCableMode && availableCableDevs.length > 0 && (
            <div className="flex items-center justify-between gap-2 px-3 py-2 rounded-xl bg-sf-glass">
              <span className="text-[10px] text-sf-text-muted">
                Optional: switch <strong className="text-sf-text">{activeChannel.name}</strong> to dedicated virtual cable
              </span>
              <select
                value=""
                onChange={(e) => {
                  const dev = availableCableDevs.find((d) => d.id === e.target.value);
                  if (dev) {
                    onBindChannelDevice(activeChannel.id, dev);
                    setErrorMsg(null);
                  }
                }}
                className="bg-sf-input/85 text-[10px] font-mono text-sf-text rounded-lg px-2 py-0.5 focus:outline-none focus:ring-1 focus:ring-sf-secondary/50 transition duration-150 ease-sf-out"
              >
                <option value="">Bind cable...</option>
                {availableCableDevs.map((d) => (
                  <option key={d.id} value={d.id}>
                    {d.name}
                  </option>
                ))}
              </select>
            </div>
          )}

          {errorMsg && (
            <div className="px-3 py-2 rounded-xl bg-sf-danger/12 ring-1 ring-sf-danger/30 text-[11px] text-sf-danger flex items-center gap-2">
              <AlertCircle className="w-3.5 h-3.5 shrink-0" />
              <span>{errorMsg}</span>
            </div>
          )}

          <div className="flex items-center gap-2">
            <div className="relative flex-1">
              <Search className="w-3.5 h-3.5 text-sf-text-dim absolute left-3 top-1/2 -translate-y-1/2 pointer-events-none" />
              <input
                value={query}
                onChange={(e) => setQuery(e.target.value)}
                placeholder="Search apps (Chrome, DaVinci, Discord, CS2, VALORANT)..."
                className="w-full bg-sf-input/85 rounded-lg pl-8 pr-3 py-1.5 text-xs text-sf-text placeholder:text-sf-text-dim focus:outline-none focus:ring-1 focus:ring-sf-secondary/50 transition duration-150 ease-sf-out"
              />
            </div>
            <button
              onClick={onRefreshApps}
              className="flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-sf-glass hover:bg-sf-glass-hover active:scale-[0.97] text-[11px] font-mono text-sf-text transition duration-150 ease-sf-out"
            >
              <RefreshCw className="w-3.5 h-3.5 text-sf-accent" />
              <span>Scan</span>
            </button>
          </div>
        </div>

        {/* App List */}
        <div className="p-4 overflow-y-auto sf-no-scrollbar space-y-4 flex-1">
          {filteredApps.length === 0 && (
            <div className="text-center text-xs text-sf-text-dim py-10">
              No Windows audio apps found. Play audio in an app and click Scan.
            </div>
          )}

          {openApps.length > 0 && (
            <div className="space-y-2">
              <div className="text-[11px] font-medium text-sf-text-muted px-0.5">
                Open right now
              </div>
              {openApps.map(renderAppRow)}
            </div>
          )}

          {closedApps.length > 0 && (
            <div className="space-y-2">
              <div className="text-[11px] font-medium text-sf-text-muted px-0.5">
                Not open
              </div>
              {closedApps.map(renderAppRow)}
            </div>
          )}
        </div>

        {/* Footer */}
        <div className="px-5 py-3 bg-white/[0.02] border-t border-white/[0.06] flex items-center justify-between gap-3 text-[11px] text-sf-text-muted">
          <span>
            {isCableMode
              ? "App routing is a Windows setting. It keeps working when SoundFlow is closed."
              : "Auto-rebinds apps by name on launch & restores Windows default output when SoundFlow closes."}
          </span>
          <button
            onClick={onOpenWindowsMixer}
            className="shrink-0 flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-sf-glass hover:bg-sf-glass-hover active:scale-[0.97] text-[10px] font-mono text-sf-accent transition duration-150 ease-sf-out"
          >
            <ExternalLink className="w-3 h-3" />
            <span>Windows Mixer</span>
          </button>
        </div>
      </div>
    </div>
  );
};
