import json, os, pathlib, subprocess, sys, tempfile, unittest
sys.path.insert(0, os.path.dirname(__file__))
os.environ["AIFIX_ROOT"] = tempfile.mkdtemp()
import agent

ROOT = agent.ROOT
CFG = {"name": "t", "protect": ["src/P.kt"], "allow": ["src/"], "allow_ext": [".kt"], "validate": ["test -f src/A.kt && grep -q fixed src/A.kt"], "max_validate": 3}

def fake(script):
    it = iter(script)
    return lambda msgs: json.dumps(next(it))

class T(unittest.TestCase):
    def setUp(self):
        (ROOT / "src").mkdir(exist_ok=True)
        (ROOT / "src/A.kt").write_text("line bug\n")
        (ROOT / ".github").mkdir(exist_ok=True)
    def test_parse(self):
        self.assertEqual(agent.parse_action('words ```json\n{"action":"list","path":"a{b}"}\n```')["path"], "a{b}")
    def test_paths(self):
        self.assertIsNone(agent.safe_path("../x", CFG)); self.assertIsNone(agent.safe_path(".github/w.yml", CFG))
        self.assertIsNone(agent.safe_path("other/A.kt", CFG, write=True)); self.assertIsNone(agent.safe_path("src/a.sh", CFG, write=True))
        self.assertEqual(agent.safe_path("src/A.kt", CFG, write=True), "src/A.kt")
    def test_success_after_failed_validate(self):
        (ROOT / "src/B.kt").write_text("calls A\n")
        s = [{"action": "read", "file": "src/A.kt"},
             {"action": "edit", "file": "src/A.kt", "old": "bug", "new": "x"},   # 2.60.0: refused, only one file read
             {"action": "read", "file": "src/B.kt"},
             {"action": "edit", "file": "src/A.kt", "old": "bug", "new": "x"},
             {"action": "validate"},
             {"action": "edit", "file": "src/A.kt", "old": "x", "new": "fixed"},
             {"action": "finish", "summary": "ठीक किया"}]
        ok, summ, ch = agent.run("fix", "t", CFG, fake(s))
        self.assertTrue(ok, summ); self.assertEqual(ch, {"src/A.kt"})
    def test_edit_twice_found_and_denied(self):
        (ROOT / "src/A.kt").write_text("bug bug\n")
        c = set()
        self.assertIn("2 times", agent.act_edit({"file": "src/A.kt", "old": "bug", "new": "z"}, CFG, c))
        self.assertIn("outside", agent.act_edit({"file": ".github/w.yml", "old": "a", "new": "b"}, CFG, c))
        self.assertFalse(c)
    def test_finish_without_changes_fails(self):
        ok, summ, ch = agent.run("fix", "t", CFG, fake([{"action": "finish", "summary": "ok"}]))
        self.assertFalse(ok)
    def test_validate_limit(self):
        s = [{"action": "edit", "file": "src/A.kt", "old": "bug", "new": "y"}] + [{"action": "validate"}] * 4
        ok, summ, _ = agent.run("fix", "t", CFG, fake(s))
        self.assertFalse(ok); self.assertIn("जाँच", summ)
    def test_protected_file(self):
        (ROOT / "src/P.kt").write_text("x\n")
        self.assertIn("outside", agent.act_edit({"file": "src/P.kt", "old": "x", "new": "y"}, CFG, set()))
    def test_not_done(self):
        ok, summ, _ = agent.run("fix", "t", CFG, fake([{"action": "finish", "summary": "NOT DONE: x"}]))
        self.assertFalse(ok)

class Gate(unittest.TestCase):
    D = "--- a/A.kt\n+++ b/A.kt\n@@ -1 +1 @@\n-        history.takeLast(20).forEach { t ->\n+        history.takeLast(10).forEach { t ->\n"
    def test_numbers_only_without_evidence_is_held(self):
        self.assertTrue(agent.tuning_only(self.D))
        self.assertIn("सिर्फ़ संख्या", agent.gate("टाइमआउट घटाओ ताकि ऐप फ्रीज न हो", self.D))
    def test_evidence_or_owner_order_lets_it_through(self):
        self.assertIsNone(agent.gate("java.net.SocketTimeoutException at AiClient.kt:299 — 100000 बहुत है", self.D))
        self.assertIsNone(agent.gate("[मालिक-आदेश] याददाश्त 10 करो", self.D))
    def test_real_code_change_is_not_tuning(self):
        d = "--- a\n+++ b\n-  if (x == null) return\n+  if (x == null || y) return\n"
        self.assertFalse(agent.tuning_only(d)); self.assertIsNone(agent.gate("कुछ भी", d))

class Lessons(unittest.TestCase):
    L = ["- 21 Dec 10:00 | ai-fix: चैट की याददाश्त को 20 से घटाकर 10 संदेश और सर्वर का इंतज़ार 45 सेकंड | कारण: पलटा"]
    def test_same_request_again_is_held(self):
        self.assertIsNotNone(agent.repeats_a_lesson("चैट की याददाश्त को 20 से घटाकर 10 संदेश करो", self.L))
        self.assertIsNone(agent.repeats_a_lesson("कैमरा बटन का रंग बदलो", self.L))
    def test_daily_cap_and_owner_order(self):
        cfg = {"daily_max": 3}
        self.assertIn("सीमा", agent.pre_check("कुछ", cfg, [], 3))
        self.assertIsNone(agent.pre_check("कुछ", cfg, [], 2))
        self.assertIsNone(agent.pre_check("[मालिक-आदेश] कुछ", cfg, self.L, 99))
    def test_no_test_warning(self):
        self.assertIn("टेस्ट", agent.no_test_note(["app/src/main/java/a/B.kt"]))
        self.assertEqual(agent.no_test_note(["app/src/main/java/a/B.kt", "app/src/test/java/a/BTest.kt"]), "")
        self.assertEqual(agent.no_test_note(["docs/x.md"]), "")

class Queue(unittest.TestCase):
    def test_chain(self):
        import queue as _q  # stdlib name clash: load ours by path
    def test_next_job(self):
        import importlib.util
        sp = importlib.util.spec_from_file_location("aifix_queue", os.path.join(os.path.dirname(__file__), "queue.py"))
        q = importlib.util.module_from_spec(sp); sp.loader.exec_module(q)
        self.assertEqual(q.next_job('["b","c"]', "success", "t1"), ("b", '["c"]', "t1-p2", 0))
        self.assertEqual(q.next_job('["c"]', "success", "t1-p2"), ("c", "[]", "t1-p3", 0))
        self.assertEqual(q.next_job('["b","c"]', "failure", "t1"), (None, "[]", "t1", 2))
        self.assertEqual(q.next_job("", "success", "t1")[0], None)

    def test_rank_gemini_strongest_first(self):
        r = agent.rank_gemini(["gemini-3.1-flash-lite", "gemini-2.5-pro", "gemini-3-flash", "text-embedding-004", "gemini-2.5-flash-image"])
        self.assertEqual(r, ["gemini-2.5-pro", "gemini-3-flash", "gemini-3.1-flash-lite"])
    def test_hold_reasons(self):
        yes = lambda req, diff: (True, "ठीक")
        no = lambda req, diff: (False, "अनुरोध से ज़्यादा बदला")
        self.assertIn("टेस्ट", agent.hold_reason({"app/src/main/x/A.kt"}, "d", "r", yes))
        self.assertIsNone(agent.hold_reason({"app/src/main/x/A.kt", "app/src/test/x/AT.kt"}, "d", "r", yes))
        self.assertIn("दूसरी AI", agent.hold_reason({"app/src/main/x/A.kt", "app/src/test/x/AT.kt"}, "d", "r", no))
    def test_review_parses_json_and_doubt(self):
        self.assertEqual(agent.review("r", "d", lambda m: 'x {"ok": true, "why": "ठीक"}')[0], True)
        self.assertEqual(agent.review("r", "d", lambda m: "maybe")[0], False)

if __name__ == "__main__":
    unittest.main()
