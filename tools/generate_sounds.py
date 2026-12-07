#!/usr/bin/env python3
"""
Generates VoiceSpace's built-in sound effects and background beds.

Every sound here is synthesised from scratch by this script (sine waves, filtered noise and
envelopes), so they are original works with no third-party samples. See LICENSES.md.

    python3 tools/generate_sounds.py      # needs numpy and ffmpeg

Output: app/src/main/assets/sounds/<key>.flac, 48 kHz mono 16-bit. FLAC is lossless, so the
beds loop without the gap a lossy codec's padding would add.
"""
import os
import subprocess
import numpy as np

SR = 48_000
OUT = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "assets", "sounds")
rng = np.random.default_rng(20261207)  # fixed seed: the same files every run


def t_axis(seconds):
    return np.arange(int(SR * seconds)) / SR


def bandpass_noise(n, lo, hi):
    """White noise limited to lo..hi Hz (FFT brick-wall, fine for sound design)."""
    spec = np.fft.rfft(rng.standard_normal(n))
    f = np.fft.rfftfreq(n, 1 / SR)
    spec[(f < lo) | (f > hi)] = 0
    x = np.fft.irfft(spec, n)
    return x / (np.max(np.abs(x)) + 1e-12)


def place(dst, src, start):
    s = int(start * SR)
    end = min(len(dst), s + len(src))
    if s < len(dst):
        dst[s:end] += src[: end - s]


def peak_normalise(x, peak_db=-3.0):
    return x / (np.max(np.abs(x)) + 1e-12) * 10 ** (peak_db / 20)


def rms_normalise(x, rms_db=-20.0):
    return x / (np.sqrt(np.mean(x ** 2)) + 1e-12) * 10 ** (rms_db / 20)


def loop_wrap(x, loop_seconds):
    """Folds everything past the loop length back onto the start, so the loop is seamless."""
    n = int(SR * loop_seconds)
    out = x[:n].copy()
    tail = x[n:]
    out[: len(tail)] += tail[:n]
    return out


# ── effects ──────────────────────────────────────────────────────────────────────────────

def ding():
    t = t_axis(1.8)
    x = np.zeros_like(t)
    for ratio, amp, decay in [(1, 1.0, 2.2), (2.76, 0.5, 3.5), (5.40, 0.25, 5.0), (8.93, 0.12, 7.0)]:
        x += amp * np.sin(2 * np.pi * 880 * ratio * t) * np.exp(-decay * t)
    x *= np.minimum(1, t / 0.002)  # no click at the start
    return peak_normalise(x)


def clap():
    n = int(SR * 0.08)
    t = np.arange(n) / SR
    return bandpass_noise(n, 700, 4000) * np.exp(-t / 0.012)


def applause():
    dur = 3.5
    x = np.zeros(int(SR * dur))
    for _ in range(420):
        when = rng.beta(1.6, 2.4) * (dur - 0.1)   # builds up quickly, tails off
        place(x, clap() * rng.uniform(0.3, 1.0), when)
    t = t_axis(dur)
    x *= np.minimum(1, t / 0.15) * np.minimum(1, (dur - t) / 0.8)
    return peak_normalise(x)


def snare(level=1.0):
    n = int(SR * 0.18)
    t = np.arange(n) / SR
    body = np.sin(2 * np.pi * 190 * t) * np.exp(-t / 0.03)
    rattle = bandpass_noise(n, 1500, 9000) * np.exp(-t / 0.06)
    return level * (0.5 * body + 0.8 * rattle)


def cymbal(seconds=1.6):
    n = int(SR * seconds)
    t = np.arange(n) / SR
    return bandpass_noise(n, 4000, 16000) * np.exp(-t / (seconds / 4)) * np.minimum(1, t / 0.003)


def drum_roll():
    x = np.zeros(int(SR * 3.6))
    when, gap = 0.0, 0.11
    while when < 2.0:                     # hits get faster and louder
        place(x, snare(0.25 + 0.6 * when / 2.0), when)
        when += gap
        gap = max(0.035, gap * 0.95)
    place(x, snare(1.1), 2.05)
    place(x, cymbal(1.5) * 0.9, 2.05)
    return peak_normalise(x)


def tom(start_hz, end_hz, seconds=0.35):
    t = t_axis(seconds)
    freq = end_hz + (start_hz - end_hz) * np.exp(-t / 0.05)
    phase = 2 * np.pi * np.cumsum(freq) / SR
    return np.sin(phase) * np.exp(-t / 0.12)


def rimshot():
    x = np.zeros(int(SR * 2.0))
    place(x, tom(220, 160), 0.0)
    place(x, tom(170, 120), 0.2)
    place(x, cymbal(1.3) * 0.7, 0.5)
    place(x, snare(0.6), 0.5)
    return peak_normalise(x)


def whoosh():
    dur = 1.0
    n = int(SR * dur)
    t = np.arange(n) / SR
    noise = rng.standard_normal(n)
    # One-pole low-pass whose cutoff sweeps up and back down.
    cutoff = 300 + 5000 * np.sin(np.pi * t / dur) ** 2
    a = np.exp(-2 * np.pi * cutoff / SR)
    y = np.zeros(n)
    prev = 0.0
    for i in range(n):
        prev = (1 - a[i]) * noise[i] + a[i] * prev
        y[i] = prev
    return peak_normalise(y * np.sin(np.pi * t / dur) ** 1.5)


def boing():
    t = t_axis(0.9)
    freq = 140 + 260 * np.exp(-t * 3) * (1 + 0.35 * np.sin(2 * np.pi * 14 * t))
    phase = 2 * np.pi * np.cumsum(freq) / SR
    x = (np.sin(phase) + 0.3 * np.sin(2 * phase)) * np.exp(-t * 2.5) * np.minimum(1, t / 0.004)
    return peak_normalise(x)


def brass(freq, seconds, vibrato=True):
    t = t_axis(seconds)
    f = freq * (1 + (0.006 * np.sin(2 * np.pi * 5.5 * t) * np.minimum(1, t / 0.3) if vibrato else 0))
    phase = 2 * np.pi * np.cumsum(f) / SR
    x = sum(np.sin(h * phase) / h ** 1.2 for h in range(1, 9))   # bright, saw-like
    env = np.minimum(1, t / 0.03) * np.minimum(1, (seconds - t) / 0.25)
    return x * env


def tada():
    x = np.zeros(int(SR * 1.9))
    for f in (523.25, 659.25, 783.99):          # C major, short "ta"
        place(x, brass(f, 0.16, vibrato=False), 0.0)
    for f in (523.25, 659.25, 783.99, 1046.5):  # longer "da", an octave on top
        place(x, brass(f, 1.6), 0.2)
    return peak_normalise(x)


# ── beds (loops) ─────────────────────────────────────────────────────────────────────────

def pad_note(freq, seconds):
    t = t_axis(seconds)
    x = sum(np.sin(2 * np.pi * freq * d * t + rng.uniform(0, 6.28)) for d in (0.997, 1.0, 1.003))
    x += 0.3 * np.sin(2 * np.pi * freq * 2 * t)
    return x * np.sin(np.pi * t / seconds) ** 2      # slow swell in and out


def soft_pads():
    loop = 16.0
    chords = [(261.63, 329.63, 392.00), (220.00, 261.63, 329.63), (174.61, 220.00, 261.63), (196.00, 246.94, 293.66)]
    x = np.zeros(int(SR * (loop + 6)))
    for i, chord in enumerate(chords):
        for f in chord:
            place(x, pad_note(f, 6.0), i * 4.0 - 1.0 if i else 0.0)
            place(x, pad_note(f / 2, 6.0) * 0.5, i * 4.0 - 1.0 if i else 0.0)
    return rms_normalise(loop_wrap(x, loop))


def kick():
    t = t_axis(0.4)
    freq = 45 + 90 * np.exp(-t / 0.04)
    return np.sin(2 * np.pi * np.cumsum(freq) / SR) * np.exp(-t / 0.15)


def hat():
    n = int(SR * 0.05)
    return bandpass_noise(n, 7000, 15000) * np.exp(-np.arange(n) / SR / 0.012)


def keys_note(freq, seconds):
    t = t_axis(seconds)
    x = np.sin(2 * np.pi * freq * t) + 0.2 * np.sin(2 * np.pi * freq * 2 * t)
    return x * np.exp(-t / 1.2) * (1 + 0.25 * np.sin(2 * np.pi * 4 * t)) * np.minimum(1, t / 0.01)


def lofi_beat():
    bpm = 80
    beat = 60 / bpm
    loop = 8 * beat                     # two bars of 4/4
    x = np.zeros(int(SR * (loop + 3)))
    for b in range(8):
        if b % 4 in (0, 2):
            place(x, kick() * 0.9, b * beat)
        if b % 4 in (1, 3):
            place(x, snare(0.45), b * beat)
        for half in (0, 0.5):
            place(x, hat() * (0.25 if half else 0.35), (b + half) * beat + (0.03 if half else 0))  # a little swing
    for bar, chord in enumerate([(220.0, 261.63, 329.63, 392.0), (174.61, 220.0, 261.63, 329.63)]):
        for f in chord:
            place(x, keys_note(f, 3.0) * 0.35, bar * 4 * beat)
    return rms_normalise(loop_wrap(x, loop))


def rain():
    loop = 12.0
    n = int(SR * (loop + 1))
    # Pink-ish noise: white noise with a 1/f spectrum.
    spec = np.fft.rfft(rng.standard_normal(n))
    f = np.fft.rfftfreq(n, 1 / SR)
    spec /= np.sqrt(np.maximum(f, 20))
    spec[f > 9000] *= 0.3
    x = np.fft.irfft(spec, n)
    x /= np.max(np.abs(x))
    for _ in range(900):                  # individual drops
        place(x, bandpass_noise(int(SR * 0.01), 2000, 8000) * rng.uniform(0.05, 0.25), rng.uniform(0, loop + 0.5))
    # Seamless loop: crossfade the last second into the first.
    head, body = x[: SR], x[: int(SR * loop)].copy()
    tail = x[int(SR * loop): int(SR * loop) + SR]
    fade = np.linspace(0, 1, SR)
    body[:SR] = head * fade + tail * (1 - fade)
    return rms_normalise(body)


SOUNDS = {
    # effects
    "applause": applause, "ding": ding, "drum_roll": drum_roll, "rimshot": rimshot,
    "whoosh": whoosh, "boing": boing, "tada": tada,
    # beds
    "soft_pads": soft_pads, "lofi_beat": lofi_beat, "rain": rain,
}


def write_flac(name, x):
    pcm = (np.clip(x, -1, 1) * 32767).astype("<i2").tobytes()
    path = os.path.join(OUT, f"{name}.flac")
    subprocess.run(
        ["ffmpeg", "-loglevel", "error", "-y", "-f", "s16le", "-ar", str(SR), "-ac", "1", "-i", "-",
         "-c:a", "flac", "-compression_level", "12", path],
        input=pcm, check=True,
    )
    return path


if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    for key, make in SOUNDS.items():
        p = write_flac(key, make())
        print(f"{key:10s} {os.path.getsize(p) / 1024:7.1f} KB")
