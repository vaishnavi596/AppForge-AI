"""Replays 4G AI 2.72.3 SelfEdit.propose (BOT KING / TV) on a GitHub runner with the owner's AI keys from repo secrets.
Same file filter, same prompts, same excerpt and the same exact-once apply rule. It writes nothing to any repo: it prints the result
and saves the patched files as an artifact."""
import json, os, re, sys, base64, urllib.request, difflib, time, pathlib

SYS = "आप अनुभवी सॉफ़्टवेयर इंजीनियर हैं। सिर्फ़ मांगा गया JSON लौटाएँ, कोई और शब्द नहीं। कोड सिर्फ़ उन्हीं फ़ाइलों से लें जो आपको दी गईं; कोई नाम गढ़ें नहीं।"
MAX_FILES, PER_FILE, EXCERPT_TOTAL, MAX_EDITS = 5, 45000, 45000, 12
TARGETS = {
    "BK": dict(key="BOT KING", repo="vaishnavi596/volume-king", base="pilot/v1-pure-original-clone-phone-20261120", prefixes=["backend/", "src/", "tests/"], exts=[".py"], lang="Python 3.9"),
    "TV": dict(key="TV ऐप", repo="vaishnavi596/tv-app", base="main", prefixes=["src/", "tools/", "tests/"], exts=[".py"], lang="Python (Flet)"),
}
GH = os.environ.get("GITHUB_TOKEN", "")
V2724 = os.environ.get("V2724") == "1"
ALLOW = ["backend/server_report.py", "src/v3_morning_page.py", "src/crypto_page.py", "src/v3_server_desk.py", "src/i18n.py"]
GUIDE = open(os.path.join(os.path.dirname(__file__), "bk_guide.txt"), encoding="utf-8").read() if V2724 else ""
FREE = False   # supervised run outside the app: no allow-list, no rule-word refusal (the owner asked for this one fault)
def allowed(p):
    if FREE: return bool(p) and ".." not in p and not p.startswith("/")
    if not p or ".." in p or "\\" in p or p.startswith("/") or "//" in p or p.startswith("./") or "/./" in p or any(c.isspace() for c in p): return False
    return p in ALLOW
def words(text):
    out = []
    for tok in re.split(r"[^\w\u0900-\u097F]+", text):
        if len(tok) >= 3 and tok not in out: out.append(tok)
        for m in re.findall(r"[A-Za-z0-9_]{3,}|[\u0900-\u097F]{2,}", tok):
            if m != tok and m not in out: out.append(m)
    return out
def line_at(file, line):
    key = next((x.strip() for x in line.split("\n") if x.strip()), None)
    if not key: return -1
    return next((i for i, x in enumerate(file.split("\n")) if key in x.strip()), -1)

RULE = re.compile(r"(?i)स्टॉप|टारगेट|लॉट|ऑर्डर|डेल्टा|डेमो|अपडेटर|stop|target|\blot\b|order|delta|demo|updater|leverage|लीवरेज")
def pct_change(old, new):
    r = re.compile(r"(\d+(?:\.\d+)?)\s*%")
    return r.findall(old) != r.findall(new)

def near(file, line, old, span=12):
    ln, oi = line_at(file, line), file.find(old)
    if not line.strip() or ln < 0 or oi < 0: return False
    on = file[:oi].count("\n")
    return on - span <= ln <= on + old.count("\n") + span
CODE_LANES = ["nvidia:nvidia/nemotron-3.5-super-vl-120b-a12b", "nvidia:nvidia/nemotron-3-nano-omni-30b-a3b-reasoning", "gemini:gemini-3.1-flash-lite"]
def ask_code(prompt, ok):
    why = []
    for lane in CODE_LANES:
        if lane.startswith("gemini:") and not os.environ.get("GEMINI_API_KEY"): continue
        a, err, sec = ask(lane, prompt)
        if err: why.append("%s: %s" % (lane, err[:60])); continue
        j = js(a or "")
        if j is not None and ok(j): return j, "%s (%.0fs)" % (lane, sec)
        why.append("%s: %s" % (lane, "empty" if not (a or "").strip() else "bad JSON"))
    return None, "; ".join(why)

def http(url, data=None, headers=None, timeout=180):
    req = urllib.request.Request(url, data=data, headers=headers or {})
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return r.status, r.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", "replace")
    except Exception as e:
        return -1, type(e).__name__ + " " + str(e)

def gh(url, raw=False):
    h = {"Authorization": "Bearer " + GH, "Accept": "application/vnd.github.raw" if raw else "application/vnd.github+json"}
    return http(url, headers=h)

def ask(lane, prompt):
    t0 = time.time()
    if lane.startswith("gemini:"):
        model = lane.split(":", 1)[1]
        body = {"systemInstruction": {"parts": [{"text": SYS}]}, "contents": [{"role": "user", "parts": [{"text": prompt}]}]}
        c, t = http("https://generativelanguage.googleapis.com/v1beta/models/%s:generateContent?key=%s" % (model, os.environ["GEMINI_API_KEY"]),
                    json.dumps(body).encode(), {"Content-Type": "application/json"}, timeout=240)
        if c != 200: return None, "HTTP %s %s" % (c, t[:200]), time.time() - t0
        try: return "".join(p.get("text", "") for p in json.loads(t)["candidates"][0]["content"]["parts"]), None, time.time() - t0
        except Exception as e: return None, "parse " + t[:200], time.time() - t0
    model = lane.split(":", 1)[1]
    body = {"model": model, "messages": [{"role": "system", "content": SYS}, {"role": "user", "content": prompt}], "max_tokens": 8000, "temperature": 0.2}
    c, t = http("https://integrate.api.nvidia.com/v1/chat/completions", json.dumps(body).encode(),
                {"Content-Type": "application/json", "Authorization": "Bearer " + os.environ["NVIDIA_API_KEY"]}, timeout=300)
    if c != 200: return None, "HTTP %s %s" % (c, t[:200]), time.time() - t0
    try: return json.loads(t)["choices"][0]["message"].get("content") or "", None, time.time() - t0
    except Exception: return None, "parse " + t[:200], time.time() - t0

def js(text):
    try: return json.loads(text[text.index("{"): text.rindex("}") + 1])
    except Exception: return None

def excerpt_new(src, words):
    lines = src.split("\n"); low = [l.lower() for l in lines]
    w = []
    for x in words:
        x = x.lower()
        if len(x) >= 3 and x not in w: w.append(x)
    per = sorted([idx for idx in ([i for i in range(len(low)) if k in low[i]] for k in w) if idx], key=len)
    hits = []
    for idx in per:
        for i in idx[:3]:
            if i not in hits: hits.append(i)
        if len(hits) >= 12: break
    keep = set()
    for h in hits:
        t = lines[h].lstrip()
        if t.startswith(("def ", "fun ", "class ")):
            ind = len(lines[h]) - len(t); e = h + 1
            while e < len(lines) and e - h < 160 and (not lines[e].strip() or len(lines[e]) - len(lines[e].lstrip()) > ind): e += 1
            keep.update(range(max(0, h - 3), e))
        else: keep.update(j for j in range(h - 40, h + 41) if 0 <= j < len(lines))
    keep = sorted(keep) or list(range(min(150, len(lines))))
    out, prev = [], -2
    for j in keep:
        if j != prev + 1: out.append("…")
        out.append(lines[j]); prev = j
        if sum(len(x) + 1 for x in out) > EXCERPT_TOTAL: break
    return "\n".join(out) + "\n"

def anchors(request):
    out = []
    for q in re.findall(r"['\"‘’“”]([^'\"‘’“”\n]{3,60})['\"‘’“”]", request):
        if "None" in q:
            a = q.replace("None", "%s").strip()
            if a not in out: out.append(a)
    return out

def anchored(file, line, request):
    a = anchors(request)
    if not a: return True
    n = line_at(file, line)
    if n < 0: return False
    ls = file.split("\n")
    win = "\n".join(ls[max(0, n - 3): n + 4 + line.strip().count("\n")])
    return any(an in win or (lambda p: bool(p) and all(x in win for x in p))([x.strip() for x in an.split("%s") if len(x.strip()) >= 2]) for an in a)

def excerpt(src, words):
    lines = src.split("\n")
    w = [x.lower() for x in words if len(x) >= 3]
    hits = [i for i in range(len(lines)) if any(k in lines[i].lower() for k in w)][:10]
    keep = sorted({j for i in hits for j in range(i - 40, i + 41) if 0 <= j < len(lines)}) or list(range(min(150, len(lines))))
    out, prev = [], -2
    for j in keep:
        if j != prev + 1: out.append("…")
        out.append(lines[j]); prev = j
        if sum(len(x) + 1 for x in out) > EXCERPT_TOTAL: break
    return "\n".join(out) + "\n"

def propose(tk, lane, request, outdir):
    t = TARGETS[tk]; log = []
    c, txt = gh("https://api.github.com/repos/%s/git/trees/%s?recursive=1" % (t["repo"], t["base"].replace("/", "%2F")))
    tree = json.loads(txt).get("tree", [])
    names = [o["path"] for o in tree if o["type"] == "blob" and any(o["path"].startswith(p) for p in t["prefixes"]) and any(o["path"].endswith(e) for e in t["exts"]) and "__pycache__" not in o["path"]]
    if V2724 and tk == "BK": names = [n for n in names if allowed(n)]
    log.append("files offered: %d (first 400 shown to the AI)" % len(names))
    pick_prompt = ("%s (%s) की फ़ाइलें: " % (t["key"], t["lang"])) + ", ".join(names[:400]) + "\nमालिक का अनुरोध: " + request + \
        "\nकौन सी (अधिकतम %d) फ़ाइलें बदलनी पड़ेंगी (पूरा पाथ), और बड़ी फ़ाइल में कोड खोजने के 3-6 शब्द/फ़ंक्शन-नाम? सिर्फ़ यह JSON: {\"files\":[\"%s\"],\"words\":[\"शब्द\"]}" % (MAX_FILES, names[0])
    bk = V2724 and tk == "BK"
    if bk and not FREE and RULE.search(request): return ["STOP rule-ask: trade rules are not changed from the phone"]
    if bk:
        pj, who = ask_code(GUIDE + "\n\n" + pick_prompt, lambda j: isinstance(j.get("files"), list))
        if pj is None: return log + ["STOP pick: " + who]
        sec = 0; log.append("pick by " + who)
    else:
        a, err, sec = ask(lane, pick_prompt)
        if err: return log + ["pick FAILED: " + err]
        pj = js(a) or {}
    want = [f for f in pj.get("files", []) if f in names][:MAX_FILES]; words = pj.get("words", [])
    log.append("pick (%.0fs): files=%s words=%s" % (sec, want, words))
    if not want: return log + ["STOP: कोई चुनने लायक फ़ाइल नहीं (ताला या AI तय नहीं कर पाया). picked=" + json.dumps(pj.get("files"), ensure_ascii=False)[:200]]
    src, shown = {}, {}
    for n in want:
        c, body = gh("https://api.github.com/repos/%s/contents/%s?ref=%s" % (t["repo"], n, t["base"].replace("/", "%2F")), raw=True)
        src[n] = body
        shown[n] = (excerpt_new(body, anchors(request) + words + globals()["words"](request)) if V2724 else excerpt(body, words + re.split(r"[^\w]+", request))) if len(body) > PER_FILE else body
        log.append("  %s: %d chars, %s" % (n, len(body), "EXCERPT %d chars" % len(shown[n]) if len(body) > PER_FILE else "whole"))
    code = "\n\n".join("=== %s%s ===\n%s" % (k, " (बड़ी फ़ाइल: सिर्फ़ ज़रूरी टुकड़े; … = बीच का कोड छूटा) " if len(src[k]) > PER_FILE else "", v) for k, v in shown.items())
    fmt = "सिर्फ़ यह JSON: {\"summary\":\"हिंदी में 1-2 वाक्य\",\"edits\":[{\"file\":\"%s\",\"old\":\"कोड का सटीक टुकड़ा जो पूरी फ़ाइल में ठीक एक बार है\",\"new\":\"उसकी जगह नया टुकड़ा\"}]}. अधिकतम %d edits; old अक्षरशः (सफ़ेद जगह समेत) और अनूठा हो; %s में सही चले; कुछ और न बदलें; टेस्ट न तोड़ें।" % (want[0], MAX_EDITS, t["lang"])
    if bk:
        fmt = fmt.replace('{"summary":', '{"line":"वह असली कोड-लाइन (अक्षरशः) जो ग़लत चीज़ छापती/बनाती है","summary":') + " पहले line में वह लाइन लिखो, फिर बदलाव उसी लाइन पर करो।"
        plan, who = ask_code(GUIDE + "\n\nकोड:\n%s\n\nमालिक का अनुरोध: %s\n%s" % (code, request, fmt), lambda j: isinstance(j.get("edits"), list))
        if plan is None: return log + ["STOP edit: " + who]
        sec = 0; log.append("edit by " + who)
    else:
        a, err, sec = ask(lane, "कोड:\n%s\n\nमालिक का अनुरोध: %s\n%s" % (code, request, fmt))
        if err: return log + ["edit FAILED: " + err]
        plan = js(a)
        if not plan: return log + ["STOP: AI का जवाब JSON में नहीं था. raw: " + (a or "")[:400]]
    log.append("edit (%.0fs): %s" % (sec, plan.get("summary", "")))
    rp = "कोड:\n%s\n\nअनुरोध: %s\nप्रस्तावित बदलाव: %s\nइसे जाँचो: क्या old हर जगह फ़ाइल में ठीक एक बार है? क्या %s चलेगा/कम्पाइल होगा? क्या कुछ तोड़ेगा या टेस्ट फेल करेगा? ज़रूरत हो तो सुधारकर, वरना वही, उसी JSON रूप में लौटाओ।\n%s" % (code, request, json.dumps(plan, ensure_ascii=False), t["lang"], fmt)
    if bk:
        r, who = ask_code(GUIDE + "\n\n" + rp, lambda j: isinstance(j.get("edits"), list) and bool(str(j.get("line", "")).strip()))
        if r: plan = r; log.append("review by " + who)
        else: log.append("review: none usable, kept first plan (%s)" % who)
        err = "skip"
    else:
        a, err, sec = ask(lane, rp)
    if not err:
        r = js(a)
        if r and isinstance(r.get("edits"), list): plan = r; log.append("review (%.0fs): took the reviewed plan" % sec)
        else: log.append("review (%.0fs): unusable, kept first plan" % sec)
    elif err != "skip": log.append("review FAILED: " + err)
    edits = plan.get("edits") or []
    if not edits or len(edits) > MAX_EDITS: return log + ["STOP: बदलावों की गिनती ठीक नहीं (%d)" % len(edits)]
    out = dict(src)
    for e in edits:
        f, old, new = e.get("file", ""), e.get("old", ""), e.get("new", "")
        if bk and not allowed(f): return log + ["LOCK: %s पर ताला" % f]
        if bk and pct_change(str(e.get("old", "")), str(e.get("new", ""))): return log + ["STOP pct: AI changed a % number"]
        if bk and not anchored(src.get(f, ""), str(plan.get("line", "")), request): return log + ["STOP proof: named line does not print %s: %r" % (anchors(request), str(plan.get("line", ""))[:160])]
        if bk and not near(src.get(f, ""), str(plan.get("line", "")), old): return log + ["STOP proof: line=%r not found or edit far from it" % str(plan.get("line", ""))[:160]]
        if f not in out: return log + ["STOP: AI ने ऐसी फ़ाइल बताई जो दी ही नहीं गई: " + f]
        if not old or old == new: return log + ["STOP: एक बदलाव ख़ाली/बराबर था"]
        n = out[f].count(old)
        if n != 1: return log + ["STOP: %s में 'old' टुकड़ा %d बार मिला (ठीक 1 चाहिए). old=%r" % (f, n, old[:200])]
        out[f] = out[f].replace(old, new)
    for f in out:
        if out[f] != src[f]:
            p = pathlib.Path(outdir) / f; p.parent.mkdir(parents=True, exist_ok=True); p.write_text(out[f], encoding="utf-8")
            log.append("DIFF %s:\n" % f + "".join(difflib.unified_diff(src[f].splitlines(True), out[f].splitlines(True), f, f, n=1))[:4000])
    if bk: log.append("LINE: " + str(plan.get("line", ""))[:200])
    log.append("RESULT: would push branch self/<time> with %d file(s)" % sum(1 for f in out if out[f] != src[f]))
    return log

if __name__ == "__main__":
    jobs = json.load(open(sys.argv[1], encoding="utf-8"))
    lanes = [l for l in os.environ.get("LANES", "").split(",") if l]
    for job in jobs:
        for lane in lanes:
            if lane.startswith("gemini:") and not os.environ.get("GEMINI_API_KEY"): print("== skip", lane, "(no GEMINI_API_KEY secret)"); continue
            if lane.startswith("nvidia:") and not os.environ.get("NVIDIA_API_KEY"): print("== skip", lane, "(no NVIDIA_API_KEY secret)"); continue
            outdir = "out/%s/%s" % (job["id"], lane.replace(":", "_").replace("/", "_"))
            print("\n==== %s | %s ====" % (job["id"], lane))
            globals()["FREE"] = bool(job.get("free"))
            try:
                for l in propose(job["target"], lane, job["request"], outdir): print(l)
            except Exception as e: print("CRASH", type(e).__name__, e)
