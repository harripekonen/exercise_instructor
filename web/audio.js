// Synthesized Web Audio chimes, Android haptics, and Screen Wake Lock helper

let audioCtx = null;
let wakeLockSentinel = null;

function ensureAudioContext() {
  if (!audioCtx && (window.AudioContext || window.webkitAudioContext)) {
    const Ctx = window.AudioContext || window.webkitAudioContext;
    audioCtx = new Ctx();
  }
  if (audioCtx && audioCtx.state === "suspended") {
    audioCtx.resume().catch(() => {});
  }
  return audioCtx;
}

function playTone(freq, durationSec, delaySec = 0, volume = 0.16, type = "sine") {
  const ctx = ensureAudioContext();
  if (!ctx) return;
  try {
    const now = ctx.currentTime + delaySec;
    const osc = ctx.createOscillator();
    const gain = ctx.createGain();
    osc.type = type;
    osc.frequency.setValueAtTime(freq, now);
    gain.gain.setValueAtTime(0.0001, now);
    gain.gain.exponentialRampToValueAtTime(volume, now + 0.02);
    gain.gain.exponentialRampToValueAtTime(0.0001, now + durationSec);
    osc.connect(gain);
    gain.connect(ctx.destination);
    osc.start(now);
    osc.stop(now + durationSec + 0.03);
  } catch {
    // Ignore autoplay blocks
  }
}

function vibrate(pattern) {
  if (navigator.vibrate) {
    try {
      navigator.vibrate(pattern);
    } catch {
      // Ignore
    }
  }
}

export function cueStart(sound, vib) {
  if (sound) playTone(587.33, 0.18);
  if (vib) vibrate([80]);
}

export function cueSwitchSides(sound, vib) {
  if (sound) {
    playTone(659.25, 0.15, 0);
    playTone(880.0, 0.22, 0.17);
  }
  if (vib) vibrate([120, 80, 160]);
}

export function cueCountdownTick(sound, vib) {
  if (sound) playTone(523.25, 0.08, 0, 0.10);
  if (vib) vibrate([35]);
}

export function cueComplete(sound, vib) {
  if (sound) {
    playTone(523.25, 0.16, 0);
    playTone(659.25, 0.16, 0.14);
    playTone(783.99, 0.30, 0.28);
  }
  if (vib) vibrate([100, 70, 180]);
}

export function cueBreakReminder(sound, vib) {
  if (sound) {
    playTone(587.33, 0.18, 0, 0.18);
    playTone(783.99, 0.25, 0.20, 0.18);
  }
  if (vib) vibrate([150, 100, 150]);
}

export async function acquireWakeLock() {
  if (!("wakeLock" in navigator) || wakeLockSentinel) return;
  try {
    wakeLockSentinel = await navigator.wakeLock.request("screen");
    wakeLockSentinel.addEventListener("release", () => {
      wakeLockSentinel = null;
    });
  } catch {
    // Unsupported or denied
  }
}

export async function releaseWakeLock() {
  if (!wakeLockSentinel) return;
  try {
    await wakeLockSentinel.release();
  } catch {
    // Ignore
  } finally {
    wakeLockSentinel = null;
  }
}
