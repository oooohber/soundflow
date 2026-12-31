import { AudioDeviceInfo } from "../types/mixer";

const VB_CABLE_FAMILY_RE =
  /(vb-audio|hi-fi cable|cable input|cable output|cable-[a-d])/i;

const THIRD_PARTY_PATTERNS_RE =
  /(patchd|steelseries sonar|\bsonar\b|elgato wave|wave link|wavelink|nvidia broadcast|krisp|voicemod|razer thx|thx spatial|virtual audio cable|steam streaming|oculus virtual)/i;

/**
 * Classifies virtual/routing audio endpoints created by other audio apps.
 * Matches Rust's exact evaluation order so official VB-CABLE endpoints
 * (e.g. "CABLE Input (VB-Audio Virtual Cable)") are never flagged.
 */
export function isThirdPartyAudioDevice(name: string): boolean {
  const l = name.toLowerCase();
  if (l.includes("voicemeeter")) return true;
  if (VB_CABLE_FAMILY_RE.test(l)) return false;
  return THIRD_PARTY_PATTERNS_RE.test(l);
}

/**
 * Filters selectable audio devices when hiding third-party endpoints,
 * while always preserving any device IDs currently assigned to the control.
 */
export function filterSelectableDevices(
  devices: AudioDeviceInfo[],
  hideThirdParty: boolean,
  preserveIds: Iterable<string | null | undefined> = []
): AudioDeviceInfo[] {
  if (!hideThirdParty) return devices;

  const preserved = new Set<string>();
  for (const id of preserveIds) {
    if (id && id.trim().length > 0) {
      preserved.add(id.toLowerCase());
    }
  }

  return devices.filter(
    (d) => !isThirdPartyAudioDevice(d.name) || preserved.has(d.id.toLowerCase())
  );
}
