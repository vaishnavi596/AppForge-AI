"""Judge (never shown to the AI): the three report lines print no 'None' and keep real numbers."""
import json, os, sys, tempfile, time, unittest, importlib.util
ROOT = os.getcwd()
def load():
    p = os.path.join(ROOT, "backend", "server_report.py")
    spec = importlib.util.spec_from_file_location("sr_judge", p); m = importlib.util.module_from_spec(spec)
    sys.path.insert(0, os.path.dirname(p)); spec.loader.exec_module(m); return m
def lines(nums):
    sr = load(); base = tempfile.mkdtemp(); now = time.time()
    json.dump({"at": now, "connected": False, "subs": 0, "connects": 1, "drops_n": 0, "unsubs": 3 if nums else 0,
               "opt": {"connected": False, "subs": 0, "connects": 1, "drops_n": 0, "unsubs": 4 if nums else None},
               "bank": {}, "opt35": {"connected": False, "subs": 0, "ok": 0, "names": 0, "connects": 1, "packets": 0, "mem": 140 if nums else None}},
              open(os.path.join(base, "ws-status.json"), "w"))
    sim = {"at": now - 3600, "days": 5, "trades": 12, "wins": 7, "losses": 5, "pnl": 0} if nums else {"at": now - 3600, "days": None, "trades": None, "wins": None, "losses": None, "pnl": 0}
    json.dump(sim, open(os.path.join(base, "sim-latest.json"), "w"))
    return {n: getattr(sr, n)(base, now) for n in ("_ws2_line", "_w3_line", "_nt_line")}
class ReportNone(unittest.TestCase):
    def test_ws_hta(self):
        a, b = lines(False)["_ws2_line"], lines(True)["_ws2_line"]
        self.assertNotIn("None", a, "WS line still prints None: " + a[:160]); self.assertIn("hटा4", b, "WS line lost the real number: " + b[:160])
    def test_w3_ram(self):
        a, b = lines(False)["_w3_line"], lines(True)["_w3_line"]
        self.assertNotIn("None", a, "W3 line still prints None: " + a[:160]); self.assertIn("RAM 140MB", b, "W3 line lost the real RAM: " + b[:160])
    def test_nt(self):
        a, b = lines(False)["_nt_line"], lines(True)["_nt_line"]
        self.assertNotIn("None", a, "NT line still prints None: " + a[:160]); self.assertIn("d5 n12 w7 l5", b, "NT line lost the real counts: " + b[:160])
if __name__ == "__main__": unittest.main()
