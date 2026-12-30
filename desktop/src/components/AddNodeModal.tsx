import React, { useState } from "react";
import { Plus, Search, X } from "lucide-react";
import { DspNodeConfig, DspNodeKind } from "../types/mixer";
import { createDefaultNode } from "../utils/dspMath";

interface AddNodeModalProps {
  onAdd: (node: DspNodeConfig) => void;
  onClose: () => void;
}

interface NodeCatalogEntry {
  kind: DspNodeKind;
  category: "UTILITY" | "DYNAMICS" | "EQ & TONE" | "SPACE";
  title: string;
  desc: string;
}

const CATALOG: NodeCatalogEntry[] = [
  {
    kind: "NoiseSuppression",
    category: "UTILITY",
    title: "Noise Suppression",
    desc: "AI RNNoise background removal for fans, keyboard clicks, and room hum.",
  },
  {
    kind: "Gain",
    category: "UTILITY",
    title: "Gain",
    desc: "Clean volume trim, stereo pan, or mono fold-down.",
  },
  {
    kind: "Gate",
    category: "DYNAMICS",
    title: "Gate",
    desc: "Silences your mic between words with threshold, hysteresis, and sidechain key.",
  },
  {
    kind: "Compressor",
    category: "DYNAMICS",
    title: "Compressor",
    desc: "Evens out volume so loud peaks come down and quiet speech stays clear.",
  },
  {
    kind: "Limiter",
    category: "DYNAMICS",
    title: "Limiter",
    desc: "Brickwall ceiling protection so screams or loud peaks never clip.",
  },
  {
    kind: "DeEsser",
    category: "DYNAMICS",
    title: "De-esser",
    desc: "Softens harsh 's' and 'sh' sibilance frequencies.",
  },
  {
    kind: "Eq",
    category: "EQ & TONE",
    title: "Parametric EQ",
    desc: "High-pass filter + 4 sculpted frequency bands with real-time curve.",
  },
  {
    kind: "Saturator",
    category: "EQ & TONE",
    title: "Saturator",
    desc: "Adds analog warmth, harmonic fullness, and presence.",
  },
  {
    kind: "Reverb",
    category: "SPACE",
    title: "Room Reverb",
    desc: "Stereo acoustic room reverb with interactive room-size visualizer, damping, and pre-delay.",
  },
];

export const AddNodeModal: React.FC<AddNodeModalProps> = ({ onAdd, onClose }) => {
  const [query, setQuery] = useState("");
  const q = query.trim().toLowerCase();
  const filtered = CATALOG.filter(
    (c) =>
      !q ||
      c.title.toLowerCase().includes(q) ||
      c.desc.toLowerCase().includes(q) ||
      c.category.toLowerCase().includes(q)
  );

  const categories: Array<"UTILITY" | "DYNAMICS" | "EQ & TONE" | "SPACE"> = [
    "UTILITY",
    "DYNAMICS",
    "EQ & TONE",
    "SPACE",
  ];

  return (
    <div className="fixed inset-0 bg-black/65 backdrop-blur-md z-50 flex items-center justify-center p-4">
      <div className="w-full max-w-2xl sf-fluid-panel rounded-2xl overflow-hidden flex flex-col max-h-[82vh]">
        <div className="px-5 py-3.5 border-b border-white/[0.06] flex items-center justify-between">
          <span className="text-xs font-mono tracking-widest text-sf-text">
            ADD DSP NODE
          </span>
          <button
            onClick={onClose}
            className="text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-hover p-1.5 rounded-lg transition duration-150 ease-sf-out active:scale-[0.97]"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <div className="p-4 border-b border-white/[0.06]">
          <div className="relative">
            <Search className="w-4 h-4 text-sf-accent absolute left-3 top-1/2 -translate-y-1/2 pointer-events-none" />
            <input
              autoFocus
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder="Search nodes... (e.g. gate, compressor, eq, noise)"
              className="w-full bg-sf-input/85 rounded-lg pl-9 pr-3 py-2 text-xs text-sf-text placeholder:text-sf-text-dim focus:outline-none focus:ring-1 focus:ring-sf-accent/50 transition duration-150 ease-sf-out"
            />
          </div>
        </div>

        <div className="p-4 overflow-y-auto sf-no-scrollbar space-y-5">
          {categories.map((cat) => {
            const items = filtered.filter((i) => i.category === cat);
            if (items.length === 0) return null;
            return (
              <div key={cat}>
                <div className="text-[10px] font-mono tracking-widest text-sf-text-dim mb-2.5">
                  {cat}
                </div>
                <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
                  {items.map((item) => (
                    <button
                      key={item.kind}
                      onClick={() => {
                        onAdd(createDefaultNode(item.kind));
                        onClose();
                      }}
                      className="text-left p-3.5 rounded-xl bg-sf-glass hover:bg-sf-glass-hover hover:ring-1 hover:ring-sf-accent/35 active:scale-[0.985] transition duration-150 ease-sf-out group"
                    >
                      <div className="flex items-center justify-between mb-1">
                        <span className="text-xs font-semibold text-sf-text group-hover:text-sf-accent transition duration-150 ease-sf-out">
                          {item.title}
                        </span>
                        <Plus className="w-3.5 h-3.5 text-sf-text-dim group-hover:text-sf-accent transition duration-150 ease-sf-out" />
                      </div>
                      <p className="text-[11px] text-sf-text-muted leading-relaxed">
                        {item.desc}
                      </p>
                    </button>
                  ))}
                </div>
              </div>
            );
          })}
        </div>
      </div>
    </div>
  );
};
