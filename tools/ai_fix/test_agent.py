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
        s = [{"action": "read", "file": "src/A.kt"},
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

if __name__ == "__main__":
    unittest.main()
