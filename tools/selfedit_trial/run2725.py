"""Replays 4G AI 2.72.5 SelfEdit on a GitHub runner with the app's AIs: the app finds the files that hold the quoted sentence,
keeps a changed file in the next try, only the big model writes, and a red check plus the last change go back (3 rounds at most).
Source is a local clone at a fixed commit (optionally with a planted fault); the judge test is copied in only to judge."""
import json, os, re, sys, subprocess, shutil, difflib, pathlib, time
os.environ.setdefault("V2724", "1")
sys.path.insert(0, os.path.dirname(__file__))
import run as R

BIG = "nvidia:nvidia/nemotron-3.5-super-vl-120b-a12b"
SMALL = ["nvidia:nvidia/nemotron-3.5-super-vl-120b-a12b", "nvidia:nvidia/nemotron-3-nano-omni-30b-a3b-reasoning", "gemini:gemini-3.1-flash-lite"]

def phrases(text):
    out = []
    for m in re.finditer(r'(?=["“”]([^"“”\n]{4,90})["“”])|(?=[\'‘’]([^\'‘’\n]{4,90})[\'‘’])', text):
        q = (m.group(1) or m.group(2) or "").strip()
        if len(q) >= 4 and not all(c.isdigit() or c.isspace() or c in ".,:+-%" for c in q) and q not in out: out.append(q)
    return out[:16]

def rank(files, ph):
    keys = [k for p in ph for k in ([p] + ([p.replace("None", "%s")] if "None" in p else []))]
    r = [(f, sum(1 for k in keys if k in t)) for f, t in files.items() if not f.startswith("tests/") and "/test_" not in f]
    return sorted([x for x in r if x[1] > 0], key=lambda x: -x[1])

_last = {}
_http0 = R.http
def _http(url, data=None, headers=None, timeout=180):
    c, t = _http0(url, data, headers, timeout)
    if "nvidia" in url: _last["raw"] = t
    return c, t
R.http = _http
def why_empty():
    try:
        j = json.loads(_last.get("raw", "{}")); ch = j["choices"][0]
        return "finish=%s usage=%s reasoning=%d chars" % (ch.get("finish_reason"), j.get("usage"), len(str(ch["message"].get("reasoning_content") or ch["message"].get("reasoning") or "")))
    except Exception as e: return "raw: " + _last.get("raw", "")[:200]

def ask_big(prompt):
    body = {"model": BIG.split(":", 1)[1], "messages": [{"role": "system", "content": R.SYS}, {"role": "user", "content": prompt}], "max_tokens": 8000, "temperature": 0.2,
            "chat_template_kwargs": {"enable_thinking": True}, "reasoning_budget": 3000}
    t0 = time.time()
    c, t = R.http("https://integrate.api.nvidia.com/v1/chat/completions", json.dumps(body).encode(), {"Content-Type": "application/json", "Authorization": "Bearer " + os.environ["NVIDIA_API_KEY"]}, timeout=300)
    if c != 200: return None, "HTTP %s %s" % (c, t[:200]), time.time() - t0
    try: return json.loads(t)["choices"][0]["message"].get("content") or "", None, time.time() - t0
    except Exception: return None, "parse " + t[:200], time.time() - t0

def ask_json(lanes, prompt, ok):
    why = []
    for lane in lanes:
        if lane.startswith("gemini:") and not os.environ.get("GEMINI_API_KEY"): continue
        a, err, sec = ask_big(prompt) if lane == BIG and lanes[0] == BIG and len(lanes) <= 2 and lanes == [BIG] * len(lanes) else R.ask(lane, prompt)
        if err: why.append("%s: %s" % (lane, err[:60])); continue
        j = R.js(a or "")
        if j is not None and ok(j): return j, "%s (%.0fs)" % (lane.split("/")[-1], sec)
        why.append("%s: %s [%s, prompt %d chars]" % (lane, "empty" if not (a or "").strip() else "bad JSON", why_empty(), len(prompt)))
    return None, "; ".join(why)

def load(root):
    out = {}
    for p in pathlib.Path(root).rglob("*.py"):
        rel = p.relative_to(root).as_posix()
        if rel.startswith(("backend/", "src/", "tests/")) and "__pycache__" not in rel:
            try: out[rel] = p.read_text(encoding="utf-8")
            except Exception: pass
    return out

def propose(files, request, lock, keep):
    log = []
    names = sorted(files)
    ph = phrases(request); found = rank(files, ph)
    log.append("phrases: %s" % ph[:6])
    log.append("found by search: %s" % [f for f, _ in found[:6]])
    shown_names = [n for n in names if R.allowed(n)] if lock else names
    forced_all = [f for f, _ in found][:3]
    forced = [f for f in forced_all if f in shown_names]
    if lock and forced_all and not forced:
        return log + ["STOP locked: the quoted words are in %s, which is locked (the app names it and stops)" % forced_all], None, None
    keep = [k for k in keep if k in shown_names]
    note = "" if not (forced or keep) else "\nऐप ने ख़ुद पक्का किया है कि ये फ़ाइलें ज़रूर देखनी हैं (आपकी बताई बात इनमें लिखी है, या पिछली कोशिश ने इन्हें बदला): " + ", ".join(dict.fromkeys(forced + keep)) + (" (और %d फ़ाइलों में भी मिली)" % (len(found) - 3) if len(found) > 3 else "")
    guide = R.GUIDE
    pick = guide + "\n\nBOT KING (Python 3.9) की फ़ाइलें: " + ", ".join(shown_names[:400]) + note + "\nमालिक का अनुरोध: " + request + \
        "\nकौन सी (अधिकतम 5) फ़ाइलें बदलनी पड़ेंगी (पूरा पाथ), और बड़ी फ़ाइल में कोड खोजने के 3-6 शब्द/फ़ंक्शन-नाम? सिर्फ़ यह JSON: {\"files\":[\"%s\"],\"words\":[\"शब्द\"]}" % shown_names[0]
    pj, who = ask_json(SMALL, pick, lambda j: isinstance(j.get("files"), list))
    if pj is None: return log + ["STOP pick: " + who], None, None
    picked = [f for f in pj.get("files", []) if f in shown_names]
    want = list(dict.fromkeys(forced + keep + picked))[:5]; words = pj.get("words", [])
    log.append("pick by %s: AI=%s -> shown=%s" % (who, pj.get("files"), want))
    if not want: return log + ["STOP: no file"], None, None
    shown = {n: (R.excerpt_new(files[n], ph + R.anchors(request) + words + R.words(request)) if len(files[n]) > R.PER_FILE else files[n]) for n in want}
    room = 60000
    for k in list(shown):
        if room <= 0: shown.pop(k); continue
        if len(shown[k]) > room: shown[k] = shown[k][:room] + "\n…"
        room -= len(shown[k])
    code = "\n\n".join("=== %s%s ===\n%s" % (k, " (बड़ी फ़ाइल: सिर्फ़ ज़रूरी टुकड़े; … = बीच का कोड छूटा) " if len(files[k]) > R.PER_FILE else "", v) for k, v in shown.items())
    fmt = "सिर्फ़ यह JSON: {\"line\":\"वह असली कोड-लाइन (अक्षरशः) जो ग़लत चीज़ छापती/बनाती है\",\"summary\":\"हिंदी में 1-2 वाक्य\",\"edits\":[{\"file\":\"%s\",\"old\":\"कोड का सटीक टुकड़ा जो पूरी फ़ाइल में ठीक एक बार है\",\"new\":\"उसकी जगह नया टुकड़ा\"}]}. अधिकतम 12 edits; old अक्षरशः (सफ़ेद जगह समेत) और अनूठा हो; Python 3.9 में सही चले; कुछ और न बदलें; टेस्ट न तोड़ें। पहले line में वह लाइन लिखो, फिर बदलाव उसी लाइन पर करो।" % want[0]
    plan, who = ask_json([BIG, BIG], guide + "\n\nकोड:\n%s\n\nमालिक का अनुरोध: %s\n%s" % (code, request, fmt), lambda j: isinstance(j.get("edits"), list))
    if plan is None: return log + ["STOP: big model wrote nothing (%s); small models never write" % who], None, None
    log.append("edit by %s: %s" % (who, plan.get("summary", "")))
    rp = "कोड:\n%s\n\nअनुरोध: %s\nप्रस्तावित बदलाव: %s\nइसे जाँचो: क्या old हर जगह फ़ाइल में ठीक एक बार है? क्या Python 3.9 चलेगा? क्या कुछ तोड़ेगा या टेस्ट फेल करेगा? ज़रूरत हो तो सुधारकर, वरना वही, उसी JSON रूप में लौटाओ।\n%s" % (code, request, json.dumps(plan, ensure_ascii=False), fmt)
    r2, who2 = ask_json([BIG, BIG], guide + "\n\n" + rp, lambda j: isinstance(j.get("edits"), list) and bool(str(j.get("line", "")).strip()))
    if r2: plan = r2; log.append("review by " + who2)
    edits = plan.get("edits") or []
    if not edits or len(edits) > 12: return log + ["STOP: edit count %d" % len(edits)], None, None
    out = dict(files)
    for e in edits:
        f, old, new = e.get("file", ""), e.get("old", ""), e.get("new", "")
        if lock and not R.allowed(f): return log + ["LOCK: " + f], None, None
        if R.pct_change(str(old), str(new)): return log + ["STOP pct"], None, None
        if not R.anchored(files.get(f, ""), str(plan.get("line", "")), request): return log + ["STOP proof (quoted output): %r" % str(plan.get("line", ""))[:160]], None, None
        if not R.near(files.get(f, ""), str(plan.get("line", "")), old): return log + ["STOP proof: line=%r not found or edit far from it" % str(plan.get("line", ""))[:160]], None, None
        if f not in shown: return log + ["STOP: file not given: " + f], None, None
        if not old or old == new: return log + ["STOP: empty/same edit"], None, None
        n = out[f].count(old)
        if n != 1: return log + ["STOP: old found %d times in %s" % (n, f)], None, None
        out[f] = out[f].replace(old, new)
    changed = {f: out[f] for f in out if out[f] != files[f]}
    for f, t in changed.items():
        log.append("DIFF %s:\n" % f + "".join(difflib.unified_diff(files[f].splitlines(True), t.splitlines(True), f, f, n=1))[:3000])
    last = "\n".join("%s:\n- %s\n+ %s" % (e.get("file"), str(e.get("old"))[:300], str(e.get("new"))[:300]) for e in edits)
    return log, changed, last

def judge(clone, changed, job):
    work = clone + "-judge"
    shutil.rmtree(work, ignore_errors=True); shutil.copytree(clone, work, symlinks=True)
    for f, t in changed.items(): pathlib.Path(work, f).write_text(t, encoding="utf-8")
    for j in job.get("judge_files", []): shutil.copy(os.path.join(os.path.dirname(__file__), j), os.path.join(work, "tests", os.path.basename(j)))
    if job.get("judge_from"): subprocess.run("git -C %s show %s > tests/%s" % (clone, job["judge_from"], job["judge_test"]), shell=True, cwd=work)
    p = subprocess.run(job["judge_cmd"], shell=True, cwd=work, capture_output=True, text=True, env=dict(os.environ, PYTHONPATH="src:backend:."))
    tail = "\n".join(l for l in (p.stdout + p.stderr).splitlines() if l.startswith(("E ", "FAILED", "ERROR")) or "passed" in l or "failed" in l or "Error" in l)[-1800:]
    return p.returncode == 0, tail

def run_job(job, clone):
    files = load(clone)
    for pl in job.get("plant", []):
        assert files[pl["file"]].count(pl["old"]) == 1, ("plant", pl["file"])
        files[pl["file"]] = files[pl["file"]].replace(pl["old"], pl["new"])
        pathlib.Path(clone, pl["file"]).write_text(files[pl["file"]], encoding="utf-8")
    ok0, tail0 = judge(clone, {}, job)
    print("judge before: %s | %s" % ("GREEN" if ok0 else "RED", tail0.splitlines()[-1] if tail0 else ""))
    req, keep, last = job["request"], [], ""
    for rnd in range(1, 4):
        print("-- round %d" % rnd)
        log, changed, lastc = propose(files, req, job.get("lock", False), keep)
        for l in log: print(l)
        if changed is None:
            if any(l.startswith(("STOP locked", "STOP: big model")) for l in log): print("RESULT: stopped (%s)" % log[-1][:120]); return
            print("RESULT round %d: no change" % rnd)
            if rnd == 3: print("RESULT: stopped after 3 rounds, nothing changed"); return
            req = job["request"] + "\n(पिछली कोशिश में कोई बदलाव नहीं बना: " + log[-1][:300] + ")"
            continue
        ok, tail = judge(clone, changed, job)
        print("judge: %s\n%s" % ("GREEN" if ok else "RED", tail))
        if ok: print("RESULT: GREEN in round %d, files %s" % (rnd, list(changed))); return
        keep, last = list(changed), lastc
        if rnd == 3: print("RESULT: still red after 3 rounds"); return
        req = job["request"] + "\n(पिछली कोशिश CI में फेल हुई।\nतुम्हारे पिछले बदलाव ने यह किया (यह काम नहीं आया, इसे मत दोहराओ):\n" + last[:1200] + "\nCI की असली ग़लतियाँ:\n" + tail[-1200:] + "\nइस बार इन्हीं ग़लतियों को ठीक करो, कम और सुरक्षित बदलाव करो।)"

if __name__ == "__main__":
    jobs = json.load(open(sys.argv[1], encoding="utf-8"))
    only = os.environ.get("JOB", "")
    for job in [j for j in jobs if not only or j["id"] == only]:
        clone = "/tmp/vk-" + job["id"]
        shutil.rmtree(clone, ignore_errors=True)
        subprocess.run("git init -q %s && git -C %s remote add origin https://github.com/vaishnavi596/volume-king && git -C %s fetch -q --depth 2 origin %s && git -C %s checkout -q FETCH_HEAD" % (clone, clone, clone, job["ref"], clone), shell=True, check=True)
        if job.get("judge_from"): subprocess.run("git -C %s fetch -q --depth 1 origin %s" % (clone, job["judge_from"].split(":")[0]), shell=True)
        print("\n==== %s (lock %s) ====" % (job["id"], "on" if job.get("lock") else "off"))
        try: run_job(job, clone)
        except Exception as e: print("CRASH", type(e).__name__, e)
