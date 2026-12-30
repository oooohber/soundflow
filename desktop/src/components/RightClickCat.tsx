import React, { useEffect, useRef, useState } from "react";

interface CatPopupState {
  id: number;
  x: number;
  y: number;
  closing: boolean;
}

const CAT_SIZE = 124;
const MARGIN = 12;
const CURSOR_OFFSET = 10;
const FADE_START_MS = 2600;
const CLEAR_MS = 2850;

const NON_TEXT_INPUT_TYPES = new Set([
  "range",
  "checkbox",
  "radio",
  "color",
  "button",
  "submit",
  "reset",
  "image",
  "file",
]);

function isEditableTarget(target: EventTarget | null): boolean {
  if (!(target instanceof Element)) return false;
  if (target.closest("[data-has-context-action]")) return true;
  if (target.closest("textarea, [contenteditable='true']")) return true;
  const input = target.closest("input");
  if (input instanceof HTMLInputElement) {
    const type = (input.type || "text").toLowerCase();
    if (!NON_TEXT_INPUT_TYPES.has(type)) return true;
  }
  return false;
}

export const RightClickCat: React.FC = () => {
  const [popup, setPopup] = useState<CatPopupState | null>(null);
  const fadeTimerRef = useRef<number | null>(null);
  const clearTimerRef = useRef<number | null>(null);
  const seqRef = useRef(0);

  const clearTimers = () => {
    if (fadeTimerRef.current !== null) {
      window.clearTimeout(fadeTimerRef.current);
      fadeTimerRef.current = null;
    }
    if (clearTimerRef.current !== null) {
      window.clearTimeout(clearTimerRef.current);
      clearTimerRef.current = null;
    }
  };

  useEffect(() => {
    const handleContextMenu = (e: MouseEvent) => {
      if (e.defaultPrevented) return;
      if (isEditableTarget(e.target)) return;
      const selection = window.getSelection()?.toString().trim();
      if (selection && selection.length > 0) return;

      e.preventDefault();

      const maxX = Math.max(MARGIN, window.innerWidth - CAT_SIZE - MARGIN);
      const maxY = Math.max(MARGIN, window.innerHeight - CAT_SIZE - MARGIN);
      const rawX = e.clientX + CURSOR_OFFSET;
      const rawY = e.clientY + CURSOR_OFFSET;
      const x = Math.min(maxX, Math.max(MARGIN, rawX));
      const y = Math.min(maxY, Math.max(MARGIN, rawY));

      clearTimers();
      seqRef.current += 1;
      setPopup({ id: seqRef.current, x, y, closing: false });

      fadeTimerRef.current = window.setTimeout(() => {
        setPopup((prev) => (prev ? { ...prev, closing: true } : null));
      }, FADE_START_MS);

      clearTimerRef.current = window.setTimeout(() => {
        setPopup(null);
      }, CLEAR_MS);
    };

    window.addEventListener("contextmenu", handleContextMenu);
    return () => {
      window.removeEventListener("contextmenu", handleContextMenu);
      clearTimers();
    };
  }, []);

  useEffect(() => {
    if (!popup) return;

    const dismiss = () => {
      clearTimers();
      setPopup(null);
    };

    const handlePointerDown = (e: PointerEvent) => {
      if (e.button === 0 || e.button === 1) {
        dismiss();
      }
    };

    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape") {
        dismiss();
      }
    };

    window.addEventListener("pointerdown", handlePointerDown);
    window.addEventListener("keydown", handleKeyDown);
    return () => {
      window.removeEventListener("pointerdown", handlePointerDown);
      window.removeEventListener("keydown", handleKeyDown);
    };
  }, [popup]);

  if (!popup) return null;

  return (
    <div
      key={popup.id}
      style={{
        left: `${popup.x}px`,
        top: `${popup.y}px`,
        width: `${CAT_SIZE}px`,
        height: `${CAT_SIZE}px`,
      }}
      className={`fixed z-[9999] pointer-events-none select-none transition-opacity duration-200 ${
        popup.closing ? "opacity-0 scale-95" : "sf-cat-pop opacity-100"
      }`}
    >
      <img
        src="/easter-cat.gif"
        alt=""
        draggable={false}
        className="w-full h-full object-contain drop-shadow-[0_10px_24px_rgba(0,0,0,0.65)]"
      />
    </div>
  );
};
