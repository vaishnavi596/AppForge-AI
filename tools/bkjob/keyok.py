"""2.75.0: last key-check step: write jobs/<id>.status.json in the private repo (tests 'write' to 4g-ai-memory) with the key's
end date from GitHub's own response header. Prints status codes only, never the key."""
import base64, json, os, re, sys, time, urllib.request

tok = os.environ.get("BK_JOB_TOKEN", "")
job = os.environ.get("JOB_ID", "")
mode = os.environ.get("MODE", "job")
if not tok or not re.fullmatch(r"\d{8}-\d{6}", job):
    sys.exit(1)

def call(method, url, body=None):
    req = urllib.request.Request(url, method=method, data=None if body is None else json.dumps(body).encode(),
                                 headers={"Authorization": "Bearer " + tok, "Accept": "application/vnd.github+json", "User-Agent": "AppForgeAI"})
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            return r.status, r.read().decode(), dict(r.headers)
    except urllib.error.HTTPError as e:
        return e.code, "", dict(e.headers or {})

_, _, h = call("GET", "https://api.github.com/repos/vaishnavi596/volume-king")
exp = ""
for k, v in h.items():
    if k.lower() == "github-authentication-token-expiration":
        exp = v.strip()[:10]
body = {"id": job, "done": 0, "try": 0, "why": "", "mode": mode, "expiry": exp, "at": int(time.time() * 1000)}
url = "https://api.github.com/repos/vaishnavi596/4g-ai-memory/contents/jobs/%s.status.json" % job
c, t, _ = call("GET", url)
put = {"message": "job stage " + job, "content": base64.b64encode(json.dumps(body).encode()).decode()}
if c == 200:
    put["sha"] = json.loads(t).get("sha", "")
pc, _, _ = call("PUT", url, put)
print("status file:", pc, "| key end date known:", bool(exp))
sys.exit(0 if pc in (200, 201) else 1)
