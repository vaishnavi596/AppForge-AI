"""4G AI's fifth phone fix (25 Dec 2026): when the 1-minute candle file is missing, the server report printed
'फ़ाइल None सेकंड पुरानी'. A real file must still show its age in seconds. Red on purpose until the fix lands."""
import gzip
import json
import os
import sys
import tempfile
import time
import unittest

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.join(ROOT, "backend"))
import server_report as sr  # noqa: E402


def candle_line(write_file):
    base = tempfile.mkdtemp()
    now = time.time()
    if write_file:
        with gzip.open(os.path.join(base, "candles-latest.json.gz"), "wt", encoding="utf-8") as f:
            json.dump({"bars": {"NIFTY": [[1, 2, 3, 4, 5]] * 3}}, f)
    text = sr.build(base, now + 7, False)["text"]
    rows = [l for l in text.splitlines() if l.startswith("1-मिनट कैंडल:")]
    assert rows, "no 1-मिनट कैंडल line in the report"
    return rows[0]


class CandleNone(unittest.TestCase):
    def test_missing_file_shows_no_None(self):
        line = candle_line(False)
        self.assertNotIn("None", line, "candle line still prints None: " + line)

    def test_real_file_keeps_its_age(self):
        line = candle_line(True)
        self.assertIn("1 नाम • कुल 3 बार", line, line)
        self.assertRegex(line, r"फ़ाइल \d+ सेकंड पुरानी", line)


if __name__ == "__main__":
    unittest.main()
