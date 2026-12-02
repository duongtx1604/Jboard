#!/usr/bin/env python3
"""Synthesizes the optional key-sound packs (Soft, Typewriter, Mechanical, Bubble) into
app/src/main/res/raw. Original sounds made from noise and sine waves, no samples.
Run: python3 tools/make_key_sounds.py"""
import math, random, struct, wave
from pathlib import Path

SR = 44100
OUT = Path(__file__).resolve().parent.parent / "app/src/main/res/raw"
rnd = random.Random(7)


def env(t, attack, decay):
    return (t / attack if t < attack else math.exp(-(t - attack) / decay))


def noise():
    return rnd.uniform(-1, 1)


def lowpass(xs, a):
    y, out = 0.0, []
    for x in xs:
        y += a * (x - y); out.append(y)
    return out


def highpass(xs, a):
    lp = lowpass(xs, a)
    return [x - l for x, l in zip(xs, lp)]


def write(name, xs, gain=0.9):
    peak = max(1e-9, max(abs(x) for x in xs))
    fade = int(0.004 * SR)
    data = []
    for i, x in enumerate(xs):
        f = min(1.0, (len(xs) - i) / fade)
        data.append(int(max(-1, min(1, x / peak * gain * f)) * 32767))
    with wave.open(str(OUT / f"{name}.wav"), "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(SR)
        w.writeframes(b"".join(struct.pack("<h", v) for v in data))


def soft(kind):
    n = int((0.05 if kind != "return" else 0.07) * SR)
    f = {"click": 170, "delete": 140, "return": 120}[kind]
    thump = [math.sin(2 * math.pi * f * i / SR) * env(i / SR, 0.001, 0.012) for i in range(n)]
    tap = lowpass([noise() * env(i / SR, 0.0005, 0.004) for i in range(n)], 0.12)
    return [a * 0.8 + b * 1.6 for a, b in zip(thump, tap)], 0.55


def typewriter(kind):
    n = int((0.06 if kind != "return" else 0.45) * SR)
    click = highpass([noise() * env(i / SR, 0.0002, 0.003) for i in range(n)], 0.25)
    ring = [math.sin(2 * math.pi * 2600 * i / SR) * env(i / SR, 0.0003, 0.010) * 0.5 for i in range(n)]
    clack = [0.0] * n
    o = int(0.008 * SR)
    for i in range(n - o):
        clack[i + o] = lowpass_val = math.sin(2 * math.pi * 420 * i / SR) * env(i / SR, 0.0005, 0.010) * 0.6
    xs = [a + b + c for a, b, c in zip(click, ring, clack)]
    if kind == "delete":
        xs = [x * (0.8 if i < n else 0) for i, x in enumerate(xs)]
    if kind == "return":  # carriage-return bell
        xs = [x + math.sin(2 * math.pi * 1760 * i / SR) * env(i / SR, 0.002, 0.12) * 0.7 +
              math.sin(2 * math.pi * 3520 * i / SR) * env(i / SR, 0.002, 0.06) * 0.2 for i, x in enumerate(xs)]
    return xs, 0.85


def mechanical(kind):
    n = int(0.07 * SR)
    hi = {"click": 1300, "delete": 1100, "return": 950}[kind]
    xs = []
    for i in range(n):
        t = i / SR
        a = highpass_v = noise() * env(t, 0.0002, 0.002)
        b = math.sin(2 * math.pi * hi * t) * env(t, 0.0003, 0.006) * 0.7
        t2 = t - 0.014
        c = (noise() * 0.6 + math.sin(2 * math.pi * 260 * t2)) * env(t2, 0.0005, 0.012) * 0.8 if t2 > 0 else 0
        xs.append(a + b + c)
    return highpass(xs, 0.02), 0.8


def bubble(kind):
    n = int(0.06 * SR)
    f0, f1 = {"click": (650, 1250), "delete": (500, 900), "return": (800, 1600)}[kind]
    xs, ph = [], 0.0
    for i in range(n):
        t = i / SR
        f = f0 + (f1 - f0) * min(1, t / 0.03)
        ph += 2 * math.pi * f / SR
        xs.append(math.sin(ph) * env(t, 0.002, 0.014))
    return xs, 0.6


for pack, fn in [("soft", soft), ("typewriter", typewriter), ("mechanical", mechanical), ("bubble", bubble)]:
    for kind in ["click", "delete", "return"]:
        xs, g = fn(kind)
        write(f"sp_{pack}_{kind}", xs, g)
print("ok")
