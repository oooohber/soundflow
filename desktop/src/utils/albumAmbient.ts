export interface AlbumAmbientPalette {
  topRgba: string;
  midRgba: string;
  subtleTopRgba: string;
  accentHex: string;
}

function clampByte(v: number): number {
  return Math.max(0, Math.min(255, Math.round(v)));
}

function rgbToHex(r: number, g: number, b: number): string {
  const h = (n: number) => clampByte(n).toString(16).padStart(2, "0");
  return `#${h(r)}${h(g)}${h(b)}`;
}

/**
 * Extracts a safe, dark-luminance ambient wash palette from an album art data URI / base64 image.
 * Runs off a tiny 24x24 canvas so CPU cost is negligible and caches by source string.
 */
const cache = new Map<string, AlbumAmbientPalette | null>();

export async function extractAlbumAmbient(
  thumbnailB64: string | null | undefined
): Promise<AlbumAmbientPalette | null> {
  if (!thumbnailB64) return null;
  const src = thumbnailB64.startsWith("data:")
    ? thumbnailB64
    : `data:image/jpeg;base64,${thumbnailB64}`;

  if (cache.has(src)) {
    return cache.get(src) ?? null;
  }

  return new Promise((resolve) => {
    const img = new Image();
    img.crossOrigin = "anonymous";
    img.onload = () => {
      try {
        const size = 24;
        const canvas = document.createElement("canvas");
        canvas.width = size;
        canvas.height = size;
        const ctx = canvas.getContext("2d", { willReadFrequently: true });
        if (!ctx) {
          cache.set(src, null);
          resolve(null);
          return;
        }
        ctx.drawImage(img, 0, 0, size, size);
        const { data } = ctx.getImageData(0, 0, size, size);

        let weightedR = 0;
        let weightedG = 0;
        let weightedB = 0;
        let totalWeight = 0;

        for (let i = 0; i < data.length; i += 4) {
          const a = data[i + 3];
          if (a < 180) continue;
          const r = data[i];
          const g = data[i + 1];
          const b = data[i + 2];
          const max = Math.max(r, g, b);
          const min = Math.min(r, g, b);
          const sat = max === 0 ? 0 : (max - min) / max;
          const lum = (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255;

          // Skip near-black and near-white extremes while favoring saturated midtones
          if (lum < 0.08 || lum > 0.92) continue;
          const weight = 0.25 + sat * 2.2;
          weightedR += r * weight;
          weightedG += g * weight;
          weightedB += b * weight;
          totalWeight += weight;
        }

        if (totalWeight <= 0) {
          cache.set(src, null);
          resolve(null);
          return;
        }

        const avgR = weightedR / totalWeight;
        const avgG = weightedG / totalWeight;
        const avgB = weightedB / totalWeight;

        // Keep ambient wash rich yet dark enough to preserve crisp foreground contrast
        const avgLum = (0.2126 * avgR + 0.7152 * avgG + 0.0722 * avgB) / 255;
        const darkScale = avgLum > 0.48 ? 0.48 / avgLum : avgLum < 0.24 ? Math.min(1.5, 0.24 / Math.max(avgLum, 0.08)) : 1.0;

        const r = clampByte(avgR * darkScale);
        const g = clampByte(avgG * darkScale);
        const b = clampByte(avgB * darkScale);

        const palette: AlbumAmbientPalette = {
          topRgba: `rgba(${r}, ${g}, ${b}, 0.52)`,
          midRgba: `rgba(${r}, ${g}, ${b}, 0.16)`,
          subtleTopRgba: `rgba(${r}, ${g}, ${b}, 0.14)`,
          accentHex: rgbToHex(Math.min(255, avgR * 1.15), Math.min(255, avgG * 1.15), Math.min(255, avgB * 1.15)),
        };

        if (cache.size > 24) {
          const oldest = cache.keys().next().value;
          if (oldest) cache.delete(oldest);
        }
        cache.set(src, palette);
        resolve(palette);
      } catch {
        cache.set(src, null);
        resolve(null);
      }
    };
    img.onerror = () => {
      cache.set(src, null);
      resolve(null);
    };
    img.src = src;
  });
}
