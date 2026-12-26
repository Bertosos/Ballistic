"""Punkteliste aus den Messdaten der App: Vorschläge gegen die Angaben des Nutzers."""
import io
import sys
import zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tools" / "prototyp"))

import messdaten  # noqa: E402

from ballistic.court import CourtHalf, Side  # noqa: E402
from ballistic.points import PointEnd, PointResult, fit_score  # noqa: E402

MEASURED = """ballistic-messdaten 1
video 30.0 1920 1080 0
kamera 1500 1 0 0 0 0 -1 0 1 0 0 -19 2
linse 0 0
schnitte
vermutet
rucke
daneben
bilder 0"""

LIST = """punkt;zeit_s;aufschlag;haelfte;ball_vorn;ende_s;grund;vorher;gewertet;stand;angabe;eigen
1;10.00;hinten;einstand;0.900;15.00;Fehler hinten: "aus";0:0;vorn;0:15;vorn;0
2;20.00;hinten;vorteil;0.950;25.00;Fehler hinten: Netz;0:1;hinten;15:15;hinten;0
3;25.00;vorn;einstand;0.500;30.00;kein Vorschlag;;;zählt nicht;zählt nicht;0
4;30.00;hinten;einstand;0.400;35.00;Fehler vorn: aus;1:1;hinten;30:15;;0
5;40.00;hinten;vorteil;0.500;40.00;kein Vorschlag;2:1;vorn;30:30;vorn;1
"""


def proposals():
    times, near = [10.6, 20.0, 30.0], [0.92, 0.95, 0.4]
    score = fit_score([(Side.FAR, h) for h in (CourtHalf.DEUCE, CourtHalf.AD, CourtHalf.DEUCE)], near)
    return [PointResult(t, PointEnd(p, t + 5, "Test"), s, []) for t, p, s in zip(times, near, score)]


def test_point_list_is_read_from_the_archive(tmp_path):
    path = tmp_path / "m.zip"
    with zipfile.ZipFile(path, "w") as z:
        z.writestr("messdaten.txt", MEASURED)
        z.writestr("punkte.csv", LIST)
    m = messdaten.read(str(path))
    assert [r["angabe"] for r in m.points] == ["vorn", "hinten", "zählt nicht", "", "vorn"]
    assert m.points[0]["grund"] == 'Fehler hinten: "aus"'
    with zipfile.ZipFile(path, "w") as z:  # App vor 0.7.0
        z.writestr("messdaten.txt", MEASURED)
    assert messdaten.read(str(path)).points == []


def test_only_confirmed_points_are_measured():
    import csv

    rows = list(csv.DictReader(io.StringIO(LIST), delimiter=";", quoting=csv.QUOTE_NONE))
    out = messdaten.compare(rows, proposals())
    assert out[0] == "Angaben zu 2 von 3 erkannten Punkten: Gewinner 1 richtig, nur aus dem Ball 1, als sicher gemeldet 1 von 2"
    assert "20.00 s, Vorschlag near" in out[1] and "als sicher gemeldet" in out[1]
    assert out[-1] == "  1 Punkte zählen nicht (davon 0 selbst als Fehlalarm erkannt), 1 von Hand hinzugefügt"


def test_claps_are_optional():
    assert messdaten.parse(MEASURED).sound is None  # App vor 0.21.0
    heard = messdaten.parse(MEASURED.replace("bilder 0", "knalle 12346,123 25000,300\nbilder 0")).sound
    assert heard.t.tolist() == [1.2346, 2.5] and heard.rise.tolist() == [12.3, 30.0]
    assert len(messdaten.parse(MEASURED.replace("bilder 0", "knalle\nbilder 0")).sound.t) == 0


def test_posture_is_skipped():
    after = messdaten.parse(MEASURED.replace("bilder 0", "knalle 12346,123\nhaltung 25000,1,210,-5 31000,0,,\nschultern 25000,1,-310 31000,0,\nbilder 0"))  # App ab 0.24.0
    assert after.sound.t.tolist() == [1.2346] and len(after.net) == len(messdaten.parse(MEASURED).net)
