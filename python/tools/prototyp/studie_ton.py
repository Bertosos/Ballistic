"""Studie: Was bringt der Schlagton? Gemessen an den eigenen Prüfdaten (Ergebnis: docs/RECHERCHE_OPEN_SOURCE.md, Nachtrag).

1. Zeit: Lautester Anstieg (1,5 bis 6 kHz) um jeden markierten Aufschlag. Streut er wenig um einen festen Versatz, taugt er als Trefferzeit.
2. Filter: Ist der Ton bei echten Schlägen stärker als bei gemeldeten, die keine sind ("keiner" in halle_*_schlagart.json)?

Aufruf: studie_ton.py halle_9min ton.wav   (Ton vorher als 16 kHz mono ablegen: ffmpeg -i video.mp4 -vn -ac 1 -ar 16000 ton.wav)
Braucht numpy und scipy."""
import json, sys, wave
from pathlib import Path

import numpy as np
from scipy.signal import butter, sosfilt

SR, HOP = 16000, 32  # 2 ms je Schritt
SEARCH = 0.35  # s um den Aufschlag im Bild
DATA = Path(__file__).parent / "pruefdaten"


def onset(x, lo=1500, hi=6000):
    """Anstieg der Lautstärke [dB] gegenüber den 20 ms davor, je 2 ms."""
    y = sosfilt(butter(4, [lo, hi], "bandpass", fs=SR, output="sos"), x)
    n = len(y) // HOP
    s = np.convolve(10 * np.log10((y[: n * HOP].reshape(n, HOP) ** 2).mean(1) + 1e-10), np.ones(3) / 3, "same")
    c = np.cumsum(np.r_[0, s])
    return np.maximum(s - np.r_[np.full(10, s[:10].mean()), (c[10:-1] - c[:-11]) / 10], 0)


def peak(o, t, w):
    """Stärkster Anstieg in t +- w: (dB, Abstand zu t in s)."""
    a = max(0, round((t - w) * SR / HOP))
    s = o[a : round((t + w) * SR / HOP) + 1]
    return float(s.max()), (a + int(s.argmax())) * HOP / SR - t


def auc(a, b):
    return float(np.mean([(b < q).mean() + 0.5 * (b == q).mean() for q in a]))


def main():
    name, wav = sys.argv[1], wave.open(sys.argv[2])
    assert (wav.getframerate(), wav.getnchannels(), wav.getsampwidth()) == (SR, 1, 2), "16 kHz, mono, 16 Bit"
    o = onset(np.frombuffer(wav.readframes(wav.getnframes()), np.int16) / 32768)
    a, b = (json.loads((DATA / f"{name}_{k}.json").read_text(encoding="utf-8")) for k in ("aufschlaege", "schlagart"))
    shift = {}
    for side in ("near", "far"):
        d = np.array([peak(o, s["frame"] / a["fps"], SEARCH)[1] for s in a["serves"] if s["player"] == side])
        shift[side] = m = float(np.median(d))
        print(f"Aufschläge {side:4s}: {len(d):2d}, Ton nach Bild {1000 * m:+.0f} ms, Streuung (MAD) {1000 * np.median(abs(d - m)):.0f} ms, "
              f"{(abs(d - m) <= 0.05).sum()} davon <= 50 ms daneben")
    print(f"Unterschied hinten - vorn {1000 * (shift['far'] - shift['near']):.0f} ms, Schall über 23,77 m: {23770 / 343:.0f} ms")
    for w in (0.1, 0.2):
        r, f = (np.array([peak(o, s["frame"] / b["fps"] + shift["near" if s["seite"] == "vorn" else "far"], w)[0] for s in b["schlaege"]
                          if (s["art"] == "keiner") == fake and s["art"] != "unklar"]) for fake in (False, True))
        print(f"Filter +-{1000 * w:.0f} ms: echte Schläge {np.median(r):.0f} dB (n={len(r)}), keine {np.median(f):.0f} dB (n={len(f)}), AUC {auc(r, f):.2f}")


if __name__ == "__main__":
    main()
