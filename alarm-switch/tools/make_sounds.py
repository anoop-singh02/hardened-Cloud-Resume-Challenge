"""Builds the three alarm sounds in app/src/main/res/raw from nothing but arithmetic.

    python3 tools/make_sounds.py      (needs numpy, and ffmpeg with libvorbis)

marimba  a slow pentatonic tune, for alarms that should be gentle
bell     two struck bells, clear without being harsh
horn     a 520 Hz square wave. In sleep studies a low square wave near 520 Hz woke
         people at lower volumes than high beeps did. The rhythm avoids the
         three-pulse pattern reserved for fire alarms.
"""
import pathlib
import subprocess
import numpy as np

RATE = 44100
OUT = pathlib.Path(__file__).resolve().parent.parent / "app/src/main/res/raw"


def note(name):
    step = {"C": -9, "D": -7, "E": -5, "F": -4, "G": -2, "A": 0, "B": 2}[name[0]]
    return 440 * 2 ** (step / 12 + int(name[-1]) - 4)


def place(track, sound, start):
    """Adds a sound, wrapping its tail round to the start so the loop has no seam."""
    i = np.arange(len(sound)) + int(start * RATE)
    np.add.at(track, i % len(track), sound)


def strike(freq, partials, seconds, attack=0.003):
    t = np.arange(int(seconds * RATE)) / RATE
    out = sum(a * np.exp(-t / d) * np.sin(2 * np.pi * freq * r * t) for r, a, d in partials)
    out *= np.clip(t / attack, 0, 1)
    return out * np.clip((seconds - t) / 0.02, 0, 1)


def room(track, mix=0.18):
    """A few soft echoes, wrapped like the notes."""
    wet = sum(g * np.roll(track, int(d * RATE)) for d, g in ((.031, .6), (.047, .5), (.071, .4), (.113, .3), (.167, .2)))
    return track + mix * wet


def finish(track, name, drive, peak=0.89):
    track = track / np.max(np.abs(track))
    track = np.tanh(drive * track) / np.tanh(drive)  # raises the quiet parts, rounds the peaks
    pcm = (track * peak * 32767).astype("<i2").tobytes()
    subprocess.run(
        ["ffmpeg", "-y", "-loglevel", "error", "-f", "s16le", "-ar", str(RATE), "-ac", "1", "-i", "-",
         "-c:a", "libvorbis", "-q:a", "5", "-fflags", "+bitexact", "-flags:a", "+bitexact",
         "-metadata", "ANDROID_LOOP=true", str(OUT / f"{name}.ogg")], input=pcm, check=True)


def marimba():
    beat = 0.30
    tune = [("C5", 0), ("G5", 2), ("E5", 3), ("A5", 5), ("G5", 7),
            ("E5", 8), ("G5", 10), ("D5", 11), ("E5", 13), ("C5", 15),
            ("A4", 16), ("E5", 18), ("C5", 19), ("G5", 21), ("E5", 23),
            ("G4", 24), ("D5", 26), ("E5", 27), ("G5", 29)]
    low = [("C4", 0), ("G4", 6), ("C4", 8), ("G4", 14), ("A4", 16), ("E4", 22), ("G4", 24), ("D4", 30)]
    track = np.zeros(int(32 * beat * RATE))
    bar = [(1, 1, .42), (3.98, .30, .11), (9.9, .07, .035)]  # a marimba bar is tuned 1 : 4 : 10
    for n, b in tune:
        place(track, strike(note(n), bar, 1.6), b * beat)
    for n, b in low:
        place(track, 0.42 * strike(note(n), bar, 1.8), b * beat)
    finish(room(track, 0.24), "marimba", drive=1.0)


def bell():
    metal = [(.5, .30, 1.5), (1, 1, 1.05), (1.19, .45, .8), (1.5, .35, .6), (2, .55, .5), (2.51, .28, .34), (3.01, .2, .22), (4.1, .1, .12)]
    track = np.zeros(int(3.6 * RATE))
    for start, freq, level in ((0, 784, 1), (.42, 622, .9), (1.8, 784, 1), (2.22, 622, .9)):
        place(track, level * strike(freq, metal, 2.6, attack=.0015), start)
    finish(room(track, 0.12), "bell", drive=2.0)


def horn():
    def blast(freq, seconds):
        t = np.arange(int(seconds * RATE)) / RATE
        odd = [k for k in range(1, 40, 2) if k * freq < 9000]  # a square wave without aliasing
        wave = sum(np.sin(2 * np.pi * k * freq * t) / k for k in odd)
        return wave * np.clip(t / .006, 0, 1) * np.clip((seconds - t) / .012, 0, 1)

    track = np.zeros(int(3.0 * RATE))
    for start, freq, seconds in ((0, 520, .14), (.22, 520, .14), (.44, 520, .58),
                                 (1.50, 415, .14), (1.72, 415, .14), (1.94, 520, .58)):
        place(track, blast(freq, seconds), start)
    finish(track, "horn", drive=1.4, peak=.82)


if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    marimba(), bell(), horn()
