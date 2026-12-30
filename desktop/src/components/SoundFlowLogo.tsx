import React from "react";

interface SoundFlowLogoProps {
  size?: number;
  withBackground?: boolean;
  className?: string;
}

/**
 * SoundFlow official logo matching the Android adaptive icon geometry
 * (4 rounded Mint -> Cyan waveform bars over an obsidian radial glow).
 */
export const SoundFlowLogo: React.FC<SoundFlowLogoProps> = ({
  size = 32,
  withBackground = true,
  className = "",
}) => {
  const uid = React.useId().replace(/:/g, "");
  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 108 108"
      fill="none"
      className={className}
      aria-hidden="true"
    >
      <defs>
        <radialGradient id={`sf-bg-${uid}`} cx="50%" cy="46%" r="63%">
          <stop offset="0%" stopColor="#14242E" />
          <stop offset="100%" stopColor="#0A0C0F" />
        </radialGradient>
        <linearGradient
          id={`sf-hero-${uid}`}
          x1="47"
          y1="28"
          x2="47"
          y2="80"
          gradientUnits="userSpaceOnUse"
        >
          <stop offset="0%" stopColor="#3CE2AE" />
          <stop offset="100%" stopColor="#2DD4A0" />
        </linearGradient>
      </defs>
      {withBackground && (
        <>
          <rect
            x="4"
            y="4"
            width="100"
            height="100"
            rx="24"
            fill={`url(#sf-bg-${uid})`}
          />
          <rect
            x="4.5"
            y="4.5"
            width="99"
            height="99"
            rx="23.5"
            stroke="rgba(255,255,255,0.10)"
          />
        </>
      )}
      <rect x="26" y="41" width="9.5" height="27" rx="4.75" fill="#2DD4A0" />
      <rect
        x="41.5"
        y="28"
        width="9.5"
        height="52"
        rx="4.75"
        fill={`url(#sf-hero-${uid})`}
      />
      <rect x="57" y="34.5" width="9.5" height="39.5" rx="4.75" fill="#4FA8D8" />
      <rect x="72.5" y="44.5" width="9.5" height="20" rx="4.75" fill="#5DB8E6" />
    </svg>
  );
};
