#!/usr/bin/env python3
"""AI-fix agent: runs ON A GITHUB RUNNER (full checkout, real build/tests), never on the phone.

The owner's request comes in through the `ai-fix` workflow (workflow_dispatch). A model reads the code, edits it, runs the repo's own
validation (the same commands as CI) and fixes what fails, up to a few rounds. Only when validation is green are the edits committed to a
separate branch `self/<tag>` and pushed. The phone app then merges that branch (so the normal CI / OTA / server update starts).

Safety: edits only inside config "allow" folders and extensions; never `.github/`, `tools/ai_fix/`, `.git/`; the model keys are NOT given to the
validation commands; nothing is pushed to the base branch from here. Python 3, standard library only.
"""
import json
import os
import pathlib
import re
import subprocess
import sys
import time
import urllib.error
import urllib.request

ROOT = pathlib.Path(os.environ.get("AIFIX_ROOT", ".")).resolve()
DENY = (".github/", "tools/ai_fix/", ".git/")
KEY_VARS = ("GEMINI_API_KEY", "NVIDIA_API_KEY", "GITHUB_TOKEN", "GH_TOKEN")
MAX_STEPS = int(os.environ.get("AIFIX_MAX_STEPS", "90"))
TOTAL_SECONDS = int(os.environ.get("AIFIX_TOTAL_SECONDS", str(50 * 60)))

SYSTEM = """You are a careful senior engineer changing the code of ONE repository on the owner's request.
You work through JSON actions, ONE per reply, and nothing else in the reply (no prose, no markdown fences). Actions:
{"action":"list","path":"dir/"}                                  list files (recursive, max 300)
{"action":"read","file":"path","start":1,"end":200}                numbered lines of a file (max 400 lines per read)
{"action":"search","regex":"pattern","path":"dir/"}               matching lines with file:line (max 60)
{"action":"edit","file":"path","old":"exact text","new":"text"}    replace text that occurs EXACTLY ONCE in the file
{"action":"create","file":"path","content":"full text"}            new file
{"action":"validate"}                                             run the repo's real build/tests; returns pass/fail with the errors
{"action":"finish","summary":"1-2 sentences in Hindi: what changed"}
Work in this order: (1) find and READ the exact place and its callers/tests, (2) a short plan, (3) a unit test that fails without the fix, (4) the fix, (5) validate.
Rules: FIRST confirm in the code that the problem really exists (search/read the exact place the request talks about). If the request describes something that is not in the code
(an invented file, limit or feature), do NOT make up a change: finish with {"action":"finish","summary":"NOT DONE: कमी कोड में नहीं मिली: <what you looked for>"}. Read before you edit; keep changes small and in the style of the code; fix the cause, not the symptom; add or update tests when behaviour changes;
after your edits ALWAYS run validate and fix every error it shows before finish; never touch files outside the allowed folders; never print or look for secrets or keys.
Do NOT retune numbers (timeouts, limits, history sizes, thresholds) or reduce what the app can do just because the request says it "may help": change them only if the request contains real evidence that the current value causes a problem (an error line, stack trace, HTTP code, failing test) or the owner wrote "[मालिक-आदेश]". Otherwise finish with NOT DONE.
When behaviour changes, FIRST add or adjust a unit test that fails without the fix, then fix the code (tests live in app/src/test). Past reverted changes are listed under PAST MISTAKES in the first message: never repeat one of them.
If the request cannot be done safely, reply {"action":"finish","summary":"NOT DONE: reason"}."""


def log(msg):
    print(msg, flush=True)


def annotate(kind, title, msg):
    msg = msg.replace("%", "%25").replace("\r", "").replace("\n", "%0A")
    print("::%s title=%s::%s" % (kind, title, msg[:3000]), flush=True)


def load_cfg():
    return json.loads((ROOT / "tools/ai_fix/config.json").read_text(encoding="utf-8"))


def safe_path(rel, cfg, write=False):
    """Relative posix path inside ROOT, or None. For write=True it must be in an allowed folder/extension and not denied."""
    rel = str(rel).replace("\\", "/").lstrip("/")
    if not rel or ".." in rel.split("/"):
        return None
    p = (ROOT / rel).resolve()
    if ROOT not in p.parents and p != ROOT:
        return None
    if any(rel.startswith(d) or rel == d.rstrip("/") for d in DENY):
        return None
    if write:
        if rel in cfg.get("protect", []):   # the self-change machinery itself: never edited by the agent
            return None
        if not any(rel.startswith(a) for a in cfg["allow"]):
            return None
        if not any(rel.endswith(e) for e in cfg["allow_ext"]):
            return None
    return rel


# ---------------------------------------------------------------- model calls
def _post(url, key, body, timeout=180):
    req = urllib.request.Request(url, data=json.dumps(body).encode("utf-8"), method="POST",
                                 headers={"Authorization": "Bearer " + key, "Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return json.loads(r.read().decode("utf-8"))


def rank_gemini(names):
    """2.60.0: strongest first: pro, then gemini-4 / plain flash, the light "lite" ones last; preview/image/tts/embedding models dropped."""
    bad = ("embed", "image", "tts", "audio", "live", "aqa", "learnlm", "gemma", "vision", "robotics", "computer-use")
    ok = [n for n in names if n.startswith("gemini") and not any(b in n for b in bad)]
    def score(n):
        ver = re.search(r"gemini-(\d+(?:\.\d+)?)", n)
        v = float(ver.group(1)) if ver else 0.0
        tier = 0 if "pro" in n else (2 if "lite" in n else 1)
        return (tier, -v, "preview" in n or "exp" in n, n)
    return sorted(dict.fromkeys(ok), key=score)


_GEM = None


def gemini_models(key):
    """The models this key really has (ListModels), strongest first; a fixed list when the list cannot be read."""
    global _GEM
    if _GEM is None:
        names = []
        try:
            with urllib.request.urlopen("https://generativelanguage.googleapis.com/v1beta/models?pageSize=200&key=" + key, timeout=30) as r:
                for m in json.loads(r.read().decode("utf-8")).get("models", []):
                    if "generateContent" in (m.get("supportedGenerationMethods") or []):
                        names.append(str(m.get("name", "")).replace("models/", ""))
        except Exception:
            pass
        _GEM = rank_gemini(names)[:3] or ["gemini-2.5-pro", "gemini-flash-latest", "gemini-3.1-flash-lite"]
    return _GEM


def providers():
    out = []
    if os.environ.get("GEMINI_API_KEY"):
        models = [os.environ["AI_FIX_MODEL"]] if os.environ.get("AI_FIX_MODEL") else gemini_models(os.environ["GEMINI_API_KEY"])
        for m in models:
            out.append(("gemini", "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions", os.environ["GEMINI_API_KEY"], m))
    if os.environ.get("NVIDIA_API_KEY"):
        out.append(("nvidia", "https://integrate.api.nvidia.com/v1/chat/completions", os.environ["NVIDIA_API_KEY"], "nvidia/nemotron-3-ultra-550b-a55b"))
        out.append(("nvidia", "https://integrate.api.nvidia.com/v1/chat/completions", os.environ["NVIDIA_API_KEY"], "nvidia/llama-3.1-nemotron-ultra-253b-v1"))
    return out


def chat(messages):
    """One model answer, trying each provider in turn; raises RuntimeError when all fail."""
    last = "no model key"
    for name, url, key, model in providers():
        for attempt in range(3):
            try:
                j = _post(url, key, {"model": model, "messages": messages, "temperature": 0.2, "max_tokens": 8000})
                txt = (j["choices"][0]["message"].get("content") or "").strip()
                if txt:
                    return txt
                last = "%s: empty answer" % model
            except urllib.error.HTTPError as e:
                last = "%s: HTTP %s" % (model, e.code)
                if e.code in (400, 401, 403, 404):
                    break
            except Exception as e:   # timeouts, resets
                last = "%s: %s" % (model, type(e).__name__)
            time.sleep(4 * (attempt + 1))
    raise RuntimeError(last)


def parse_action(text):
    """First JSON object in the reply (models sometimes add words or fences)."""
    t = text.strip()
    t = re.sub(r"^```(?:json)?|```$", "", t, flags=re.M).strip()
    i = t.find("{")
    while i != -1:
        depth, in_s, esc = 0, False, False
        for j in range(i, len(t)):
            c = t[j]
            if in_s:
                if esc:
                    esc = False
                elif c == "\\":
                    esc = True
                elif c == '"':
                    in_s = False
            elif c == '"':
                in_s = True
            elif c == "{":
                depth += 1
            elif c == "}":
                depth -= 1
                if depth == 0:
                    try:
                        return json.loads(t[i:j + 1])
                    except ValueError:
                        break
        i = t.find("{", i + 1)
    return None


# ---------------------------------------------------------------- actions
def act_list(a, cfg):
    rel = safe_path(a.get("path") or ".", cfg) if (a.get("path") or ".") not in (".", "./") else "."
    if rel is None:
        return "ERROR: path not allowed"
    base = ROOT if rel == "." else ROOT / rel
    if not base.exists():
        return "ERROR: no such path"
    files = []
    for p in sorted(base.rglob("*")):
        if p.is_file() and ".git/" not in p.as_posix() and "/build/" not in p.as_posix() and "__pycache__" not in p.as_posix():
            files.append(p.relative_to(ROOT).as_posix())
        if len(files) >= 300:
            break
    return "\n".join(files) or "(empty)"


def act_read(a, cfg):
    rel = safe_path(a.get("file", ""), cfg)
    if rel is None or not (ROOT / rel).is_file():
        return "ERROR: file not found or not allowed"
    lines = (ROOT / rel).read_text(encoding="utf-8", errors="replace").split("\n")
    s = max(1, int(a.get("start") or 1))
    e = min(len(lines), int(a.get("end") or s + 199), s + 399)
    return "%s (%d lines)\n" % (rel, len(lines)) + "\n".join("%d: %s" % (i + 1, lines[i]) for i in range(s - 1, e))


def act_search(a, cfg):
    try:
        rx = re.compile(a.get("regex", ""))
    except re.error as e:
        return "ERROR: bad regex: %s" % e
    base = a.get("path") or "."
    rel = "." if base in (".", "./") else safe_path(base, cfg)
    if rel is None:
        return "ERROR: path not allowed"
    out = []
    root = ROOT if rel == "." else ROOT / rel
    for p in sorted(root.rglob("*") if root.is_dir() else [root]):
        if not p.is_file() or ".git/" in p.as_posix() or "/build/" in p.as_posix() or p.stat().st_size > 2_000_000:
            continue
        try:
            for i, ln in enumerate(p.read_text(encoding="utf-8", errors="strict").split("\n")):
                if rx.search(ln):
                    out.append("%s:%d: %s" % (p.relative_to(ROOT).as_posix(), i + 1, ln.strip()[:200]))
                    if len(out) >= 60:
                        return "\n".join(out)
        except (UnicodeDecodeError, OSError):
            continue
    return "\n".join(out) or "(no match)"


def act_edit(a, cfg, changed):
    rel = safe_path(a.get("file", ""), cfg, write=True)
    if rel is None:
        return "ERROR: that file is outside the allowed folders/extensions (allowed: %s; protected files are never editable)" % ", ".join(cfg["allow"])
    p = ROOT / rel
    if not p.is_file():
        return "ERROR: file not found (use create for a new file)"
    old, new = a.get("old", ""), a.get("new", "")
    cur = p.read_text(encoding="utf-8")
    n = cur.count(old) if old else 0
    if n != 1:
        return "ERROR: 'old' text found %d times (need exactly 1). Read the file again and copy the text exactly." % n
    p.write_text(cur.replace(old, new), encoding="utf-8")
    changed.add(rel)
    return "OK: edited %s" % rel


def act_create(a, cfg, changed):
    rel = safe_path(a.get("file", ""), cfg, write=True)
    if rel is None:
        return "ERROR: that file is outside the allowed folders/extensions"
    p = ROOT / rel
    if p.exists():
        return "ERROR: file exists (use edit)"
    p.parent.mkdir(parents=True, exist_ok=True)
    p.write_text(a.get("content", ""), encoding="utf-8")
    changed.add(rel)
    return "OK: created %s" % rel


def run_validate(cfg):
    """(ok, text). The model keys are not passed to the commands."""
    env = {k: v for k, v in os.environ.items() if k not in KEY_VARS}
    outs = []
    for cmd in cfg["validate"]:
        log("$ " + cmd)
        try:
            r = subprocess.run(cmd, shell=True, cwd=str(ROOT), env=env, capture_output=True, text=True,
                               timeout=int(cfg.get("validate_timeout", 1500)))
            txt = (r.stdout or "") + (r.stderr or "")
            ok = r.returncode == 0
        except subprocess.TimeoutExpired:
            txt, ok = "TIMEOUT", False
        if not ok:
            errs = [l for l in txt.split("\n") if re.search(r"(^e: |error:|FAILED|Error|Exception|assert|Traceback|\.py\", line)", l)]
            return False, "FAILED: " + cmd + "\n" + "\n".join(errs[:40])[-3500:] + "\n--- tail ---\n" + txt[-2500:]
        outs.append("ok: " + cmd)
    return True, "\n".join(outs)


# ---------------------------------------------------------------- main loop
def run(request, tag, cfg, chat_fn=chat):
    """Returns (ok, summary_or_reason, changed_files)."""
    t_end = time.time() + TOTAL_SECONDS
    msgs = [{"role": "system", "content": SYSTEM},
            {"role": "user", "content": "Repository: %s\nAllowed folders: %s\nExtensions: %s\nNotes: %s\n\nOWNER'S REQUEST:\n%s" % (
                cfg.get("name", ""), ", ".join(cfg["allow"]), ", ".join(cfg["allow_ext"]), cfg.get("hint", ""), request[:6000])}]
    changed, dirty, validates, bad_replies = set(), False, 0, 0
    seen = set()   # 2.60.0: files really read; no edit before the place and its callers/tests were read
    for step in range(MAX_STEPS):
        if time.time() > t_end:
            return False, "समय सीमा (%d मिनट) पूरी हो गई" % (TOTAL_SECONDS // 60), changed
        try:
            reply = chat_fn(msgs)
        except RuntimeError as e:
            return False, "AI से जवाब नहीं मिला (%s)" % e, changed
        a = parse_action(reply)
        msgs.append({"role": "assistant", "content": reply[:6000]})
        if not isinstance(a, dict) or "action" not in a:
            bad_replies += 1
            if bad_replies > 6:
                return False, "AI सही JSON-क्रिया नहीं दे पाया", changed
            msgs.append({"role": "user", "content": "RESULT: reply with exactly one JSON action object."})
            continue
        kind = a.get("action")
        log("step %d: %s %s" % (step + 1, kind, a.get("file") or a.get("path") or ""))
        if kind == "list":
            res = act_list(a, cfg)
        elif kind == "read":
            res = act_read(a, cfg)
            if not str(res).startswith("ERROR"):
                seen.add(str(a.get("file", "")))
        elif kind == "search":
            res = act_search(a, cfg)
        elif kind in ("edit", "create") and "/src/test/" not in str(a.get("file", "")) and (len(seen) < 2 or (kind == "edit" and str(a.get("file", "")) not in seen)):
            res = ("ERROR: first read the file you change and at least one more related file (its callers or its test), and write a 2-line plan: "
                   "what is wrong, where, and how the test will prove it. Files read so far: %s" % (", ".join(sorted(seen)) or "none"))
        elif kind == "edit":
            res = act_edit(a, cfg, changed)
            dirty = dirty or res.startswith("OK")
        elif kind == "create":
            res = act_create(a, cfg, changed)
            dirty = dirty or res.startswith("OK")
        elif kind in ("validate", "finish"):
            summary = str(a.get("summary", "")).strip()
            if kind == "finish" and summary.upper().startswith("NOT DONE"):
                return False, summary, changed
            if kind == "finish" and not changed:
                return False, summary or "कोई बदलाव नहीं हुआ", changed
            if validates >= int(cfg.get("max_validate", 4)):
                return False, "जाँच %d बार चली, फिर भी ठीक नहीं हुई" % validates, changed
            validates += 1
            ok, txt = run_validate(cfg)
            dirty = False
            if kind == "finish" and ok:
                return True, summary or "बदलाव तैयार", changed
            res = ("VALIDATE PASSED. Now reply with finish." if ok else txt) + "\n(validate runs used: %d of %d)" % (validates, int(cfg.get("max_validate", 4)))
        else:
            res = "ERROR: unknown action"
        msgs.append({"role": "user", "content": "RESULT:\n" + str(res)[:12000]})
        if len(msgs) > 60:   # keep the start (task) and the recent steps
            msgs = msgs[:2] + msgs[-40:]
    return False, "कदमों की सीमा (%d) पूरी हो गई" % MAX_STEPS, changed


def git(*args, check=True):
    return subprocess.run(["git", *args], cwd=str(ROOT), capture_output=True, text=True, check=check)


def journal(text):
    """Writes one line to JOURNAL.md on branch `journal` (the 4G AI's memory/journal the app reads), so every outcome is remembered even when the phone is off.
    Never raises: a failed note must not fail the run."""
    if os.environ.get("AIFIX_NO_PUSH") == "1":
        return
    import tempfile
    d = tempfile.mkdtemp(prefix="jrnl")
    try:
        if git("fetch", "origin", "journal", check=False).returncode != 0:
            return
        git("worktree", "add", "-f", "-B", "journal-tmp", d, "origin/journal")
        f = pathlib.Path(d) / "JOURNAL.md"
        old = f.read_text(encoding="utf-8") if f.exists() else "# 4G AI जर्नल\n"
        when = time.strftime("%d %b %H:%M", time.gmtime(time.time() + 19800))
        f.write_text(old.rstrip() + "\n\n## " + when + " IST\n🤖 (GitHub ai-fix ने लिखा) " + text.strip()[:900] + "\n", encoding="utf-8")
        subprocess.run(["git", "add", "JOURNAL.md"], cwd=d, check=True)
        subprocess.run(["git", "-c", "user.name=appforge-ai-fix", "-c", "user.email=ai-fix@users.noreply.github.com", "commit", "-qm", "journal: ai-fix"], cwd=d, check=True)
        subprocess.run(["git", "push", "-q", "origin", "journal-tmp:journal"], cwd=d, check=True)
    except Exception as e:   # noqa
        log("journal note failed: %s" % e)


EVIDENCE = re.compile(r"(Exception|Traceback|HTTP\s?[45]\d\d|FAILED|error:|\bANR\b|OutOfMemory|SocketTimeout|\bat [A-Za-z_.]+\([A-Za-z]+\.kt:\d+\))")
NUM = re.compile(r"\d+(?:\.\d+)?")


def tuning_only(diff):
    """True when the diff only changes numbers (timeouts, limits, sizes) - a 'tuning' change, not a bug fix."""
    minus = [l[1:] for l in diff.splitlines() if l.startswith("-") and not l.startswith("---")]
    plus = [l[1:] for l in diff.splitlines() if l.startswith("+") and not l.startswith("+++")]
    if not minus or len(minus) != len(plus):
        return False
    return all(a != b and NUM.sub("#", a) == NUM.sub("#", b) for a, b in zip(minus, plus))


def gate(request, diff):
    """None = fine. Otherwise the reason a change is held back: numbers retuned with no evidence of a real problem and no owner order."""
    if "[मालिक-आदेश]" in request or EVIDENCE.search(request or ""):
        return None
    if tuning_only(diff or ""):
        return "सिर्फ़ संख्या (सीमा/समय/आकार) बदलने वाला सुधार है और अनुरोध में असली गड़बड़ी का सबूत नहीं (त्रुटि-पंक्ति / HTTP कोड / फ़ेल टेस्ट)। आप ही चाहते हैं तो अनुरोध में '[मालिक-आदेश]' लिखें।"
    return None


def current_diff(changed):
    try:
        r = subprocess.run(["git", "diff", "HEAD", "-U0", "--", *sorted(changed)], cwd=str(ROOT), capture_output=True, text=True, timeout=60)
        return r.stdout if r.returncode == 0 else ""
    except Exception:
        return ""


LESSONS_FILE = "docs/LESSONS.md"
WORD = re.compile(r"[^\s\.,;:!?()\[\]{}\"'|\-]{3,}")


def lessons_lines(limit=40):
    try:
        lines = [l.strip() for l in (ROOT / LESSONS_FILE).read_text(encoding="utf-8").splitlines() if l.strip().startswith("- ")]
    except Exception:
        return []
    return lines[-limit:]


def repeats_a_lesson(request, lines, threshold=0.5):
    """A request that is (almost) the same as a change that was already reverted is held back."""
    rq = set(w.lower() for w in WORD.findall(request or ""))
    if not rq:
        return None
    for l in lines:
        subj = l.split("|")[1] if l.count("|") >= 1 else l
        sw = set(w.lower() for w in WORD.findall(subj))
        if sw and len(rq & sw) >= 3 and len(rq & sw) / float(min(len(rq), len(sw))) >= threshold:
            return l[:200]
    return None


def fixes_last_24h():
    try:
        r = subprocess.run(["git", "log", "origin/main", "--since=24 hours ago", "--format=%s"], cwd=str(ROOT), capture_output=True, text=True, timeout=60)
        return sum(1 for l in r.stdout.splitlines() if l.startswith("ai-fix:"))
    except Exception:
        return 0


def pre_check(request, cfg, lines, done_today):
    """None = go ahead; otherwise why the request is not even tried."""
    if "[मालिक-आदेश]" in (request or ""):
        return None
    cap = int(cfg.get("daily_max", 10))
    if done_today >= cap:
        return "आज %d सुधार लग चुके (सीमा %d) — कल या '[मालिक-आदेश]' के साथ" % (done_today, cap)
    hit = repeats_a_lesson(request, lines)
    if hit:
        return "यह लगभग वही सुधार है जो पहले पलटा जा चुका है: " + hit
    return None


REVIEW = """You review ONE code change for the owner of an app. Answer ONLY with JSON: {"ok": true|false, "why": "one short sentence in simple Hindi"}.
ok=true only when ALL hold: the change does exactly what the owner asked (nothing more), the problem it fixes is visible in the diff or request,
it does not reduce what the app can do, it does not just retune numbers without evidence, and a test in the diff checks the new behaviour."""


def review(request, diff, chat_fn=None):
    """2.60.0: a second model reads the request and the diff; (ok, why). Any doubt or failure = not ok."""
    msgs = [{"role": "system", "content": REVIEW}, {"role": "user", "content": "OWNER'S REQUEST:\n" + request[:4000] + "\n\nDIFF:\n" + diff[:14000]}]
    try:
        txt = (chat_fn or chat_review)(msgs)
    except Exception as e:
        return False, "दूसरी AI से जाँच नहीं हो पाई (%s)" % type(e).__name__
    m = re.search(r"\{.*\}", txt or "", re.S)
    try:
        j = json.loads(m.group(0)) if m else {}
    except Exception:
        j = {}
    if j.get("ok") is True:
        return True, str(j.get("why", ""))[:200]
    return False, (str(j.get("why", "")) or "दूसरी AI ने साफ़ हाँ नहीं कहा")[:200]


def chat_review(messages):
    """The reviewer is a different model from the writer where possible: NVIDIA first, then Gemini."""
    ps = providers()
    order = [p for p in ps if p[0] == "nvidia"] + [p for p in ps if p[0] != "nvidia"]
    last = "no model"
    for name, url, key, model in order:
        try:
            j = _post(url, key, {"model": model, "messages": messages, "temperature": 0.0, "max_tokens": 600})
            txt = (j["choices"][0]["message"].get("content") or "").strip()
            if txt:
                return txt
        except Exception as e:
            last = "%s: %s" % (model, type(e).__name__)
    raise RuntimeError(last)


def hold_reason(changed, diff, request, review_fn=review):
    """None = sure enough to go on main by itself. Otherwise why it waits for the owner's 'लगाओ'."""
    code = [f for f in changed if f.endswith(".kt") and "/src/test/" not in f]
    tests = [f for f in changed if "/src/test/" in f]
    if code and not tests:
        return "कोड बदला पर उसे साबित करने वाला नया टेस्ट नहीं जुड़ा"
    ok, why = review_fn(request, diff)
    if not ok:
        return "दूसरी AI की जाँच: " + why
    return None


def no_test_note(changed):
    code = [f for f in changed if f.endswith(".kt") and "/src/test/" not in f and "app/src/main" in f]
    tests = [f for f in changed if "/src/test/" in f]
    return " ⚠ नया टेस्ट नहीं जुड़ा" if code and not tests else ""


def main():
    request = os.environ.get("AIFIX_REQUEST", "").strip()
    tag = re.sub(r"[^A-Za-z0-9_-]", "", os.environ.get("AIFIX_TAG", "")) or time.strftime("%Y%m%d-%H%M%S")
    if not request:
        annotate("error", "AIFIX_FAIL", "अनुरोध ख़ाली है")
        return 1
    if not providers():
        annotate("error", "AIFIX_FAIL", "GitHub Secrets में NVIDIA_API_KEY या GEMINI_API_KEY नहीं है (Settings → Secrets and variables → Actions)")
        return 1
    cfg = load_cfg()
    why = pre_check(request, cfg, lessons_lines(), fixes_last_24h())
    if why:
        annotate("error", "AIFIX_FAIL", "NOT DONE: " + why)
        journal("⛔ सुधार नहीं आज़माया (%s): %s | अनुरोध: %s" % (tag, why[:250], request.strip().split("\n")[0][:150]))
        return 1
    original_request = request
    lessons_txt = "\n".join(lessons_lines())
    if lessons_txt:
        request = request + "\n\nPAST MISTAKES (reverted earlier - never repeat):\n" + lessons_txt
    ok, summary, changed = run(request, tag, cfg)
    if ok:
        summary += no_test_note(changed)
    if ok:
        held = gate(original_request, current_diff(changed))   # B: a build that passes is not proof that the change was needed
        if held:
            ok, summary = False, "NOT DONE: " + held
    if not ok:
        annotate("error", "AIFIX_FAIL", summary)
        journal("❌ सुधार नहीं बना (%s): %s | अनुरोध: %s" % (tag, summary[:300], request.strip().split("\n")[0][:150]))
        return 1
    held = hold_reason(changed, current_diff(changed), original_request) if not os.environ.get("AIFIX_NO_REVIEW") else None
    branch = "self/" + tag
    git("config", "user.name", "appforge-ai-fix")
    git("config", "user.email", "ai-fix@users.noreply.github.com")
    git("checkout", "-b", branch)
    git("add", "--", *sorted(changed))
    msg = "ai-fix: " + summary.split("\n")[0][:90] + "\n\n" + summary[:600] + "\n\nफ़ाइलें: " + ", ".join(sorted(changed))
    git("commit", "-m", msg)
    if os.environ.get("AIFIX_NO_PUSH") != "1":
        r = git("push", "origin", branch, check=False)
        if r.returncode != 0:
            annotate("error", "AIFIX_FAIL", "शाखा push नहीं हुई: " + (r.stderr or "")[-300:])
            return 1
    merged = ""
    if held:   # 2.60.0: not sure enough: the branch waits, the phone asks the owner once ("लगाओ")
        annotate("notice", "AIFIX_OK", "%s | %s | %s | HELD: %s" % (branch, summary.split("\n")[0][:200], ", ".join(sorted(changed)), held[:200]))
        journal("⏸ सुधार बना पर पक्का नहीं, आपकी 'लगाओ' का इंतज़ार (%s): %s | कारण: %s" % (branch, summary[:200], held[:200]))
        return 0
    if os.environ.get("AIFIX_MERGE") == "1" and os.environ.get("AIFIX_NO_PUSH") != "1":
        # The runner itself puts the green change on main, so nothing depends on the phone staying open.
        try:
            git("fetch", "origin", "main")
            if git("merge-base", "--is-ancestor", "origin/main", "HEAD", check=False).returncode != 0:   # main moved meanwhile: put our commit on top of it
                r = git("rebase", "origin/main", check=False)
                if r.returncode != 0:
                    git("rebase", "--abort", check=False)
                    annotate("notice", "AIFIX_OK", "%s | %s | शाखा तैयार पर main से टकराव, अपने-आप नहीं जुड़ी: %s" % (branch, summary.split("\n")[0][:150], ((r.stdout or "") + (r.stderr or ""))[-160:].replace("\n", " ")))
                    journal("⚠ सुधार बना पर main में नहीं जुड़ा (टकराव), शाखा %s: %s" % (branch, summary[:300]))
                    return 0
            r = git("push", "origin", "HEAD:main", check=False)
            merged = "MERGED" if r.returncode == 0 else ""
            if not merged:
                annotate("notice", "AIFIX_OK", "%s | %s | main में push नहीं हुआ: %s" % (branch, summary.split("\n")[0][:150], (r.stderr or "")[-150:]))
                return 0
        except subprocess.CalledProcessError as e:
            annotate("notice", "AIFIX_OK", "%s | %s | मिलाना नहीं हुआ" % (branch, summary.split("\n")[0][:150]))
            return 0
    annotate("notice", "AIFIX_OK", "%s | %s | %s%s" % (branch, summary.split("\n")[0][:200], ", ".join(sorted(changed)), (" | " + merged) if merged else ""))
    journal(("✅ main में गया" if merged else "⚠ शाखा तैयार, main में नहीं गया") + " (%s): %s | फ़ाइलें: %s | अनुरोध: %s" % (branch, summary[:300], ", ".join(sorted(changed)), request.strip().split("\n")[0][:150]))
    return 0


if __name__ == "__main__":
    sys.exit(main())
