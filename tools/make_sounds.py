#!/usr/bin/env python3
"""Generates the built-in alert chimes (original synthesized tones, released CC0).

Run from the repo root: python3 tools/make_sounds.py  -> app/src/main/res/raw/*.wav
Deterministic, so the APK stays reproducible.
"""
import math, struct, wave, os

RATE = 22050
OUT = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "res", "raw")

def chime(freq, dur=0.55, amp=0.85):
    n = int(RATE * dur)
    out = []
    for i in range(n):
        t = i / RATE
        env = min(1.0, t / 0.005) * math.exp(-t * 5.0)
        s = (math.sin(2 * math.pi * freq * t) + 0.45 * math.sin(2 * math.pi * freq * 2 * t)
             + 0.2 * math.sin(2 * math.pi * freq * 3 * t)) / 1.65
        out.append(amp * env * s)
    return out

def silence(d):
    return [0.0] * int(RATE * d)

def write(name, samples):
    os.makedirs(OUT, exist_ok=True)
    with wave.open(os.path.join(OUT, name), "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(RATE)
        w.writeframes(b"".join(struct.pack("<h", int(max(-1, min(1, x)) * 32767)) for x in samples))

# CPR cycle: high chimes. Epinephrine: lower, longer chimes, so the two clocks sound different.
write("cycle_pre.wav", chime(1046.5))
write("cycle_end.wav", chime(1046.5, 0.32) + silence(0.06) + chime(1318.5))
write("epi_amber.wav", chime(523.25, 0.8))
write("epi_red.wav", chime(523.25, 0.4) + silence(0.08) + chime(392.0, 0.8))

def beep(freq, dur=0.11, amp=0.8):
    n = int(RATE * dur)
    return [amp * min(1.0, i / 60, (n - i) / 60) * math.sin(2 * math.pi * freq * i / RATE) for i in range(n)]

# CPR paused 10 s or longer: short, sharp double beep, unlike the chimes.
write("pause_beep.wav", beep(1760.0) + silence(0.07) + beep(1760.0))
