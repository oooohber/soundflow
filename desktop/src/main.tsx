import React from "react";
import ReactDOM from "react-dom/client";
import { getCurrentWebviewWindow } from "@tauri-apps/api/webviewWindow";
import App from "./App";
import { LyricsWindowApp } from "./components/LyricsWindowApp";
import "./index.css";

function getWindowLabel(): string {
  try {
    return getCurrentWebviewWindow().label;
  } catch {
    const params = new URLSearchParams(window.location.search);
    return params.get("window") ?? "main";
  }
}

const windowLabel = getWindowLabel();

ReactDOM.createRoot(document.getElementById("root") as HTMLElement).render(
  <React.StrictMode>
    {windowLabel === "lyrics" ? <LyricsWindowApp /> : <App />}
  </React.StrictMode>
);
