import React, { useRef, useState } from "react";
import { Check, Download, Pencil, Plus, Save, Sparkles, Trash2, Upload, X } from "lucide-react";
import { MixerConfig, UserMixerPreset } from "../types/mixer";

interface PersonaModalProps {
  config: MixerConfig;
  onSaveNew: (name: string) => void;
  onImportPreset: (preset: UserMixerPreset) => void;
  onLoad: (presetId: string) => void;
  onOverwrite: (presetId: string) => void;
  onRename: (presetId: string, name: string) => void;
  onDelete: (presetId: string) => void;
  onClose: () => void;
}

export const PersonaModal: React.FC<PersonaModalProps> = ({
  config,
  onSaveNew,
  onImportPreset,
  onLoad,
  onOverwrite,
  onRename,
  onDelete,
  onClose,
}) => {
  const [newName, setNewName] = useState("");
  const [editingId, setEditingId] = useState<string | null>(null);
  const [editValue, setEditValue] = useState("");
  const [feedback, setFeedback] = useState<string | null>(null);
  const fileInputRef = useRef<HTMLInputElement | null>(null);

  const presets: UserMixerPreset[] = config.user_presets ?? [];

  const showNotice = (msg: string) => {
    setFeedback(msg);
    window.setTimeout(() => setFeedback(null), 2600);
  };

  const downloadPresetJson = (preset: UserMixerPreset) => {
    const payload = {
      format: "soundflow-preset-v1",
      exported_at: new Date().toISOString(),
      preset,
    };
    const blob = new Blob([JSON.stringify(payload, null, 2)], {
      type: "application/json",
    });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    const safeName = preset.name.toLowerCase().replace(/[^a-z0-9-_]+/g, "-").replace(/^-|-$/g, "") || "preset";
    a.href = url;
    a.download = `${safeName}.soundflow.json`;
    document.body.appendChild(a);
    a.click();
    a.remove();
    URL.revokeObjectURL(url);
    showNotice(`Exportado "${preset.name}"`);
  };

  const handleExportCurrent = () => {
    const current: UserMixerPreset = {
      id: `export-${Date.now()}`,
      name: newName.trim() || "SoundFlow-Mix",
      inputs: JSON.parse(JSON.stringify(config.inputs)),
      hw_outputs: JSON.parse(JSON.stringify(config.hw_outputs)),
      buses: JSON.parse(JSON.stringify(config.buses)),
    };
    downloadPresetJson(current);
  };

  const handleImportFile = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    e.target.value = "";
    if (!file) return;
    try {
      const text = await file.text();
      const parsed = JSON.parse(text);
      const rawPreset = parsed?.format === "soundflow-preset-v1" ? parsed.preset : parsed;
      if (
        !rawPreset ||
        !Array.isArray(rawPreset.inputs) ||
        !Array.isArray(rawPreset.hw_outputs) ||
        !Array.isArray(rawPreset.buses)
      ) {
        showNotice("Arquivo .json inválido");
        return;
      }
      const id = crypto.randomUUID ? crypto.randomUUID() : `preset-${Date.now()}`;
      const imported: UserMixerPreset = {
        id,
        name: String(rawPreset.name || file.name.replace(/\.soundflow\.json$|\.json$/i, "")).slice(0, 48),
        inputs: rawPreset.inputs,
        hw_outputs: rawPreset.hw_outputs,
        buses: rawPreset.buses,
      };
      onImportPreset(imported);
      showNotice(`Importado "${imported.name}"`);
    } catch {
      showNotice("Erro ao ler arquivo .json");
    }
  };

  const handleSaveNew = (e: React.FormEvent) => {
    e.preventDefault();
    const trimmed = newName.trim();
    if (!trimmed) return;
    onSaveNew(trimmed);
    setNewName("");
    showNotice(`Saved "${trimmed}"`);
  };

  return (
    <div className="fixed inset-0 bg-black/65 backdrop-blur-md z-50 flex items-center justify-center p-4">
      <div className="w-full max-w-lg sf-fluid-panel rounded-2xl overflow-hidden flex flex-col max-h-[82vh]">
        {/* Header */}
        <div className="px-5 py-3.5 border-b border-white/[0.06] flex items-center justify-between">
          <div className="flex items-center gap-2">
            <Sparkles className="w-4 h-4 text-sf-tertiary" />
            <span className="text-xs font-mono tracking-widest text-sf-text">
              USER PERSONAS (SAVED PRESETS)
            </span>
            {feedback && (
              <span className="px-2 py-0.5 rounded-md bg-sf-accent/15 text-sf-accent text-[10px] font-mono">
                {feedback}
              </span>
            )}
          </div>
          <button
            onClick={onClose}
            className="text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-hover p-1.5 rounded-lg transition duration-150 ease-sf-out active:scale-[0.97]"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        {/* Save Current Setup */}
        <form
          onSubmit={handleSaveNew}
          className="p-4 border-b border-white/[0.06] bg-white/[0.02] space-y-2.5"
        >
          <div className="text-[10px] font-mono text-sf-text-muted">
            SAVE CURRENT MIXER (ALL FADERS, ROUTES & DSP RACKS) AS A PERSONA:
          </div>
          <div className="flex gap-2">
            <input
              value={newName}
              onChange={(e) => setNewName(e.target.value)}
              placeholder="Preset name (e.g. Valorant + Discord, Music Studio, Chill)..."
              className="flex-1 bg-sf-input/85 rounded-lg px-3 py-2 text-xs text-sf-text placeholder:text-sf-text-dim focus:outline-none focus:ring-1 focus:ring-sf-tertiary/50 transition duration-150 ease-sf-out"
            />
            <button
              type="submit"
              disabled={!newName.trim()}
              className="px-4 py-2 rounded-lg bg-sf-tertiary hover:opacity-90 active:scale-[0.97] disabled:opacity-40 text-sf-tertiary-fg font-mono font-bold text-[11px] flex items-center gap-1.5 transition duration-150 ease-sf-out"
            >
              <Plus className="w-3.5 h-3.5" />
              <span>SAVE</span>
            </button>
          </div>
          <div className="flex items-center gap-2 pt-0.5">
            <button
              type="button"
              onClick={handleExportCurrent}
              className="px-2.5 py-1.5 rounded-lg bg-sf-glass hover:bg-sf-glass-hover active:scale-[0.97] text-[10px] font-mono text-sf-text flex items-center gap-1.5 transition duration-150 ease-sf-out"
            >
              <Download className="w-3 h-3 text-sf-accent" />
              <span>Exportar Atual (.json)</span>
            </button>
            <button
              type="button"
              onClick={() => fileInputRef.current?.click()}
              className="px-2.5 py-1.5 rounded-lg bg-sf-glass hover:bg-sf-glass-hover active:scale-[0.97] text-[10px] font-mono text-sf-text flex items-center gap-1.5 transition duration-150 ease-sf-out"
            >
              <Upload className="w-3 h-3 text-sf-secondary" />
              <span>Importar (.json)</span>
            </button>
            <input
              ref={fileInputRef}
              type="file"
              accept=".json,application/json"
              onChange={handleImportFile}
              className="hidden"
            />
          </div>
        </form>

        {/* Presets List */}
        <div className="p-4 overflow-y-auto sf-no-scrollbar space-y-2.5 flex-1">
          {presets.length === 0 ? (
            <div className="text-center py-10 space-y-1.5">
              <div className="text-xs text-sf-text-muted font-medium">
                No user personas saved yet.
              </div>
              <div className="text-[11px] text-sf-text-dim">
                Configure your channels, outputs, and effects, then save a Persona above to switch entire setups in 1 click.
              </div>
            </div>
          ) : (
            presets.map((p) => {
              const isActive = config.active_user_preset === p.id;
              const isEditing = editingId === p.id;
              return (
                <div
                  key={p.id}
                  className={`p-3 rounded-xl transition duration-150 ease-sf-out flex items-center justify-between gap-3 ${
                    isActive
                      ? "bg-sf-tertiary/12 ring-1 ring-sf-tertiary/40"
                      : "bg-sf-glass hover:bg-sf-glass-hover"
                  }`}
                >
                  <div className="min-w-0 flex-1">
                    {isEditing ? (
                      <div className="flex items-center gap-1.5">
                        <input
                          autoFocus
                          value={editValue}
                          onChange={(e) => setEditValue(e.target.value)}
                          onKeyDown={(e) => {
                            if (e.key === "Enter" && editValue.trim()) {
                              onRename(p.id, editValue.trim());
                              setEditingId(null);
                            }
                          }}
                          className="bg-sf-input/85 rounded-lg px-2 py-1 text-xs text-sf-text w-full focus:outline-none focus:ring-1 focus:ring-sf-tertiary/50"
                        />
                        <button
                          onClick={() => {
                            if (editValue.trim()) {
                              onRename(p.id, editValue.trim());
                            }
                            setEditingId(null);
                          }}
                          className="p-1 text-sf-accent hover:bg-sf-glass-hover rounded-md transition duration-150 ease-sf-out"
                        >
                          <Check className="w-3.5 h-3.5" />
                        </button>
                      </div>
                    ) : (
                      <>
                        <div className="flex items-center gap-2">
                          <span className="text-xs font-semibold text-sf-text truncate">
                            {p.name}
                          </span>
                          {isActive && (
                            <span className="px-1.5 py-0.5 rounded-md bg-sf-tertiary/20 text-sf-tertiary text-[9px] font-mono font-bold">
                              ACTIVE
                            </span>
                          )}
                        </div>
                        <div className="text-[10px] font-mono text-sf-text-muted mt-0.5 sf-tabular">
                          {p.inputs.length} inputs · {p.hw_outputs.length} HW outputs · {p.buses.length} buses
                        </div>
                      </>
                    )}
                  </div>

                  <div className="flex items-center gap-1.5 shrink-0">
                    <button
                      onClick={() => {
                        onLoad(p.id);
                        showNotice(`Loaded "${p.name}"`);
                      }}
                      className="px-3 py-1.5 rounded-lg bg-sf-accent hover:opacity-90 active:scale-[0.97] text-sf-accent-fg font-mono font-bold text-[10px] transition duration-150 ease-sf-out"
                    >
                      LOAD
                    </button>
                    <button
                      onClick={() => downloadPresetJson(p)}
                      className="p-1.5 rounded-lg bg-sf-glass hover:bg-sf-glass-active active:scale-[0.95] text-sf-text-muted hover:text-sf-accent transition duration-150 ease-sf-out"
                      title="Exportar preset (.json)"
                    >
                      <Download className="w-3.5 h-3.5" />
                    </button>
                    <button
                      onClick={() => {
                        onOverwrite(p.id);
                        showNotice(`Updated "${p.name}"`);
                      }}
                      className="p-1.5 rounded-lg bg-sf-glass hover:bg-sf-glass-active active:scale-[0.95] text-sf-text-muted hover:text-sf-text transition duration-150 ease-sf-out"
                      title="Overwrite this preset with current mixer settings"
                    >
                      <Save className="w-3.5 h-3.5" />
                    </button>
                    <button
                      onClick={() => {
                        setEditingId(p.id);
                        setEditValue(p.name);
                      }}
                      className="p-1.5 rounded-lg bg-sf-glass hover:bg-sf-glass-active active:scale-[0.95] text-sf-text-muted hover:text-sf-text transition duration-150 ease-sf-out"
                      title="Rename preset"
                    >
                      <Pencil className="w-3.5 h-3.5" />
                    </button>
                    <button
                      onClick={() => onDelete(p.id)}
                      className="p-1.5 rounded-lg bg-sf-glass hover:bg-sf-danger/15 active:scale-[0.95] text-sf-text-muted hover:text-sf-danger transition duration-150 ease-sf-out"
                      title="Delete preset"
                    >
                      <Trash2 className="w-3.5 h-3.5" />
                    </button>
                  </div>
                </div>
              );
            })
          )}
        </div>
      </div>
    </div>
  );
};
