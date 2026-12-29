"""Synthesises the app's three sounds into res/raw (no recordings used)."""
import math, random, struct, wave
from pathlib import Path

RATE = 44100
OUT = Path(__file__).resolve().parent / "res/raw"

def bandpass(x, freq, q):
    w = 2 * math.pi * freq / RATE
    a = math.sin(w) / (2 * q)
    b0, a0, a1, a2 = a, 1 + a, -2 * math.cos(w), 1 - a
    x1 = x2 = y1 = y2 = 0.0
    out = []
    for v in x:
        y = (b0 * (v - x2) - a1 * y1 - a2 * y2) / a0
        x2, x1, y2, y1 = x1, v, y1, y
        out.append(y)
    return out

def add(buf, at, part, level):
    peak = max(map(abs, part))
    start = int(at * RATE)
    for i, v in enumerate(part[:len(buf) - start]):
        buf[start + i] += level * v / peak

def click(buf, at, level, freq=2600, body=900, ms=2.5):
    """Dry plastic/metal click: a few milliseconds of noise with a little body, no ringing."""
    n = int(.03 * RATE)
    burst = [random.gauss(0, 1) * math.exp(-i / RATE * 1000 / ms) for i in range(n)]
    add(buf, at, bandpass(burst, freq, 1.1), level)
    add(buf, at, bandpass(burst, body, 1.6), level * .5)

def servo(buf, at, length, level, low, high, settle):
    """Robot joint: a buzzy motor tone that spins up, holds, then slows, with gear grit on top."""
    n, phase, raw = int(length * RATE), 0.0, []
    for i in range(n):
        x = i / n
        if x < .3: f = low + (high - low) * math.sin(math.pi / 2 * x / .3)
        elif x < .75: f = high
        else: f = high + (settle - high) * ((x - .75) / .25) ** 1.5
        f *= 1 + .012 * math.sin(2 * math.pi * 38 * i / RATE)        # slight wobble of a loaded motor
        phase += f / RATE
        tone = sum(math.sin(2 * math.pi * phase * k) / k ** .8 for k in range(1, 9))
        teeth = .65 + .35 * math.sin(2 * math.pi * phase / 6)          # gear teeth passing
        swell = min(1, x * 12, (1 - x) * 14)
        raw.append((tone * teeth + random.gauss(0, .5)) * swell)
    add(buf, at, bandpass(raw, 1500, .7), level)
    add(buf, at, bandpass(raw, 3200, 1.2), level * .35)

def ding(buf, at, level, freq, ms):
    """Small bell: a clear tone with a few quieter, faster-fading overtones."""
    partials = [(1, 1, 1), (2.0, .35, .6), (3.01, .2, .35), (4.2, .1, .2)]
    part = []
    for i in range(len(buf) - int(at * RATE)):
        t = i / RATE
        part.append(min(1, t * 700) * sum(a * math.sin(2 * math.pi * freq * k * t) * math.exp(-t * 1000 / (ms * d))
                                          for k, a, d in partials))
    fade = int(.03 * RATE)
    for i in range(fade):
        part[-1 - i] *= i / fade
    add(buf, at, part, level)

def thunk(buf, at, level, freqs, decay, knock, knock_ms):
    """Dull knock: low filtered noise with a short body, so it lands without a musical note."""
    n = int(.12 * RATE)
    noise = [random.gauss(0, 1) * math.exp(-i / RATE * 1000 / knock_ms) for i in range(n)]
    add(buf, at, bandpass(noise, knock, .8), level * .8)
    body = [sum(a * math.sin(2 * math.pi * f * i / RATE) for f, a in freqs) * math.exp(-i / RATE * 1000 / decay)
            * min(1, i / 40) for i in range(n)]
    add(buf, at, body, level * .7)

def save(name, seconds, *parts):
    random.seed(3)
    buf = [0.0] * int(seconds * RATE)
    for make, *args in parts:
        make(buf, *args)
    peak = max(map(abs, buf))
    OUT.mkdir(exist_ok=True)
    with wave.open(str(OUT / name), "wb") as w:
        w.setparams((1, 2, RATE, 0, "NONE", ""))
        w.writeframes(b"".join(struct.pack("<h", int(v / peak * 30000)) for v in buf))

# An easier gear: rising robot whir, then two clicks 0.12 s apart.
save("shift.wav", .38, (servo, 0, .18, .4, 320, 820, 520),
     (click, .185, .8, 2600, 900, 3), (click, .185 + .12, 1, 2000, 750, 3.5))
# A harder gear: falling whir, then a light click and a small thunk, like a chain dropping to the next cog.
save("harder.wav", .34, (servo, 0, .18, .4, 820, 480, 260),
     (click, .185, .45, 2400, 900, 3), (thunk, .215, 1, [(260, 1), (410, .6)], 13, 650, 8))
# The lowest or highest gear: a single ding.
save("limit.wav", .70, (ding, 0, 1, 2100, 160))
