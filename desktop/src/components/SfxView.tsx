import React, { useEffect, useMemo, useRef, useState } from "react";
import { invoke } from "@tauri-apps/api/core";
import {
  AudioLines,
  Check,
  Copy,
  Loader2,
  Pencil,
  Plus,
  Search,
  SlidersHorizontal,
  Square,
  Trash2,
  UploadCloud,
  Volume2,
  VolumeX,
  X,
} from "lucide-react";
import {
  ChannelMeter,
  ChannelStripConfig,
  CornerStyle,
  MeterFrame,
  MixerConfig,
  SfxClip,
} from "../types/mixer";
import { formatDb } from "../utils/dspMath";

interface SfxViewProps {
  config: MixerConfig;
  meters: MeterFrame;
  corners?: CornerStyle;
  onConfigSync: (updated: MixerConfig) => void;
  onUpdateChannel: (updated: ChannelStripConfig) => void;
  onOpenDsp: (channelId: string) => void;
}

const ALLOWED_EXTENSIONS = new Set(["mp3", "wav", "ogg", "flac", "m4a", "aac"]);
const MAX_FILE_BYTES = 25 * 1024 * 1024;
const BASE64_CHUNK_BYTES = 32 * 1024;

type ColorKey = "mint" | "cyan" | "purple" | "amber" | "danger";

interface ColorTheme {
  id: ColorKey;
  label: string;
  rgbVar: string;
  dotCls: string;
  barCls: string;
  textCls: string;
  softBgCls: string;
  swatchActiveCls: string;
}

const COLOR_OPTIONS: ColorTheme[] = [
  {
    id: "mint",
    label: "Mint",
    rgbVar: "--sf-accent-rgb",
    dotCls: "bg-sf-accent",
    barCls: "bg-sf-accent",
    textCls: "text-sf-accent",
    softBgCls: "bg-sf-accent/15",
    swatchActiveCls: "ring-2 ring-sf-accent ring-offset-2 ring-offset-sf-panel",
  },
  {
    id: "cyan",
    label: "Ciano",
    rgbVar: "--sf-secondary-rgb",
    dotCls: "bg-sf-secondary",
    barCls: "bg-sf-secondary",
    textCls: "text-sf-secondary",
    softBgCls: "bg-sf-secondary/15",
    swatchActiveCls: "ring-2 ring-sf-secondary ring-offset-2 ring-offset-sf-panel",
  },
  {
    id: "purple",
    label: "Roxo",
    rgbVar: "--sf-tertiary-rgb",
    dotCls: "bg-sf-tertiary",
    barCls: "bg-sf-tertiary",
    textCls: "text-sf-tertiary",
    softBgCls: "bg-sf-tertiary/15",
    swatchActiveCls: "ring-2 ring-sf-tertiary ring-offset-2 ring-offset-sf-panel",
  },
  {
    id: "amber",
    label: "Âmbar",
    rgbVar: "--sf-warn-rgb",
    dotCls: "bg-sf-warn",
    barCls: "bg-sf-warn",
    textCls: "text-sf-warn",
    softBgCls: "bg-sf-warn/15",
    swatchActiveCls: "ring-2 ring-sf-warn ring-offset-2 ring-offset-sf-panel",
  },
  {
    id: "danger",
    label: "Vermelho",
    rgbVar: "--sf-danger-rgb",
    dotCls: "bg-sf-danger",
    barCls: "bg-sf-danger",
    textCls: "text-sf-danger",
    softBgCls: "bg-sf-danger/15",
    swatchActiveCls: "ring-2 ring-sf-danger ring-offset-2 ring-offset-sf-panel",
  },
];

function resolveColorTheme(colorKey?: string | null): ColorTheme {
  const found = COLOR_OPTIONS.find((c) => c.id === colorKey);
  return found ?? COLOR_OPTIONS[0];
}

function arrayBufferToBase64Chunked(buffer: ArrayBuffer): string {
  const bytes = new Uint8Array(buffer);
  const parts: string[] = [];
  for (let offset = 0; offset < bytes.length; offset += BASE64_CHUNK_BYTES) {
    const slice = bytes.subarray(offset, offset + BASE64_CHUNK_BYTES);
    let chunk = "";
    for (let i = 0; i < slice.length; i += 1) {
      chunk += String.fromCharCode(slice[i]);
    }
    parts.push(chunk);
  }
  return btoa(parts.join(""));
}

function getFileExtension(fileName: string): string {
  const dot = fileName.lastIndexOf(".");
  if (dot < 0 || dot === fileName.length - 1) return "";
  return fileName.slice(dot + 1).toLowerCase();
}

function cleanClipName(fileName: string): string {
  const dot = fileName.lastIndexOf(".");
  const base = dot > 0 ? fileName.slice(0, dot) : fileName;
  const cleaned = base.replace(/[_-]+/g, " ").trim();
  return cleaned || fileName;
}

function formatDurationMs(durationMs: number): string {
  if (!Number.isFinite(durationMs) || durationMs <= 0) return "0:00.0";
  const totalSec = durationMs / 1000;
  const mins = Math.floor(totalSec / 60);
  const secs = Math.floor(totalSec % 60);
  const tenths = Math.floor((totalSec - Math.floor(totalSec)) * 10);
  return `${mins}:${secs.toString().padStart(2, "0")}.${tenths}`;
}

function dbToMeterScale(db: number): number {
  if (!Number.isFinite(db) || db <= -60) return 0;
  return Math.max(0, Math.min(1, (db + 60) / 60));
}

function findSfxChannel(inputs: ChannelStripConfig[]): ChannelStripConfig | null {
  return (
    inputs.find(
      (ch) =>
        ch.source.kind === "Soundboard" ||
        (ch.extra_sources ?? []).some((s) => s.kind === "Soundboard")
    ) ?? null
  );
}

export const SfxView: React.FC<SfxViewProps> = ({
  config,
  meters,
  corners = "rounded",
  onConfigSync,
  onUpdateChannel,
  onOpenDsp,
}) => {
  const clips = config.sfx_clips ?? [];
  const sfxChannel = useMemo(() => findSfxChannel(config.inputs), [config.inputs]);
  const sfxMeter: ChannelMeter | undefined = sfxChannel
    ? meters.inputs[sfxChannel.id]
    : undefined;

  const [query, setQuery] = useState("");
  const [isDraggingOver, setIsDraggingOver] = useState(false);
  const [uploadingCount, setUploadingCount] = useState(0);
  const [ensuringChannel, setEnsuringChannel] = useState(false);
  const [stoppingAll, setStoppingAll] = useState(false);
  const [deletingId, setDeletingId] = useState<string | null>(null);
  const [pulsingIds, setPulsingIds] = useState<Record<string, number>>({});
  const [copiedId, setCopiedId] = useState<string | null>(null);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [statusMsg, setStatusMsg] = useState<string | null>(null);

  const [editingClip, setEditingClip] = useState<SfxClip | null>(null);
  const [editName, setEditName] = useState("");
  const [editVolumeDb, setEditVolumeDb] = useState(0);
  const [editColorKey, setEditColorKey] = useState<ColorKey>("mint");
  const [savingEdit, setSavingEdit] = useState(false);
  const [editError, setEditError] = useState<string | null>(null);

  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const dragDepthRef = useRef(0);
  const pulseTimersRef = useRef<Record<string, number>>({});
  const copyTimerRef = useRef<number | null>(null);
  const statusTimerRef = useRef<number | null>(null);

  useEffect(() => {
    const pulseTimers = pulseTimersRef.current;
    return () => {
      Object.values(pulseTimers).forEach((id) => window.clearTimeout(id));
      if (copyTimerRef.current) window.clearTimeout(copyTimerRef.current);
      if (statusTimerRef.current) window.clearTimeout(statusTimerRef.current);
    };
  }, []);

  useEffect(() => {
    if (!editingClip) return;
    const onKeyDown = (ev: KeyboardEvent) => {
      if (ev.key === "Escape") {
        setEditingClip(null);
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [editingClip]);

  const showTransientStatus = (msg: string) => {
    setStatusMsg(msg);
    if (statusTimerRef.current) window.clearTimeout(statusTimerRef.current);
    statusTimerRef.current = window.setTimeout(() => {
      statusTimerRef.current = null;
      setStatusMsg(null);
    }, 2400);
  };

  const filteredClips = useMemo(() => {
    const q = query.trim().toLowerCase();
    if (!q) return clips;
    return clips.filter(
      (c) =>
        c.name.toLowerCase().includes(q) || c.id.toLowerCase().includes(q)
    );
  }, [clips, query]);

  const handleUploadFiles = async (fileList: FileList | File[]) => {
    const files = Array.from(fileList);
    if (files.length === 0) return;

    const validFiles: File[] = [];
    const rejected: string[] = [];

    for (const file of files) {
      const ext = getFileExtension(file.name);
      if (!ALLOWED_EXTENSIONS.has(ext)) {
        rejected.push(`${file.name} (formato não suportado)`);
        continue;
      }
      if (file.size > MAX_FILE_BYTES) {
        const mb = (file.size / (1024 * 1024)).toFixed(1);
        rejected.push(`${file.name} (${mb} MB > máx. 25 MB)`);
        continue;
      }
      validFiles.push(file);
    }

    if (rejected.length > 0) {
      setErrorMsg(
        `Arquivo(s) ignorado(s): ${rejected.join(", ")}. Formatos aceitos: MP3, WAV, OGG, FLAC, M4A, AAC.`
      );
    } else {
      setErrorMsg(null);
    }

    if (validFiles.length === 0) return;

    setUploadingCount(validFiles.length);
    let added = 0;

    for (let i = 0; i < validFiles.length; i += 1) {
      const file = validFiles[i];
      try {
        const buf = await file.arrayBuffer();
        const dataB64 = arrayBufferToBase64Chunked(buf);
        const colorKey = COLOR_OPTIONS[(clips.length + i) % COLOR_OPTIONS.length].id;
        const updated = await invoke<MixerConfig>("add_sfx_clip", {
          name: cleanClipName(file.name),
          fileName: file.name,
          dataB64,
          sourcePath: null,
          volumeDb: 0,
          colorKey,
        });
        onConfigSync(updated);
        added += 1;
      } catch (err) {
        setErrorMsg(`Falha ao adicionar "${file.name}": ${String(err)}`);
      } finally {
        setUploadingCount((prev) => Math.max(0, prev - 1));
      }
    }

    if (added > 0) {
      showTransientStatus(
        added === 1 ? "Áudio adicionado ao Soundboard" : `${added} áudios adicionados`
      );
    }
  };

  const handleFileInputChange = (e: React.ChangeEvent<HTMLInputElement>) => {
    if (e.target.files && e.target.files.length > 0) {
      void handleUploadFiles(e.target.files);
    }
    e.target.value = "";
  };

  const handleDragEnter = (e: React.DragEvent<HTMLElement>) => {
    if (!e.dataTransfer.types.includes("Files")) return;
    e.preventDefault();
    dragDepthRef.current += 1;
    setIsDraggingOver(true);
  };

  const handleDragOver = (e: React.DragEvent<HTMLElement>) => {
    if (!e.dataTransfer.types.includes("Files")) return;
    e.preventDefault();
    e.dataTransfer.dropEffect = "copy";
  };

  const handleDragLeave = (e: React.DragEvent<HTMLElement>) => {
    if (!e.dataTransfer.types.includes("Files")) return;
    e.preventDefault();
    dragDepthRef.current = Math.max(0, dragDepthRef.current - 1);
    if (dragDepthRef.current === 0) {
      setIsDraggingOver(false);
    }
  };

  const handleDrop = (e: React.DragEvent<HTMLElement>) => {
    e.preventDefault();
    dragDepthRef.current = 0;
    setIsDraggingOver(false);
    if (e.dataTransfer.files && e.dataTransfer.files.length > 0) {
      void handleUploadFiles(e.dataTransfer.files);
    }
  };

  const handleTriggerClip = async (clip: SfxClip) => {
    const token = Date.now();
    setPulsingIds((prev) => ({ ...prev, [clip.id]: token }));
    if (pulseTimersRef.current[clip.id]) {
      window.clearTimeout(pulseTimersRef.current[clip.id]);
    }
    pulseTimersRef.current[clip.id] = window.setTimeout(() => {
      delete pulseTimersRef.current[clip.id];
      setPulsingIds((prev) => {
        if (prev[clip.id] !== token) return prev;
        const next = { ...prev };
        delete next[clip.id];
        return next;
      });
    }, 240);

    try {
      setErrorMsg(null);
      await invoke("trigger_sfx_clip", { clipId: clip.id });
    } catch (err) {
      setErrorMsg(`Falha ao tocar "${clip.name}": ${String(err)}`);
    }
  };

  const handleCopyId = async (e: React.MouseEvent, clipId: string) => {
    e.stopPropagation();
    try {
      await navigator.clipboard.writeText(clipId);
      setCopiedId(clipId);
      if (copyTimerRef.current) window.clearTimeout(copyTimerRef.current);
      copyTimerRef.current = window.setTimeout(() => {
        copyTimerRef.current = null;
        setCopiedId(null);
      }, 1400);
    } catch {
      setErrorMsg("Não foi possível copiar o ID para a área de transferência.");
    }
  };

  const handleStopAll = async () => {
    setStoppingAll(true);
    try {
      setErrorMsg(null);
      await invoke("stop_all_sfx");
      showTransientStatus("Todos os áudios foram interrompidos");
    } catch (err) {
      setErrorMsg(`Falha ao parar áudios: ${String(err)}`);
    } finally {
      setStoppingAll(false);
    }
  };

  const handleEnsureSfxChannel = async () => {
    setEnsuringChannel(true);
    try {
      setErrorMsg(null);
      const updated = await invoke<MixerConfig>("ensure_sfx_input_channel");
      onConfigSync(updated);
      showTransientStatus("Canal SFX criado no Mixer");
    } catch (err) {
      setErrorMsg(`Falha ao criar canal SFX: ${String(err)}`);
    } finally {
      setEnsuringChannel(false);
    }
  };

  const handleDeleteClip = async (e: React.MouseEvent, clip: SfxClip) => {
    e.stopPropagation();
    setDeletingId(clip.id);
    try {
      setErrorMsg(null);
      const updated = await invoke<MixerConfig>("remove_sfx_clip", {
        clipId: clip.id,
      });
      onConfigSync(updated);
      if (editingClip?.id === clip.id) {
        setEditingClip(null);
      }
    } catch (err) {
      setErrorMsg(`Falha ao remover "${clip.name}": ${String(err)}`);
    } finally {
      setDeletingId(null);
    }
  };

  const openEditModal = (e: React.MouseEvent, clip: SfxClip) => {
    e.stopPropagation();
    setEditingClip(clip);
    setEditName(clip.name);
    setEditVolumeDb(clip.volume_db);
    setEditColorKey(resolveColorTheme(clip.color_key).id);
    setEditError(null);
  };

  const handleSaveEdit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!editingClip) return;
    const trimmed = editName.trim();
    if (!trimmed) {
      setEditError("Informe um nome para o clipe.");
      return;
    }
    setSavingEdit(true);
    setEditError(null);
    try {
      const updated = await invoke<MixerConfig>("update_sfx_clip", {
        clipId: editingClip.id,
        name: trimmed,
        volumeDb: Number(editVolumeDb.toFixed(1)),
        colorKey: editColorKey,
      });
      onConfigSync(updated);
      setEditingClip(null);
      showTransientStatus("Clipe atualizado");
    } catch (err) {
      setEditError(String(err));
    } finally {
      setSavingEdit(false);
    }
  };

  const cardRound =
    corners === "pill"
      ? "rounded-3xl"
      : corners === "sharp"
        ? "rounded-lg"
        : "rounded-2xl";
  const btnRound =
    corners === "pill"
      ? "rounded-full"
      : corners === "sharp"
        ? "rounded"
        : "rounded-xl";

  const peakL = sfxMeter?.peak_l_db ?? -60;
  const peakR = sfxMeter?.peak_r_db ?? -60;
  const meterScaleL = dbToMeterScale(peakL);
  const meterScaleR = dbToMeterScale(peakR);
  const meterBarColor = (db: number) =>
    db >= -2 ? "bg-sf-danger" : db >= -9 ? "bg-sf-warn" : "bg-sf-accent";

  return (
    <section
      className="flex flex-col flex-1 min-w-0 min-h-0 relative"
      onDragEnter={handleDragEnter}
      onDragOver={handleDragOver}
      onDragLeave={handleDragLeave}
      onDrop={handleDrop}
    >
      <input
        ref={fileInputRef}
        type="file"
        multiple
        accept=".mp3,.wav,.ogg,.flac,.m4a,.aac"
        onChange={handleFileInputChange}
        className="hidden"
        aria-hidden="true"
      />

      {/* Top Header Row */}
      <div className="flex flex-wrap items-center justify-between gap-3 mb-3 px-0.5 shrink-0">
        <div className="flex items-center gap-2.5 min-w-0">
          <div className="w-8 h-8 rounded-xl bg-sf-accent/15 flex items-center justify-center shrink-0">
            <AudioLines className="w-4 h-4 text-sf-accent" />
          </div>
          <h1 className="text-[14px] font-semibold tracking-tight text-sf-text whitespace-nowrap">
            Soundboard / SFX
          </h1>
          <span className="px-2 py-0.5 rounded-full bg-sf-glass text-[10px] font-mono sf-tabular font-semibold text-sf-text-muted">
            {clips.length}
          </span>
          {statusMsg && (
            <span className="hidden sm:inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full bg-sf-ok/15 text-sf-ok text-[10px] font-medium">
              <Check className="w-3 h-3" />
              {statusMsg}
            </span>
          )}
        </div>

        <div className="flex items-center gap-2 shrink-0">
          <button
            type="button"
            disabled={uploadingCount > 0}
            onClick={() => fileInputRef.current?.click()}
            className="flex items-center gap-1.5 px-3.5 py-1.5 rounded-full bg-sf-accent text-sf-accent-fg text-[11px] font-semibold whitespace-nowrap shadow-[0_2px_14px_rgb(var(--sf-accent-rgb)/0.25)] hover:opacity-95 transition-[opacity,transform] duration-150 ease-sf-out active:scale-[0.97] disabled:opacity-60"
          >
            {uploadingCount > 0 ? (
              <Loader2 className="w-3.5 h-3.5 animate-spin" />
            ) : (
              <Plus className="w-3.5 h-3.5" />
            )}
            <span>
              {uploadingCount > 0
                ? `Enviando (${uploadingCount})…`
                : "Adicionar áudio"}
            </span>
          </button>

          <button
            type="button"
            disabled={stoppingAll}
            onClick={handleStopAll}
            className="flex items-center gap-1.5 px-3 py-1.5 rounded-full bg-sf-glass hover:bg-sf-danger/20 text-sf-text-muted hover:text-sf-danger text-[11px] font-semibold whitespace-nowrap transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.97] disabled:opacity-50"
            title="Interromper todos os efeitos em reprodução"
          >
            <Square className="w-3 h-3 fill-current" />
            <span>Parar todos</span>
          </button>
        </div>
      </div>

      {/* Live SFX Input Channel Mini-Strip */}
      <div
        className={`flex flex-wrap items-center justify-between gap-3 px-3.5 py-2.5 mb-3 bg-sf-glass ${cardRound} shrink-0`}
      >
        {sfxChannel ? (
          <div className="flex flex-wrap items-center gap-3 flex-1 min-w-0">
            <div className="flex items-center gap-2 shrink-0">
              <span
                className={`w-2 h-2 rounded-full transition-[background-color,box-shadow] duration-150 ease-sf-out ${
                  sfxChannel.muted
                    ? "bg-sf-danger"
                    : Math.max(peakL, peakR) > -45
                      ? "bg-sf-ok shadow-[0_0_8px_rgb(var(--sf-ok-rgb)/0.65)]"
                      : "bg-sf-accent/70"
                }`}
              />
              <span className="text-[11px] font-semibold tracking-wide uppercase text-sf-text">
                {sfxChannel.name}
              </span>
              <span className="text-[9.5px] font-medium text-sf-text-dim hidden sm:inline">
                Canal SFX
              </span>
            </div>

            {/* Live Stereo Peak Meter (GPU scaleX) */}
            <div
              className="flex flex-col gap-1 w-28 sm:w-36 shrink-0"
              title={`Pico L: ${formatDb(peakL)} · R: ${formatDb(peakR)}`}
            >
              <div className="h-1.5 rounded-full bg-sf-input/90 overflow-hidden">
                <div
                  className={`h-full origin-left ${meterBarColor(peakL)} transition-transform duration-75 ease-out motion-reduce:transition-none`}
                  style={{ transform: `scaleX(${meterScaleL})` }}
                />
              </div>
              <div className="h-1.5 rounded-full bg-sf-input/90 overflow-hidden">
                <div
                  className={`h-full origin-left ${meterBarColor(peakR)} transition-transform duration-75 ease-out motion-reduce:transition-none`}
                  style={{ transform: `scaleX(${meterScaleR})` }}
                />
              </div>
            </div>

            {/* Mute Button */}
            <button
              type="button"
              onClick={() =>
                onUpdateChannel({ ...sfxChannel, muted: !sfxChannel.muted })
              }
              className={`w-7 h-7 ${btnRound} flex items-center justify-center shrink-0 transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.94] ${
                sfxChannel.muted
                  ? "bg-sf-danger text-sf-text"
                  : "bg-sf-glass-hover text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-active"
              }`}
              title={sfxChannel.muted ? "Desmutar canal SFX" : "Mutar canal SFX"}
              aria-label={sfxChannel.muted ? "Desmutar canal SFX" : "Mutar canal SFX"}
            >
              {sfxChannel.muted ? (
                <VolumeX className="w-3.5 h-3.5" />
              ) : (
                <Volume2 className="w-3.5 h-3.5" />
              )}
            </button>

            {/* Inline Volume Slider (-60..+12 dB) */}
            <div className="flex items-center gap-2 min-w-[150px] flex-1 max-w-[260px]">
              <input
                type="range"
                min={-60}
                max={12}
                step={0.5}
                value={sfxChannel.volume_db}
                onDoubleClick={() =>
                  onUpdateChannel({ ...sfxChannel, volume_db: 0 })
                }
                onChange={(e) =>
                  onUpdateChannel({
                    ...sfxChannel,
                    volume_db: parseFloat(e.target.value),
                  })
                }
                aria-label="Volume do canal SFX"
                className="w-full h-1.5 accent-[var(--sf-accent)] cursor-pointer"
                title="Duplo clique para resetar (0.0 dB)"
              />
              <span
                onDoubleClick={() =>
                  onUpdateChannel({ ...sfxChannel, volume_db: 0 })
                }
                className={`text-[10.5px] font-mono sf-tabular min-w-[54px] text-right select-none cursor-pointer ${
                  sfxChannel.muted ? "text-sf-danger" : "text-sf-text-muted"
                }`}
                title="Duplo clique para resetar (0.0 dB)"
              >
                {sfxChannel.muted ? "MUTE" : formatDb(sfxChannel.volume_db)}
              </span>
            </div>

            {/* FX Rack Button */}
            <button
              type="button"
              onClick={() => onOpenDsp(sfxChannel.id)}
              className={`flex items-center gap-1.5 px-2.5 py-1.5 ${btnRound} bg-sf-glass-hover hover:bg-sf-glass-active text-[10.5px] font-medium text-sf-text whitespace-nowrap transition-[background-color,transform] duration-150 ease-sf-out active:scale-[0.96] shrink-0`}
              title="Abrir FX Rack do canal SFX"
            >
              <SlidersHorizontal className="w-3.5 h-3.5 text-sf-accent" />
              <span className="sf-tabular">
                FX Rack ({sfxChannel.dsp_chain.length})
              </span>
            </button>
          </div>
        ) : (
          <div className="flex flex-wrap items-center justify-between gap-3 flex-1 min-w-0">
            <div className="flex items-center gap-2 min-w-0">
              <span className="w-2 h-2 rounded-full bg-sf-warn shrink-0" />
              <span className="text-[11px] text-sf-text-muted truncate">
                Nenhum canal Soundboard está ativo no Mixer para rotear e aplicar FX.
              </span>
            </div>
            <button
              type="button"
              disabled={ensuringChannel}
              onClick={handleEnsureSfxChannel}
              className="flex items-center gap-1.5 px-3 py-1.5 rounded-full bg-sf-accent/15 hover:bg-sf-accent/25 text-sf-accent text-[10.5px] font-semibold whitespace-nowrap transition-[background-color,transform] duration-150 ease-sf-out active:scale-[0.96] disabled:opacity-50 shrink-0"
            >
              {ensuringChannel ? (
                <Loader2 className="w-3 h-3 animate-spin" />
              ) : (
                <Plus className="w-3 h-3" />
              )}
              <span>Criar Canal SFX</span>
            </button>
          </div>
        )}

        {clips.length > 4 && (
          <div className="relative shrink-0">
            <Search className="w-3 h-3 text-sf-text-dim absolute left-2.5 top-1/2 -translate-y-1/2 pointer-events-none" />
            <input
              type="text"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder="Buscar SFX ou ID…"
              className="w-40 sm:w-48 pl-7 pr-2.5 py-1 rounded-full bg-sf-input/80 text-[10.5px] text-sf-text placeholder:text-sf-text-dim focus:outline-none focus:ring-1 focus:ring-sf-accent/50 transition-[box-shadow] duration-150 ease-sf-out"
            />
          </div>
        )}
      </div>

      {/* Inline Error Banner */}
      {errorMsg && (
        <div
          role="alert"
          className="mb-3 px-3.5 py-2 rounded-xl bg-sf-danger/15 text-sf-danger text-[11px] flex items-center justify-between gap-3 shrink-0"
        >
          <span className="truncate">{errorMsg}</span>
          <button
            type="button"
            onClick={() => setErrorMsg(null)}
            className="text-[10px] font-semibold underline shrink-0 hover:opacity-80"
          >
            Fechar
          </button>
        </div>
      )}

      {/* Pad Grid or Empty State */}
      <div className="flex-1 min-h-0 overflow-y-auto sf-no-scrollbar pb-2">
        {clips.length === 0 ? (
          <div
            className={`h-full min-h-[280px] flex flex-col items-center justify-center bg-sf-glass/60 ${cardRound} px-6 py-12 text-center gap-3`}
          >
            <div className="w-14 h-14 rounded-2xl bg-sf-accent/12 flex items-center justify-center">
              <UploadCloud className="w-7 h-7 text-sf-accent" />
            </div>
            <div className="space-y-1 max-w-md">
              <h2 className="text-[15px] font-semibold text-sf-text tracking-tight">
                Seu Soundboard está vazio
              </h2>
              <p className="text-[12px] text-sf-text-muted leading-relaxed">
                Arraste e solte arquivos de áudio aqui ou clique em{" "}
                <span className="text-sf-text font-medium">+ Adicionar áudio</span>.
                Formatos aceitos: MP3, WAV, OGG, FLAC, M4A e AAC (máx. 25 MB).
              </p>
            </div>
            <button
              type="button"
              onClick={() => fileInputRef.current?.click()}
              className="mt-1 flex items-center gap-1.5 px-4 py-2 rounded-full bg-sf-accent text-sf-accent-fg text-[11.5px] font-semibold shadow-[0_2px_14px_rgb(var(--sf-accent-rgb)/0.25)] hover:opacity-95 transition-[opacity,transform] duration-150 ease-sf-out active:scale-[0.97]"
            >
              <Plus className="w-3.5 h-3.5" />
              <span>Adicionar áudio</span>
            </button>
          </div>
        ) : filteredClips.length === 0 ? (
          <div
            className={`h-full min-h-[220px] flex flex-col items-center justify-center bg-sf-glass/60 ${cardRound} px-6 py-10 text-center gap-2`}
          >
            <Search className="w-5 h-5 text-sf-text-dim" />
            <div className="text-[12px] font-medium text-sf-text">
              Nenhum efeito encontrado para “{query.trim()}”
            </div>
            <button
              type="button"
              onClick={() => setQuery("")}
              className="mt-1 px-3 py-1 rounded-full bg-sf-glass-hover hover:bg-sf-glass-active text-[10.5px] font-semibold text-sf-accent transition-[background-color,transform] duration-150 ease-sf-out active:scale-[0.97]"
            >
              Limpar busca
            </button>
          </div>
        ) : (
          <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4 2xl:grid-cols-5 gap-3">
            {filteredClips.map((clip) => {
              const theme = resolveColorTheme(clip.color_key);
              const isPulsing = Boolean(pulsingIds[clip.id]);
              const isCopied = copiedId === clip.id;
              const isDeleting = deletingId === clip.id;

              return (
                <div
                  key={clip.id}
                  role="button"
                  tabIndex={0}
                  onClick={() => handleTriggerClip(clip)}
                  onKeyDown={(e) => {
                    if (e.key === "Enter" || e.key === " ") {
                      e.preventDefault();
                      void handleTriggerClip(clip);
                    }
                  }}
                  aria-label={`Tocar ${clip.name}`}
                  className={`group relative overflow-hidden ${cardRound} bg-sf-glass hover:bg-sf-glass-hover p-4 min-h-[138px] flex flex-col justify-between cursor-pointer select-none focus:outline-none focus-visible:ring-2 focus-visible:ring-sf-accent/70 transition-[background-color,transform] duration-150 ease-sf-out active:scale-[0.97] motion-reduce:transition-none`}
                >
                  {/* GPU-only trigger glow pulse */}
                  <div
                    aria-hidden="true"
                    className={`pointer-events-none absolute inset-0 transition-opacity duration-200 ease-sf-out motion-reduce:transition-none ${
                      isPulsing ? "opacity-100" : "opacity-0"
                    }`}
                    style={{
                      background: `radial-gradient(circle at 50% 45%, rgb(var(${theme.rgbVar}) / 0.30) 0%, rgb(var(${theme.rgbVar}) / 0.08) 58%, transparent 100%)`,
                      boxShadow: `inset 0 0 0 1px rgb(var(${theme.rgbVar}) / 0.55)`,
                    }}
                  />

                  {/* Subtle top color indicator bar */}
                  <div
                    aria-hidden="true"
                    className={`absolute top-0 inset-x-4 h-[2px] rounded-b-full ${theme.barCls} ${
                      isPulsing ? "opacity-100" : "opacity-55 group-hover:opacity-90"
                    } transition-opacity duration-150 ease-sf-out`}
                  />

                  {/* Pad Top Row: color dot + actions */}
                  <div className="relative z-10 flex items-start justify-between gap-2">
                    <div className="flex items-center gap-2 min-w-0 flex-1">
                      <span
                        className={`w-2.5 h-2.5 rounded-full shrink-0 ${theme.dotCls} ${
                          isPulsing ? "scale-125" : "scale-100"
                        } transition-transform duration-150 ease-sf-out`}
                      />
                      <span
                        className="text-[13px] font-semibold text-sf-text leading-snug truncate"
                        title={clip.name}
                      >
                        {clip.name}
                      </span>
                    </div>

                    <div className="flex items-center gap-0.5 shrink-0 opacity-75 group-hover:opacity-100 focus-within:opacity-100 transition-opacity duration-150 ease-sf-out">
                      <button
                        type="button"
                        onClick={(e) => openEditModal(e, clip)}
                        className="w-7 h-7 rounded-lg flex items-center justify-center text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-active transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.92]"
                        title={`Editar ${clip.name}`}
                        aria-label={`Editar ${clip.name}`}
                      >
                        <Pencil className="w-3.5 h-3.5" />
                      </button>
                      <button
                        type="button"
                        disabled={isDeleting}
                        onClick={(e) => handleDeleteClip(e, clip)}
                        className="w-7 h-7 rounded-lg flex items-center justify-center text-sf-text-muted hover:text-sf-danger hover:bg-sf-danger/15 transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.92] disabled:opacity-40"
                        title={`Excluir ${clip.name}`}
                        aria-label={`Excluir ${clip.name}`}
                      >
                        {isDeleting ? (
                          <Loader2 className="w-3.5 h-3.5 animate-spin" />
                        ) : (
                          <Trash2 className="w-3.5 h-3.5" />
                        )}
                      </button>
                    </div>
                  </div>

                  {/* Pad Bottom Row: Clip ID + Copy, Duration & Trim */}
                  <div className="relative z-10 flex items-end justify-between gap-2 mt-6">
                    <button
                      type="button"
                      onClick={(e) => handleCopyId(e, clip.id)}
                      className={`inline-flex items-center gap-1 px-2 py-1 rounded-lg text-[10px] font-mono sf-tabular max-w-[62%] transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.95] ${
                        isCopied
                          ? "bg-sf-ok/15 text-sf-ok"
                          : "bg-sf-input/75 text-sf-text-dim hover:text-sf-text hover:bg-sf-input"
                      }`}
                      title={isCopied ? "ID copiado!" : `Copiar ID: ${clip.id}`}
                    >
                      {isCopied ? (
                        <Check className="w-3 h-3 shrink-0" />
                      ) : (
                        <Copy className="w-3 h-3 shrink-0" />
                      )}
                      <span className="truncate">
                        {isCopied ? "Copiado" : clip.id}
                      </span>
                    </button>

                    <div className="flex flex-col items-end leading-tight shrink-0 font-mono sf-tabular">
                      <span className="text-[11px] font-semibold text-sf-text">
                        {formatDurationMs(clip.duration_ms)}
                      </span>
                      <span className={`text-[10px] ${theme.textCls} opacity-90`}>
                        {formatDb(clip.volume_db)}
                      </span>
                    </div>
                  </div>
                </div>
              );
            })}
          </div>
        )}
      </div>

      {/* Full-View Drag & Drop Overlay */}
      {isDraggingOver && (
        <div
          className={`absolute inset-0 z-30 ${cardRound} bg-sf-bg/75 backdrop-blur-md flex flex-col items-center justify-center pointer-events-none p-6`}
          style={{
            boxShadow: "inset 0 0 0 2px rgb(var(--sf-accent-rgb) / 0.55)",
          }}
        >
          <div className="w-16 h-16 rounded-2xl bg-sf-accent/15 flex items-center justify-center mb-3">
            <UploadCloud className="w-8 h-8 text-sf-accent" />
          </div>
          <div className="text-[15px] font-semibold text-sf-text tracking-tight">
            Solte para adicionar ao Soundboard
          </div>
          <div className="text-[11.5px] text-sf-text-muted mt-1">
            MP3, WAV, OGG, FLAC, M4A, AAC · máx. 25 MB por arquivo
          </div>
        </div>
      )}

      {/* Borderless Edit Clip Modal */}
      {editingClip && (
        <div
          className="fixed inset-0 z-50 bg-sf-bg/65 backdrop-blur-sm flex items-center justify-center p-4"
          onClick={() => setEditingClip(null)}
        >
          <div
            role="dialog"
            aria-modal="true"
            aria-labelledby="sfx-edit-title"
            className="w-full max-w-sm sf-fluid-panel rounded-2xl p-5 space-y-4"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-center justify-between gap-2">
              <div>
                <h2
                  id="sfx-edit-title"
                  className="text-[13px] font-semibold text-sf-text tracking-tight"
                >
                  Editar efeito sonoro
                </h2>
                <div className="text-[10px] font-mono sf-tabular text-sf-text-dim mt-0.5">
                  ID: {editingClip.id}
                </div>
              </div>
              <button
                type="button"
                onClick={() => setEditingClip(null)}
                className="w-7 h-7 rounded-full flex items-center justify-center text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-hover transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.94]"
                aria-label="Fechar"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            <form onSubmit={handleSaveEdit} className="space-y-4">
              <div className="space-y-1.5">
                <label
                  htmlFor="sfx-edit-name"
                  className="block text-[11px] font-medium text-sf-text-muted"
                >
                  Nome
                </label>
                <input
                  id="sfx-edit-name"
                  type="text"
                  autoFocus
                  value={editName}
                  onChange={(e) => setEditName(e.target.value)}
                  className="w-full px-3 py-2 rounded-xl bg-sf-input text-[12px] text-sf-text placeholder:text-sf-text-dim focus:outline-none focus:ring-1 focus:ring-sf-accent/60"
                />
              </div>

              <div className="space-y-1.5">
                <div className="flex items-center justify-between">
                  <label
                    htmlFor="sfx-edit-vol"
                    className="text-[11px] font-medium text-sf-text-muted"
                  >
                    Volume (Trim)
                  </label>
                  <span
                    onDoubleClick={() => setEditVolumeDb(0)}
                    className="text-[11px] font-mono sf-tabular text-sf-text cursor-pointer select-none"
                    title="Duplo clique para resetar (0.0 dB)"
                  >
                    {formatDb(editVolumeDb)}
                  </span>
                </div>
                <input
                  id="sfx-edit-vol"
                  type="range"
                  min={-24}
                  max={12}
                  step={0.5}
                  value={editVolumeDb}
                  onDoubleClick={() => setEditVolumeDb(0)}
                  onChange={(e) => setEditVolumeDb(parseFloat(e.target.value))}
                  className="w-full h-1.5 accent-[var(--sf-accent)] cursor-pointer"
                />
              </div>

              <div className="space-y-2">
                <span className="block text-[11px] font-medium text-sf-text-muted">
                  Cor do pad
                </span>
                <div className="flex flex-wrap items-center gap-2">
                  {COLOR_OPTIONS.map((opt) => {
                    const selected = editColorKey === opt.id;
                    return (
                      <button
                        key={opt.id}
                        type="button"
                        onClick={() => setEditColorKey(opt.id)}
                        className={`flex items-center gap-1.5 px-2.5 py-1.5 rounded-full text-[10.5px] font-medium transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.95] ${
                          selected
                            ? `${opt.softBgCls} ${opt.textCls} ${opt.swatchActiveCls}`
                            : "bg-sf-glass hover:bg-sf-glass-hover text-sf-text-muted hover:text-sf-text"
                        }`}
                      >
                        <span className={`w-2.5 h-2.5 rounded-full ${opt.dotCls}`} />
                        <span>{opt.label}</span>
                      </button>
                    );
                  })}
                </div>
              </div>

              {editError && (
                <div className="px-3 py-2 rounded-xl bg-sf-danger/15 text-sf-danger text-[11px]">
                  {editError}
                </div>
              )}

              <div className="flex items-center justify-end gap-2 pt-1">
                <button
                  type="button"
                  onClick={() => setEditingClip(null)}
                  className="px-3.5 py-1.5 rounded-full bg-sf-glass hover:bg-sf-glass-hover text-[11px] font-medium text-sf-text-muted hover:text-sf-text transition-[background-color,color,transform] duration-150 ease-sf-out active:scale-[0.97]"
                >
                  Cancelar
                </button>
                <button
                  type="submit"
                  disabled={savingEdit}
                  className="flex items-center gap-1.5 px-4 py-1.5 rounded-full bg-sf-accent text-sf-accent-fg text-[11px] font-semibold hover:opacity-95 transition-[opacity,transform] duration-150 ease-sf-out active:scale-[0.97] disabled:opacity-60"
                >
                  {savingEdit && <Loader2 className="w-3 h-3 animate-spin" />}
                  <span>Salvar</span>
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
    </section>
  );
};
