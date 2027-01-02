"""2.74.0: the owner pressed 'रोक दो': remove the self/ branch this job made in volume-king and write the 'cancelled' result."""
import base64, json, os, re, urllib.request

tok = os.environ.get("BK_JOB_TOKEN", "")
job = os.environ.get("JOB_ID", "")
if not tok or not re.fullmatch(r"\d{8}-\d{6}", job):
    raise SystemExit(0)

def call(method, url, body=None):
    req = urllib.request.Request(url, method=method, data=None if body is None else json.dumps(body).encode(),
                                 headers={"Authorization": "Bearer " + tok, "Accept": "application/vnd.github+json", "User-Agent": "AppForgeAI"})
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            return r.status
    except urllib.error.HTTPError as e:
        return e.code

try:
    branch = open("/tmp/bkjob-branch").read().strip()
except OSError:
    branch = ""
# 2.80.0: the branch file holds "<repo> <branch>" (older runs: the branch alone, in volume-king)
repo, _, br = branch.rpartition(" ")
repo = repo if repo in ("vaishnavi596/volume-king", "vaishnavi596/AppForge-AI", "vaishnavi596/tv-app") else "vaishnavi596/volume-king"
if re.fullmatch(r"self/\d{8}-\d{6}", br):
    print("branch removed:", call("DELETE", "https://api.github.com/repos/" + repo + "/git/refs/heads/" + br))
res = {"id": job, "state": "cancelled", "say": "", "branch": ""}
url = "https://api.github.com/repos/vaishnavi596/4g-ai-memory/contents/jobs/%s.result.json" % job
print("result:", call("PUT", url, {"message": "job result " + job, "content": base64.b64encode(json.dumps(res).encode()).decode()}))
