#!/usr/bin/env python3
"""Vorschläge für mehr Einzelheiten in der Animation zu knappen Bällen, dem Nutzer am 28.12.2026 gezeigt. Die App zeichnet noch Stufe 0.

    python tools/prototyp/platz_vorschlag.py "Messdaten match.zip" 260.68 vorschlag.png

Stufe 1: Netz mit Maschen, Band, Mittelgurt und Pfosten. 2: dazu Wände und Himmel. 3: dazu Schiedsrichterstuhl und Bänke. Alles ist je Bildpunkt
gerechnet (Sehstrahl gegen Ebenen und Quader), so wie es der Shader in Platzzeichner.kt auch könnte. Die Farben des Platzes sind fest."""
import sys

import cv2
import numpy as np

import knapper_ball as K
from ballistic import closeup  # knapper_ball kennt den Weg dorthin

W, H = K.W, K.H
PFOSTEN, WAND_Y, WAND_X, WAND_H = 6.4, 18.3, 9.6, 3.0  # m


def HOCH(x):
    return 0.914 + 0.156 * np.minimum(np.abs(x) / 6.4, 1)


class Platz(K.Scene):
    stufe = 0

    def _real_frames(self, video, first):
        return {i: None for i in range(max(0, first), self.last + 1)}

    def _colours(self):
        self.inside, self.outside, self.clay, self.grain = np.array([74, 128, 96.0]), np.array([52, 96, 74.0]), False, (1.5, 2, 4.5)

    def strahlen(self, s):
        uu, vv = np.meshgrid(np.arange(W) + 0.5, np.arange(H) + 0.5)
        uv = self.lens(s.lens).undistort(np.stack([uu, vv], -1) * self.scale) - [self.cam.width / 2, self.cam.height / 2]
        return np.concatenate([uv / self.f, np.ones((H, W, 1))], -1) @ s.R

    def deck(self, abstand, fuss): return np.clip(0.5 - abstand / np.maximum(fuss, 1e-4), 0, 1)

    def ebene(self, d, C, achse, wo):
        """Schnitt mit der Ebene Achse = wo: Weite, Punkt, Bildpunktmaß darauf"""
        n = d[..., achse]; t = np.where(np.abs(n) > 1e-6, (wo - C[achse]) / np.where(np.abs(n) > 1e-6, n, 1), -1.0)
        t = np.where(t > 0.05, t, np.inf); return t

    def quader(self, d, C, lo, hi):
        with np.errstate(divide='ignore', invalid='ignore'):
            a = (np.array(lo) - C) / d; b = (np.array(hi) - C) / d
        n, f = np.minimum(a, b), np.maximum(a, b); tn, tf = n.max(-1), f.min(-1)
        return np.where((tn < tf) & (tn > 0.05), tn, np.inf), n.argmax(-1)

    def szene(self, s):
        if self.stufe == 0: return self.net(self.ground(s), s)
        C, d = np.asarray(s.C, float), self.strahlen(s)
        mass = np.linalg.norm(d, axis=-1) * self.scale / self.f  # Bildpunkt je Meter Weite, quer zum Strahl
        B = self.ground(s)
        boden = np.where(d[..., 2] < -1e-4, -C[2] / np.minimum(d[..., 2], -1e-4), np.inf)
        X, Y = C[0] + np.where(np.isfinite(boden), boden, 0) * d[..., 0], C[1] + np.where(np.isfinite(boden), boden, 0) * d[..., 1]
        # Unter dem Netz ist es etwas dunkler, genau darunter am meisten
        unter = np.exp(-(Y / 0.16) ** 2) * 0.30 + np.exp(-(Y / 0.55) ** 2) * 0.13
        unter = unter * np.clip((PFOSTEN + 0.1 - np.abs(X)) / 0.2, 0, 1)
        # Die Pfosten stehen auf dem Boden
        for k in (-1, 1): unter = np.maximum(unter, 0.5 * np.exp(-((X - k * PFOSTEN) ** 2 + Y ** 2) / 0.11 ** 2))
        if self.stufe >= 2:
            for a, w in ((np.abs(Y), WAND_Y), (np.abs(X), WAND_X)): unter = np.maximum(unter, 0.35 * np.exp(-np.clip(w - a, 0, 9) / 0.5))
        B = B * (1 - np.where(np.isfinite(boden), unter, 0))[..., None]
        tiefe = boden.copy()
        if self.stufe >= 2: B, tiefe = self.rand(B, tiefe, d, C, mass)
        if self.stufe >= 3: B, tiefe = self.moebel(B, tiefe, d, C, mass)
        return self.netz(B, tiefe, d, C, mass)

    def netz(self, B, tiefe, d, C, mass):
        t = self.ebene(d, C, 1, 0.0); da = np.isfinite(t) & (t < tiefe); t0 = np.where(da, t, 0)
        x, z = C[0] + t0 * d[..., 0], C[2] + t0 * d[..., 2]
        schraeg = np.abs(d[..., 1]) / np.linalg.norm(d, axis=-1)
        fz = t0 * mass * 1.0; fx = t0 * mass / np.maximum(schraeg, 0.05)
        h = HOCH(x)
        drin = self.deck(np.abs(x) - PFOSTEN, fx) * self.deck(z - h, fz) * self.deck(-z, fz) * da
        def faden(q, f, dick=0.0032, weit=0.045):
            a = np.abs((q / weit) % 1 - 0.5) * weit; a = weit / 2 - a
            scharf = np.clip((dick / 2 - a) / np.maximum(f, 1e-5) + 0.5, 0, 1) * np.minimum(1, dick / np.maximum(f, 1e-5) + 0.25 * (f < dick))
            schnitt = dick / weit
            k = np.clip(f / weit * 2.2 - 0.4, 0, 1)
            return np.where(np.isfinite(f), scharf * (1 - k) + schnitt * k, 0)
        a = 1 - (1 - faden(x, fx)) * (1 - faden(z, fz))
        # Aus der Ferne wirken die Maschen wie ein dunkler Schleier
        a = np.clip(a * 1.9, 0, 0.9) * drin
        B = B * (1 - a[..., None]) + np.array([20, 24, 26.0]) * a[..., None]
        ton = lambda hell: (np.array([238, 238, 234.0]) * np.asarray(hell)[..., None])
        # Band oben, Gurt in der Mitte, Kante unten
        for k, hell in ((self.deck(h - 0.058 - z, fz) * drin, 0.86 + 0.14 * np.clip((z - h + 0.058) / 0.058, 0, 1)), (self.deck(np.abs(x) - 0.025, fx) * drin, 0.93), (self.deck(z - 0.02, fz) * drin * 0.55, 0.4)):
            B = B * (1 - k[..., None]) + ton(np.broadcast_to(hell, k.shape)) * k[..., None]
        # Pfosten: runde Rohre mit Kappe, zum Betrachter gedreht
        for k in (-1, 1):
            p = np.array([k * (PFOSTEN + 0.04), 0.0]); r = 0.044
            v = p - C[:2]; weit = np.hypot(*v); v = v / weit
            nenner = d[..., 0] * v[0] + d[..., 1] * v[1]; tt = np.where(nenner > 1e-4, weit / np.maximum(nenner, 1e-4), np.inf)
            ok = np.isfinite(tt) & (tt < tiefe + 0.2); tt = np.where(ok, tt, 0)
            q = (C[0] + tt * d[..., 0] - p[0]) * -v[1] + (C[1] + tt * d[..., 1] - p[1]) * v[0]; zz = C[2] + tt * d[..., 2]
            f = tt * mass; oben = 1.10
            m = self.deck(np.abs(q) - r, f) * self.deck(zz - oben, f) * self.deck(-zz, f) * ok
            rund = np.sqrt(np.clip(1 - (q / r) ** 2, 0, 1)); hell = 0.35 + 0.65 * np.clip(rund * 0.8 + 0.35 * (-q / r), 0, 1)
            farbe = np.array([168, 176, 180.0]) * hell[..., None] * 1.15
            kappe = self.deck(oben - 0.035 - zz, f)[..., None]
            farbe = farbe * (1 - kappe) + np.array([30, 34, 36.0]) * (hell * 1.6)[..., None] * kappe
            B = B * (1 - m[..., None]) + farbe * m[..., None]
        return B

    def rand(self, B, tiefe, d, C, mass):
        himmel = np.clip(d[..., 2] / np.linalg.norm(d, axis=-1) / 0.45, 0, 1)[..., None]
        H0 = np.array([96, 112, 128.0]) * (1 - himmel) + np.array([34, 46, 66.0]) * himmel
        fern = ~np.isfinite(tiefe) | (tiefe > 60)
        B = np.where(fern[..., None], H0, B); tiefe = np.where(fern, 1e9, tiefe)
        for achse, wo, laengs in ((1, WAND_Y, 0), (1, -WAND_Y, 0), (0, WAND_X, 1), (0, -WAND_X, 1)):
            if (C[achse] - wo) * np.sign(wo) > -0.3: continue  # Die Kamera steht davor oder dahinter
            t = self.ebene(d, C, achse, wo); q = np.where(np.isfinite(t), C[laengs] + np.where(np.isfinite(t), t, 0) * d[..., laengs], 1e9); z = C[2] + np.where(np.isfinite(t), t, 0) * d[..., 2]
            f = np.where(np.isfinite(t), t, 0) * mass
            grenze = WAND_X if achse == 1 else WAND_Y
            m = (self.deck(z - WAND_H, f) * (z > -0.02) * (np.abs(q) <= grenze) * np.isfinite(t) * (t < tiefe + 0.3))[..., None]
            falten = 1 + 0.035 * np.sin(q * 5.1) + 0.02 * np.sin(q * 12.7 + 1)
            g = (0.72 + 0.28 * np.clip(z / WAND_H, 0, 1)) * falten * (0.92 if achse == 0 else 1.0)
            pf = np.abs((q / 3.0) % 1 - 0.5) * 3.0; pf = self.deck(1.5 - pf - 0.03, f)
            farbe = np.array([24, 66, 52.0]) * g[..., None]
            farbe = farbe * (1 - 0.35 * pf[..., None])
            k = self.deck(WAND_H - 0.05 - z, f)[..., None]; farbe = farbe * (1 - k) + np.array([120, 130, 134.0]) * k
            k = self.deck(np.abs(z - 0.95) - 0.02, f)[..., None] * 0.4; farbe = farbe * (1 - k) + np.array([150, 170, 160.0]) * k
            B = B * (1 - m) + farbe * m; tiefe = np.where(m[..., 0] > 0.5, t, tiefe)
        return B, tiefe

    def moebel(self, B, tiefe, d, C, mass):
        teile = []
        def q(lo, hi, f): teile.append((lo, hi, np.array(f, float)))
        # Schiedsrichterstuhl neben dem Netz
        x = -7.75; holz, gruen, weiss = (150, 108, 66), (34, 84, 64), (228, 230, 228)
        for a in (-0.42, 0.36):
            for b in (-0.38, 0.32): q((x + a, b, 0), (x + a + 0.06, b + 0.06, 1.75), weiss)
        for z in (0.45, 0.85, 1.25): q((x + 0.36, -0.36, z), (x + 0.42, 0.36, z + 0.05), weiss)
        q((x - 0.42, -0.38, 1.72), (x + 0.42, 0.38, 1.80), gruen); q((x - 0.42, -0.38, 1.8), (x - 0.36, 0.38, 2.45), gruen)
        q((x - 0.42, -0.38, 2.02), (x + 0.3, -0.33, 2.07), weiss); q((x - 0.42, 0.33, 2.02), (x + 0.3, 0.38, 2.07), weiss)
        # zwei Bänke
        for k in (-1, 1):
            y = 2.4 * k
            q((x - 0.25, y - 0.8, 0.42), (x + 0.2, y + 0.8, 0.47), holz); q((x - 0.3, y - 0.8, 0.6), (x - 0.26, y + 0.8, 0.85), holz)
            for b in (-0.65, 0.6): q((x - 0.28, y + b, 0), (x + 0.15, y + b + 0.05, 0.42), (70, 76, 80))
            q((x - 0.05, y + 0.95, 0), (x + 0.35, y + 1.3, 0.34), (190, 60, 50) if k < 0 else (50, 90, 170))  # Taschen
        # Schatten am Boden
        X, Y = (C[i] + np.where(np.isfinite(tiefe), tiefe, 0) * d[..., i] for i in (0, 1)); Z = C[2] + np.where(np.isfinite(tiefe), tiefe, 0) * d[..., 2]
        am = np.abs(Z) < 0.02
        for a, b, h1, h2 in ((x, 0, 0.55, 0.5), (x, 2.4, 0.4, 0.95), (x, -2.4, 0.4, 0.95)):
            B = B * (1 - 0.4 * am * np.exp(-(np.abs((X - a) / h1) ** 4 + np.abs((Y - b) / h2) ** 4)))[..., None]
        L = np.array([-0.35, -0.45, 0.82]) / np.linalg.norm([0.35, 0.45, 0.82])
        for lo, hi, farbe in teile:
            t, seite = self.quader(d, C, lo, hi); vorn = t < tiefe
            if not vorn.any(): continue
            vz = -np.sign(np.take_along_axis(d, seite[..., None], -1)[..., 0]); hell = 0.62 + 0.42 * np.clip(vz * L[seite], -0.3, 1)
            B = np.where(vorn[..., None], farbe * hell[..., None], B); tiefe = np.where(vorn, t, tiefe)
        return B, tiefe

    def bild(self, sekunde: float) -> np.ndarray:
        s = self.film.at(sekunde)
        return np.clip(self.ball(self.trail(self.szene(s), s), s), 0, 255).astype(np.uint8)


if __name__ == "__main__":
    platz, zeilen = Platz(K.messdaten.read(sys.argv[1]), "", float(sys.argv[2])), []
    for platz.stufe in range(4):
        zeilen.append(np.hstack([platz.bild(closeup.REAL + closeup.FADE + t) for t in (0.05, 0.95)]))
    cv2.imwrite(sys.argv[3], np.vstack(zeilen)[..., ::-1])
