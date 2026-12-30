import { useEffect, useRef } from "react";

/**
 * Converts vertical mouse-wheel scrolling into smooth horizontal scrolling
 * without requiring the user to hold Shift.
 * Respects interactive fader tracks ([data-fader-wheel="true"]) and inner
 * vertically scrollable containers ([data-vertical-scroll="true"]).
 */
export function useHorizontalWheel<T extends HTMLElement>() {
  const ref = useRef<T | null>(null);

  useEffect(() => {
    const el = ref.current;
    if (!el) return;

    const onWheel = (e: WheelEvent) => {
      if (e.ctrlKey || e.metaKey) return;
      if (e.deltaY === 0 || Math.abs(e.deltaX) > Math.abs(e.deltaY)) return;

      const target = e.target as HTMLElement | null;
      if (!target) return;

      // Never steal wheel events from faders or inputs
      if (
        target.closest('[data-fader-wheel="true"]') ||
        target.closest('select, textarea, input[type="range"], input[type="number"]')
      ) {
        return;
      }

      // Allow inner vertical scroll containers to scroll vertically if they actually overflow
      const vContainer = target.closest('[data-vertical-scroll="true"]') as HTMLElement | null;
      if (vContainer && el.contains(vContainer) && vContainer.scrollHeight > vContainer.clientHeight + 1) {
        const atTop = vContainer.scrollTop <= 0 && e.deltaY < 0;
        const atBottom =
          vContainer.scrollTop + vContainer.clientHeight >= vContainer.scrollHeight - 1 &&
          e.deltaY > 0;
        if (!atTop && !atBottom) return;
      }

      if (el.scrollWidth <= el.clientWidth + 1) return;

      e.preventDefault();
      el.scrollLeft += e.deltaY;
    };

    el.addEventListener("wheel", onWheel, { passive: false });
    return () => el.removeEventListener("wheel", onWheel);
  }, []);

  return ref;
}
