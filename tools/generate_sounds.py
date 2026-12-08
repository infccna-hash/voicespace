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
import sys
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


# ── Library expansion (Rift redesign). Added after the originals so their output is unchanged.

def lowpass(x, hz):
    """FFT brick-wall low-pass (fine for sound design)."""
    spec = np.fft.rfft(x)
    spec[np.fft.rfftfreq(len(x), 1 / SR) > hz] = 0
    return np.fft.irfft(spec, len(x))


def deep_space_drone():
    loop = 16.0
    t = t_axis(loop)
    x = np.zeros_like(t)
    for f, a in [(55.0, 0.5), (55.4, 0.4), (82.4, 0.3), (110.2, 0.15), (164.8, 0.08)]:
        # Whole-number cycles per loop keep it seamless.
        f = round(f * loop) / loop
        x += a * np.sin(2 * np.pi * f * t)
    swell = 0.6 + 0.4 * np.sin(2 * np.pi * t / loop)
    air = bandpass_noise(len(t), 300, 1400) * 0.05 * (0.5 + 0.5 * np.sin(2 * np.pi * 2 * t / loop))
    return rms_normalise(x * swell + air, -22)


def nebula_pads():
    loop = 16.0
    chords = [(220.0, 329.63, 440.0, 523.25), (174.61, 261.63, 349.23, 440.0),
              (196.0, 293.66, 392.0, 493.88), (164.81, 246.94, 329.63, 415.30)]
    x = np.zeros(int(SR * (loop + 6)))
    for i, chord in enumerate(chords):
        for f in chord:
            place(x, pad_note(f, 6.0) * 0.8, i * 4.0)
            place(x, pad_note(f * 2, 6.0) * 0.15, i * 4.0 + 0.5)  # shimmer an octave up
    return rms_normalise(loop_wrap(x, loop), -21)


def ocean_waves():
    loop = 14.0
    n = int(SR * loop)
    t = t_axis(loop)
    x = np.zeros(n)
    for start, length in [(0.0, 7.0), (7.0, 7.0)]:
        wave = bandpass_noise(int(SR * 9), 80, 3500)
        k = np.linspace(0, 1, len(wave))
        env = np.sin(np.pi * k) ** 2 * np.exp(-2.5 * k)
        place(x, wave * env, start)
    x = loop_wrap(np.concatenate([x, np.zeros(SR * 3)]), loop)[:n]
    return rms_normalise(x + bandpass_noise(n, 100, 800) * 0.02 * (1 + 0 * t), -22)


def night_forest():
    loop = 12.0
    n = int(SR * loop)
    x = bandpass_noise(n, 150, 900) * 0.03  # soft wind
    t = np.arange(int(SR * 0.05)) / SR
    chirp = np.sin(2 * np.pi * 4600 * t) * np.sin(np.pi * t / 0.05) ** 2
    for k in range(int(loop * 2.2)):
        start = k / 2.2 + rng.uniform(-0.05, 0.05)
        for j in range(3):  # cricket: three quick pulses
            place(x, chirp * rng.uniform(0.08, 0.16), (start + j * 0.07) % (loop - 0.3))
    return rms_normalise(x, -24)


def saw(freq, seconds):
    t = t_axis(seconds)
    y = sum(np.sin(2 * np.pi * freq * k * t) / k for k in range(1, 12))
    return y * np.exp(-3 * t / seconds)


def synthwave():
    bpm = 96
    beat = 60 / bpm
    loop = beat * 16
    x = np.zeros(int(SR * (loop + 2)))
    for b in range(16):
        place(x, kick() * 0.9, b * beat if b % 2 == 0 else b * beat)
        if b % 4 == 2:
            place(x, snare(0.5), b * beat)
        place(x, hat() * 0.25, b * beat + beat / 2)
    bass = [55.0, 55.0, 65.41, 49.0]
    for bar in range(4):
        for e in range(8):
            place(x, lowpass(saw(bass[bar] * (2 if e % 2 else 1), beat / 2), 900) * 0.25, bar * 4 * beat + e * beat / 2)
    return rms_normalise(loop_wrap(x, loop), -20)


def heartbeat():
    bpm = 66
    beat = 60 / bpm
    loop = beat * 8
    x = np.zeros(int(SR * (loop + 1)))
    t = t_axis(0.18)
    thump = np.sin(2 * np.pi * 55 * t) * np.exp(-t * 28)
    for b in range(8):
        place(x, thump, b * beat)
        place(x, thump * 0.6, b * beat + 0.28)
    return rms_normalise(loop_wrap(x, loop), -22)


def wind():
    loop = 12.0
    n = int(SR * loop)
    t = t_axis(loop)
    x = np.zeros(n)
    for lo, hi, rate, a in [(200, 700, 1, 0.6), (500, 1600, 2, 0.35), (1200, 3000, 3, 0.15)]:
        x += bandpass_noise(n, lo, hi) * a * (0.55 + 0.45 * np.sin(2 * np.pi * rate * t / loop + lo))
    return rms_normalise(x, -23)


def fade_out(x, seconds=0.03):
    n = min(len(x), int(SR * seconds))
    x = x.copy()
    x[-n:] *= np.linspace(1, 0, n) ** 2
    return x


def laser():
    t = t_axis(0.45)
    f = 2400 * np.exp(-t * 6) + 180
    return peak_normalise(fade_out(np.sin(2 * np.pi * np.cumsum(f) / SR) * np.exp(-t * 5)))


def sparkle():
    x = np.zeros(int(SR * 1.6))
    t = t_axis(0.5)
    for k in range(9):
        f = rng.uniform(2500, 6000)
        place(x, np.sin(2 * np.pi * f * t) * np.exp(-t * 12) * rng.uniform(0.3, 1), k * 0.12 + rng.uniform(0, 0.05))
    return peak_normalise(x)


def portal():
    """Signature sound: a rising, shimmering sweep that opens and snaps shut."""
    seconds = 1.8
    t = t_axis(seconds)
    f = 120 * (2 ** (t / seconds * 4))           # four octaves up
    tone = np.sin(2 * np.pi * np.cumsum(f) / SR) + 0.5 * np.sin(2 * np.pi * np.cumsum(f * 1.5) / SR)
    shimmer = bandpass_noise(len(t), 2000, 9000) * (t / seconds) ** 2
    env = np.sin(np.pi * np.clip(t / seconds, 0, 1)) ** 0.7
    wobble = 1 + 0.3 * np.sin(2 * np.pi * 9 * t)
    return peak_normalise((tone * 0.6 + shimmer * 0.5) * env * wobble)


def riser():
    seconds = 3.0
    t = t_axis(seconds)
    f = 200 * (2 ** (t / seconds * 3))
    tone = np.sin(2 * np.pi * np.cumsum(f) / SR)
    noise = bandpass_noise(len(t), 1000, 8000)
    env = (t / seconds) ** 2
    return peak_normalise(fade_out((tone * 0.5 + noise * 0.4) * env, 0.08))


def impact():
    t = t_axis(2.0)
    boom = np.sin(2 * np.pi * (45 + 60 * np.exp(-t * 8)) * t) * np.exp(-t * 2.2)
    crack = bandpass_noise(len(t), 500, 6000) * np.exp(-t * 18) * 0.5
    return peak_normalise(fade_out(boom + crack, 0.2))


SOUNDS.update({
    # effects
    "portal": portal, "laser": laser, "sparkle": sparkle, "riser": riser, "impact": impact,
    # beds
    "deep_space_drone": deep_space_drone, "nebula_pads": nebula_pads, "ocean_waves": ocean_waves,
    "night_forest": night_forest, "wind": wind, "synthwave": synthwave, "heartbeat": heartbeat,
})


# ── Ambience beds and the airhorn (backlog: Scenes, Ambience lane). Appended so earlier files don't change.

def cafe():
    loop = 14.0
    n = int(SR * loop)
    x = bandpass_noise(n, 200, 2500) * 0.08                # room murmur
    t = t_axis(loop)
    x *= 0.8 + 0.2 * np.sin(2 * np.pi * 3 * t / loop)
    for k in range(int(loop * 1.3)):                       # cups and spoons
        tt = t_axis(0.12)
        f = rng.uniform(2200, 5200)
        clink = np.sin(2 * np.pi * f * tt) * np.exp(-tt * 45) * rng.uniform(0.05, 0.14)
        place(x, clink, rng.uniform(0, loop - 0.2))
    for k in range(int(loop * 0.6)):                       # distant voices (formant blobs)
        d = rng.uniform(0.4, 1.2)
        tt = t_axis(d)
        f0 = rng.uniform(110, 220)
        v = sum(np.sin(2 * np.pi * f0 * h * tt) / h for h in range(1, 8))
        v = lowpass(v, 1200) * np.sin(np.pi * tt / d) ** 2 * 0.02
        place(x, v, rng.uniform(0, loop - d))
    return rms_normalise(loop_wrap(np.concatenate([x, np.zeros(SR * 2)]), loop)[:n], -24)


def city():
    loop = 16.0
    n = int(SR * loop)
    t = t_axis(loop)
    x = lowpass(bandpass_noise(n, 40, 900), 700) * 0.5      # traffic rumble
    x *= 0.7 + 0.3 * np.sin(2 * np.pi * 2 * t / loop)
    for k in range(3):                                     # passing cars
        d = rng.uniform(3, 5)
        tt = t_axis(d)
        car = bandpass_noise(len(tt), 80, 1500) * np.sin(np.pi * tt / d) ** 3 * 0.6
        place(x, car, rng.uniform(0, loop - d))
    tt = t_axis(0.5)
    horn = sum(np.sin(2 * np.pi * 420 * h * tt) / h for h in range(1, 6)) * np.sin(np.pi * tt / 0.5) * 0.04
    place(x, horn, loop * 0.62)
    return rms_normalise(loop_wrap(np.concatenate([x, np.zeros(SR * 6)]), loop)[:n], -24)


def fireplace():
    loop = 12.0
    n = int(SR * loop)
    t = t_axis(loop)
    x = lowpass(bandpass_noise(n, 60, 1200), 900) * 0.4 * (0.8 + 0.2 * np.sin(2 * np.pi * 2 * t / loop))
    for k in range(int(loop * 9)):                         # crackles
        tt = t_axis(0.02)
        c = bandpass_noise(len(tt), 1500, 8000) * np.exp(-tt * 300) * rng.uniform(0.1, 0.6)
        place(x, c, rng.uniform(0, loop - 0.03))
    return rms_normalise(x, -25)


def space_hum():
    loop = 16.0
    t = t_axis(loop)
    x = np.zeros_like(t)
    for f, a in [(41.0, 0.5), (61.6, 0.3), (82.2, 0.2), (123.1, 0.08)]:
        f = round(f * loop) / loop
        x += a * np.sin(2 * np.pi * f * t + 0.3 * np.sin(2 * np.pi * t / loop))
    x += bandpass_noise(len(t), 2000, 6000) * 0.01 * (0.5 + 0.5 * np.sin(2 * np.pi * 4 * t / loop))
    return rms_normalise(x, -26)


def airhorn():
    seconds = 1.4
    x = np.zeros(int(SR * seconds))
    for start, d in [(0.0, 0.18), (0.24, 0.18), (0.48, 0.85)]:
        tt = t_axis(d)
        f = 440 * (1 + 0.02 * np.sin(2 * np.pi * 6 * tt))
        ph = 2 * np.pi * np.cumsum(f) / SR
        tone = sum(np.sin(h * ph) / h for h in range(1, 14)) + 0.6 * sum(np.sin(h * ph * 1.26) / h for h in range(1, 10))
        env = np.minimum(1, tt / 0.01) * np.minimum(1, (d - tt) / 0.04)
        place(x, np.tanh(tone * 0.8) * env, start)
    return peak_normalise(fade_out(x))


SOUNDS.update({
    "airhorn": airhorn,
    "cafe": cafe, "city": city, "fireplace": fireplace, "space_hum": space_hum,
})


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
    only = set(sys.argv[1:])
    for key, make in SOUNDS.items():
        out = make()  # always run, so the random stream stays the same for every file
        if only and key not in only:
            continue
        p = write_flac(key, out)
        print(f"{key:10s} {os.path.getsize(p) / 1024:7.1f} KB")
