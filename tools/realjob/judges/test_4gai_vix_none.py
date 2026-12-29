"""4G AI's fourth phone fix (25 Dec 2026): the server report's VIX line printed '(बदलाव None%)' when Dhan gave no change.
The VIX value itself and a real change must stay. Red on purpose until the fix lands; it goes in together with the fix."""
import json
import os
import sys
import tempfile
import time
import unittest

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.join(ROOT, "backend"))
import server_report as sr  # noqa: E402


def vix_line(vix):
    base = tempfile.mkdtemp()
    now = time.time()
    with open(os.path.join(base, "vix-latest.json"), "w") as f:
        json.dump(dict(vix, at=int(now - 60)), f)
    text = sr.build(base, now, False)["text"]
    rows = [l for l in text.splitlines() if l.startswith("India VIX:")]
    assert rows, "no India VIX line in the report"
    return rows[0]


class VixNone(unittest.TestCase):
    def test_missing_change_shows_no_None(self):
        line = vix_line({"ltp": 14.96, "chg": None})
        self.assertNotIn("None", line, "VIX line still prints None: " + line)
        self.assertIn("14.96", line, line)

    def test_real_change_stays(self):
        line = vix_line({"ltp": 14.96, "chg": 0.74})
        self.assertIn("14.96 (बदलाव 0.74%)", line, line)


if __name__ == "__main__":
    unittest.main()
