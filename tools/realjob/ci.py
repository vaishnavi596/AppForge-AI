"""TRIAL ONLY: BOT KING's own check (clone-b3-full-regression.yml) on a changed copy: compile, then the 5 test shards in parallel."""
import os, subprocess, sys
d = sys.argv[1]
r = subprocess.run([sys.executable, "-m", "compileall", "-q", "src", "tests", "backend"], cwd=d, capture_output=True, text=True)
if r.returncode != 0:
    print("SHARD compile FAIL\n" + r.stdout[-3000:] + r.stderr[-2000:]); sys.exit(1)
SHARD = r'''
import glob, os, unittest, importlib, sys
files = sorted(glob.glob("tests/test_*.py"), key=lambda f: (-os.path.getsize(f), f))
n, k = 5, int(os.environ["SHARD"]); loads = [0] * n; mine = []
for f in files:
    t = loads.index(min(loads)); loads[t] += os.path.getsize(f) + 2000
    if t == k: mine.append(os.path.basename(f)[:-3])
suite, loader = unittest.TestSuite(), unittest.TestLoader()
for m in sorted(mine):
    try: suite.addTests(loader.loadTestsFromModule(importlib.import_module(m)))
    except unittest.SkipTest: pass
r = unittest.TextTestRunner(verbosity=1).run(suite)
sys.exit(0 if r.wasSuccessful() else 1)
'''
env = dict(os.environ, PYTHONPATH="src:tests:backend", BOTKING_STOP_CAP_R="0", BOTKING_B484="0", BOTKING_TARGET_REVIEW="0", BOTKING_INVERT="0",
           BOTKING_HALF_BEFORE="", BOTKING_SIG_LIMIT="0", BOTKING_PLAIN_EXITS="0", BOTKING_SIMPLE_STOP_PCT="5", BOTKING_NO_DEEP_WAIT="0", BOTKING_DIR_RECENT="1")
ps = []
for k in range(5):
    e = dict(env, SHARD=str(k))
    ps.append(subprocess.Popen([sys.executable, "-c", SHARD], cwd=d, env=e, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True))
bad = 0
for k, p in enumerate(ps):
    try: out, _ = p.communicate(timeout=900)
    except subprocess.TimeoutExpired: p.kill(); out = "TIMEOUT"
    ok = p.returncode == 0
    bad += 0 if ok else 1
    print(f"SHARD {k} {'ok' if ok else 'FAIL'}")
    if not ok: print(out[-4000:])
sys.exit(1 if bad else 0)
