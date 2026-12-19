# Prototyp: Ballerkennung ohne neuronales Netz (erster Test mit Fremdvideo)

Stand 19.12.2026, getestet mit einem 26-s-Video (1080p60, feste Kamera ~1,85 m hoch,
~5 m hinter der Grundlinie). Skripte sind Versuchsstand, Pfade/Startwerte teils fest verdrahtet.

Ablauf:
1. Hintergrundbild = Median über ~80 Bilder (Spieler verschwinden).
2. `fit_court_lines.py bg.png` – Linien an weiße Pixel fitten (Startwerte pro Video anpassen),
   Schnittpunkte → `Calibration.from_points` (Ergebnis 2–4 px, Kamera 1,84 m hoch, 5,1 m hinter Grundlinie).
3. `ball_candidates.py video.mp4 bg.png cands.json` – 3-Bild-Differenz + Farbe, kleine Blobs;
   Spieler (große Vordergrund-Blobs gegen Hintergrund) werden markiert und ausgeschlossen.
4. `ball_link.py cands_out.json uv.npy` – Tracklets mit ~konstanter Bildgeschwindigkeit.
5. `analyze_track` je Ballwechsel, `render_check.py` – Kontrollvideo.

Ergebnis: Ball in der Luft und in der eigenen Hälfte gut erkannt (3 Aufsprünge, 43–72 km/h beim Aufsprung).
Gegnerische Hälfte: Ball nur 2–3 px groß und hinter dem Netz, oft verloren → dort braucht es
TrackNet und/oder eine höhere Kamera.
