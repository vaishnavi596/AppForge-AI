import json, os, urllib.request, urllib.error
NV = "https://integrate.api.nvidia.com/v1/chat/completions"
MODEL = "nvidia/nemotron-3-ultra-550b-a55b"
schema = json.load(open("diag/schema.json"))
def post(body, label):
    req = urllib.request.Request(NV, data=json.dumps(body).encode(), headers={"Content-Type": "application/json", "Authorization": "Bearer " + os.environ["NV"]})
    try:
        with urllib.request.urlopen(req, timeout=170) as r:
            j = json.loads(r.read().decode()); m = j["choices"][0]["message"]
            print(label, "OK keys=", sorted(m.keys()), "tool_calls=", json.dumps(m.get("tool_calls"))[:300], "content=", str(m.get("content"))[:120])
            return m
    except urllib.error.HTTPError as e:
        print(label, "HTTP", e.code, e.read().decode()[:900]); return None
    except Exception as e:
        print(label, "ERR", type(e).__name__, e); return None
sysm = {"role": "system", "content": "You read code with tools. Answer in Hindi."}
u = {"role": "user", "content": "vaishnavi596/volume-king में auto_bot.py पढ़कर बताइए क्या करता है।"}
print("== A plain, no tools"); post({"model": MODEL, "messages": [sysm, u], "max_tokens": 200, "temperature": 0.2}, "A")
print("== B tools auto"); m = post({"model": MODEL, "messages": [sysm, u], "max_tokens": 3500, "temperature": 0.2, "tools": schema, "tool_choice": "auto"}, "B")
print("== B2 tools none"); post({"model": MODEL, "messages": [sysm, u], "max_tokens": 300, "temperature": 0.2, "tools": schema, "tool_choice": "none"}, "B2")
if m and m.get("tool_calls"):
    tc = m["tool_calls"][0]
    res = {"role": "tool", "tool_call_id": tc.get("id", "call0"), "content": "1: import os\n2: def main():\n3:     pass\n"}
    print("== C raw assistant back"); post({"model": MODEL, "messages": [sysm, u, m, res], "max_tokens": 1500, "temperature": 0.2, "tools": schema, "tool_choice": "auto"}, "C")
    clean = {"role": "assistant", "content": m.get("content") or "", "tool_calls": m["tool_calls"]}
    print("== D clean assistant back"); post({"model": MODEL, "messages": [sysm, u, clean, res], "max_tokens": 1500, "temperature": 0.2, "tools": schema, "tool_choice": "auto"}, "D")
big = {"role": "user", "content": ("कोड पंक्ति x = 1  # टिप्पणी\n" * 9000)}
print("== E big", len(big["content"])); post({"model": MODEL, "messages": [sysm, big, u], "max_tokens": 200, "temperature": 0.2, "tools": schema, "tool_choice": "auto"}, "E")
print("== Gemini models")
try:
    with urllib.request.urlopen("https://generativelanguage.googleapis.com/v1beta/models?pageSize=200&key=" + os.environ["GK"], timeout=30) as r:
        for x in json.loads(r.read().decode()).get("models", []):
            if "generateContent" in (x.get("supportedGenerationMethods") or []): print(" ", x["name"])
except urllib.error.HTTPError as e:
    print("gem list HTTP", e.code, e.read().decode()[:300])
for gm in ["gemini-flash-latest", "gemini-flash-lite-latest", "gemini-3.5-flash-lite", "gemini-2.5-flash-lite"]:
    req = urllib.request.Request("https://generativelanguage.googleapis.com/v1beta/models/%s:generateContent?key=%s" % (gm, os.environ["GK"]), data=json.dumps({"contents": [{"parts": [{"text": "नमस्ते, एक शब्द में जवाब दें"}]}]}).encode(), headers={"Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=60) as r: print("gem", gm, "OK")
    except urllib.error.HTTPError as e: print("gem", gm, "HTTP", e.code, e.read().decode()[:200].replace("\n", " "))
