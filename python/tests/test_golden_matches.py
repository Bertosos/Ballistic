"""Die Referenzdaten für den Kotlin-Port müssen zum Python-Stand passen."""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tools"))

import export_golden_matches as golden  # noqa: E402


def test_golden_file_is_up_to_date():
    assert golden.OUT.read_text(encoding="utf-8") == golden.build(), (
        "Zählung/Statistik geändert: python tools/export_golden_matches.py ausführen "
        "und den Kotlin-Port (android/core) nachziehen"
    )
