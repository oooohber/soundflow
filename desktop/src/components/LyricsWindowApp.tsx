import React, { useCallback, useEffect, useState } from "react";
import { invoke } from "@tauri-apps/api/core";
import { MediaState } from "../types/mixer";
import { applyUiTheme, loadUiSettings, STORAGE_KEY } from "../theme/themeEngine";
import { LyricsModal } from "./LyricsModal";
import { RightClickCat } from "./RightClickCat";

const EMPTY_MEDIA: MediaState = {
  available: false,
  source_app: "",
  title: "",
  artist: "",
  album: "",
  is_playing: false,
  thumbnail_b64: null,
};

export const LyricsWindowApp: React.FC = () => {
  const [media, setMedia] = useState<MediaState>(EMPTY_MEDIA);
  const [alwaysOnTop, setAlwaysOnTop] = useState<boolean>(() => {
    try {
      return window.localStorage.getItem("soundflow_lyrics_always_on_top") === "true";
    } catch {
      return false;
    }
  });

  useEffect(() => {
    applyUiTheme(loadUiSettings());
    const onStorage = (e: StorageEvent) => {
      if (e.key === STORAGE_KEY || e.key === "soundflow_ui_settings") {
        applyUiTheme(loadUiSettings());
      } else if (e.key === "soundflow_lyrics_always_on_top") {
        setAlwaysOnTop(e.newValue === "true");
      }
    };
    window.addEventListener("storage", onStorage);
    return () => window.removeEventListener("storage", onStorage);
  }, []);

  useEffect(() => {
    let active = true;
    const poll = async () => {
      try {
        const med = await invoke<MediaState>("get_media_state");
        if (active) setMedia(med);
      } catch {
        // ignore transient poll error
      }
    };
    poll();
    const timer = window.setInterval(poll, 500);
    return () => {
      active = false;
      window.clearInterval(timer);
    };
  }, []);

  useEffect(() => {
    const title = media.title?.trim()
      ? `SoundFlow — ${media.title}${media.artist ? ` · ${media.artist}` : ""}`
      : "SoundFlow — Letra";
    invoke("set_lyrics_window_title", { title }).catch(() => {
      // ignore
    });
  }, [media.title, media.artist]);

  const handleMediaAction = useCallback(async (action: "play_pause" | "next" | "previous") => {
    try {
      const next = await invoke<MediaState>("control_media", { action });
      setMedia(next);
    } catch {
      // ignore
    }
  }, []);

  const handleSeek = useCallback(async (positionMs: number) => {
    try {
      const next = await invoke<MediaState>("seek_media", { positionMs });
      setMedia(next);
    } catch {
      // ignore
    }
  }, []);

  const handleToggleAlwaysOnTop = useCallback(async () => {
    const next = !alwaysOnTop;
    setAlwaysOnTop(next);
    try {
      window.localStorage.setItem("soundflow_lyrics_always_on_top", String(next));
    } catch {
      // ignore
    }
    try {
      await invoke<boolean>("set_lyrics_always_on_top", { alwaysOnTop: next });
    } catch {
      // ignore
    }
  }, [alwaysOnTop]);

  const handleDock = useCallback(async () => {
    try {
      await invoke("dock_lyrics_window");
    } catch {
      // ignore
    }
  }, []);

  return (
    <div className="h-screen w-screen bg-sf-bg text-sf-text overflow-hidden">
      <LyricsModal
        mode="window"
        media={media}
        alwaysOnTop={alwaysOnTop}
        onMediaAction={handleMediaAction}
        onSeek={handleSeek}
        onToggleAlwaysOnTop={handleToggleAlwaysOnTop}
        onDock={handleDock}
      />
      <RightClickCat />
    </div>
  );
};
