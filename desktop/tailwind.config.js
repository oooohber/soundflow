/** @type {import('tailwindcss').Config} */
export default {
  content: ["./index.html", "./src/**/*.{js,ts,jsx,tsx}"],
  theme: {
    extend: {
      colors: {
        sf: {
          bg: "rgb(var(--sf-bg-rgb) / <alpha-value>)",
          panel: "rgb(var(--sf-panel-rgb) / <alpha-value>)",
          surface: "rgb(var(--sf-surface-rgb) / <alpha-value>)",
          elevated: "rgb(var(--sf-elevated-rgb) / <alpha-value>)",
          input: "rgb(var(--sf-input-rgb) / <alpha-value>)",
          border: "rgb(var(--sf-border-rgb) / <alpha-value>)",
          "border-strong": "rgb(var(--sf-border-strong-rgb) / <alpha-value>)",
          text: "rgb(var(--sf-text-rgb) / <alpha-value>)",
          "text-muted": "rgb(var(--sf-text-muted-rgb) / <alpha-value>)",
          "text-dim": "rgb(var(--sf-text-dim-rgb) / <alpha-value>)",
          accent: "rgb(var(--sf-accent-rgb) / <alpha-value>)",
          "accent-fg": "rgb(var(--sf-accent-fg-rgb) / <alpha-value>)",
          secondary: "rgb(var(--sf-secondary-rgb) / <alpha-value>)",
          "secondary-fg": "rgb(var(--sf-secondary-fg-rgb) / <alpha-value>)",
          tertiary: "rgb(var(--sf-tertiary-rgb) / <alpha-value>)",
          "tertiary-fg": "rgb(var(--sf-tertiary-fg-rgb) / <alpha-value>)",
          ok: "rgb(var(--sf-ok-rgb) / <alpha-value>)",
          warn: "rgb(var(--sf-warn-rgb) / <alpha-value>)",
          danger: "rgb(var(--sf-danger-rgb) / <alpha-value>)",
          glass: "var(--sf-glass)",
          "glass-hover": "var(--sf-glass-hover)",
          "glass-active": "var(--sf-glass-active)",
          rim: "var(--sf-rim)",
        },
      },
      transitionTimingFunction: {
        "sf-out": "cubic-bezier(0.23, 1, 0.32, 1)",
        "sf-inout": "cubic-bezier(0.42, 0, 0.2, 1)",
      },
      fontFamily: {
        mono: ["JetBrains Mono", "Cascadia Code", "Consolas", "monospace"],
        sans: ["Inter", "Segoe UI", "system-ui", "sans-serif"],
      },
    },
  },
  plugins: [],
};
