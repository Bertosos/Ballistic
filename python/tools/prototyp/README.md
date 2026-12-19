# Prototyp: Ballerkennung auf echten Videos (Tests mit Fremdvideos)

Versuchsstand, Startwerte teils pro Video fest verdrahtet. Videos und Modellgewichte liegen **nicht** im Repo
(Release-Entwurf „Testvideo-1“, nur für den Repo-Besitzer sichtbar).

## Ablauf
1. `find_cuts.py video.mp4 diff.npy` – Schnitte finden (bei fester Kamera nur schwache Ausschläge).
2. Hintergrund = Median über ~80–120 Bilder (Spieler verschwinden).
3. `fit_court_lines.py bg.png` – Linien an weiße Pixel fitten, Schnittpunkte → `Calibration.from_points`.
   Bei Weitwinkel (gebogene Linien) zuerst `lens.py` (radiales Modell k1/k2) an die Linienpunkte fitten
   und alle Punkte entzerren.
4. Ballerkennung:
   - `ball_candidates.py video bg.png cands2.json [scoreX,scoreY]` – 3-Bild-Differenz + Farbe, Spieler-Boxen.
   - TrackNet: `load_legacy_pt.py model_best.pt weights.npz` (eingeschränkter Unpickler, kein torch nötig) →
     `build_onnx.py weights.npz tracknet.onnx` → `tracknet_infer.py tracknet.onnx video tn.npy`
     (onnxruntime, CPU ~1 s/Bild; auf dem S23 später per NPU).
5. `pipeline.py <ordner> <video> <fps> [--lens] [--cuts] [--start] [--render]` – Fusion (TrackNet findet,
   klassischer Schwerpunkt verfeinert), Tracklets, `analyze_track` je Abschnitt, Plausibilitätsfilter,
   Kontrollvideo.

## Ergebnisse (19.12.2026)
| Video | Kamera | Kalibrierung | Ergebnis |
|---|---|---|---|
| Hartplatz, 1080p60, 26 s | 1,84 m hoch, 5,1 m hinter Grundlinie | 2–4 px | 3 Aufsprünge nah + 1 fern (an Aufschlaglinie, geprüft), Schläge 77–90 km/h |
| Rasen, 1080p50, 18 s, Weitwinkel | 2,1 m hoch, 6,7 m hinter Grundlinie | 4,7 px nach Entzerrung | 2 Aufsprünge nah (geprüft), Fehlalarm „Aufsprung“ beim Schlag per Tempo-Filter verworfen |

Erkenntnisse:
- TrackNet (Gewichte yastrebksv, trainiert auf TV-Bildern) findet den Ball auch in der hinteren Hälfte,
  verwechselt ihn aber mit weißen Kappen/Objekten → Kopf-Filter + Mindestbewegung nötig.
- TrackNet-Position (640x360-Heatmap) ist gröber als der klassische Schwerpunkt → Fusion.
- Niedrige Kamera (≤ 2 m): hintere Hälfte nur ~15 px hoch, Aufsprünge dort kaum als Knick sichtbar.
  → Für die App: Kamera ≥ 3 m.
- Aufsprung vs. Schlag nahe am Spieler wird teils verwechselt → Pose-Erkennung (Schläger/Hand) als nächster Schritt.
