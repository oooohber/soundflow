import React, { useEffect, useState } from "react";
import QRCode from "qrcode";
import { RefreshCw, Smartphone, Usb, Wifi, X } from "lucide-react";
import { RemoteInfo } from "../types/mixer";

interface QrConnectModalProps {
  info: RemoteInfo;
  onRegenerateToken: () => void;
  onClose: () => void;
}

export const QrConnectModal: React.FC<QrConnectModalProps> = ({
  info,
  onRegenerateToken,
  onClose,
}) => {
  const [qrDataUrl, setQrDataUrl] = useState<string>("");

  useEffect(() => {
    QRCode.toDataURL(info.pairing_uri, {
      width: 240,
      margin: 2,
      color: { dark: "#090B0E", light: "#FFFFFF" },
    }).then(setQrDataUrl);
  }, [info.pairing_uri]);

  return (
    <div className="fixed inset-0 bg-black/65 backdrop-blur-md z-50 flex items-center justify-center p-4">
      <div className="w-full max-w-md sf-fluid-panel rounded-2xl overflow-hidden">
        <div className="px-5 py-3.5 border-b border-white/[0.06] flex items-center justify-between">
          <div className="flex items-center gap-2">
            <Smartphone className="w-4 h-4 text-sf-secondary" />
            <span className="text-xs font-mono tracking-widest text-sf-text">
              ANDROID REMOTE CONTROLLER
            </span>
          </div>
          <button
            onClick={onClose}
            className="text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-hover p-1.5 rounded-lg transition duration-150 ease-sf-out active:scale-[0.97]"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <div className="p-5 space-y-4">
          <div className="flex justify-center">
            {qrDataUrl ? (
              <div className="p-2.5 bg-white rounded-xl shadow-[0_12px_32px_rgba(0,0,0,0.4)]">
                <img
                  src={qrDataUrl}
                  alt="SoundFlow Pairing QR"
                  className="rounded-lg block"
                />
              </div>
            ) : (
              <div className="w-60 h-60 bg-sf-glass rounded-xl animate-pulse" />
            )}
          </div>

          <div className="bg-sf-input/80 rounded-xl p-3.5 space-y-2 text-xs font-mono sf-tabular">
            <div className="flex items-center justify-between">
              <span className="text-sf-text-muted flex items-center gap-1.5">
                <Wifi className="w-3.5 h-3.5 text-sf-accent" /> LAN ADDRESS
              </span>
              <span className="text-sf-text">
                {info.ip}:{info.port}
              </span>
            </div>
            <div className="flex items-center justify-between">
              <span className="text-sf-text-muted">PAIR TOKEN</span>
              <div className="flex items-center gap-2">
                <span className="text-sf-secondary font-bold">{info.token}</span>
                <button
                  onClick={onRegenerateToken}
                  className="p-1 rounded-md text-sf-text-muted hover:text-sf-text hover:bg-sf-glass-hover transition duration-150 ease-sf-out active:scale-[0.95]"
                  title="Generate New Token"
                >
                  <RefreshCw className="w-3.5 h-3.5" />
                </button>
              </div>
            </div>
            <div className="flex items-center justify-between">
              <span className="text-sf-text-muted">CONNECTED</span>
              <span className="text-sf-accent">
                {info.connected_clients} device(s)
              </span>
            </div>
          </div>

          <div className="bg-sf-glass rounded-xl p-3.5 text-[11px] text-sf-text-muted space-y-1">
            <div className="flex items-center gap-1.5 font-semibold text-sf-text">
              <Usb className="w-3.5 h-3.5 text-sf-secondary" />
              <span>Wi-Fi Auto-Discovery or USB Mode</span>
            </div>
            <p className="leading-relaxed">
              Scan the QR code in the <strong className="text-sf-text">SoundFlow Android</strong> app or tap{" "}
              <em>Discover on Wi-Fi</em>. For zero-latency USB cable control, run{" "}
              <code className="text-sf-accent sf-tabular">adb reverse tcp:{info.port} tcp:{info.port}</code>{" "}
              and connect to <code className="text-sf-accent sf-tabular">127.0.0.1</code>.
            </p>
          </div>
        </div>
      </div>
    </div>
  );
};
