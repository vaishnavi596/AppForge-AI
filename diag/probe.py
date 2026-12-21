import json, os, urllib.request, urllib.error
H = {"Content-Type": "application/json", "Authorization": "Bearer " + os.environ["NV"]}
schema = json.load(open("diag/schema.json"))
with urllib.request.urlopen(urllib.request.Request("https://integrate.api.nvidia.com/v1/models", headers=H), timeout=30) as r:
    ids = [m["id"] for m in json.loads(r.read().decode())["data"]]
want = [i for i in ids if any(k in i for k in ("nemotron", "deepseek", "qwen3", "kimi", "glm", "gpt-oss", "llama-4", "mistral-large", "minimax"))]
print("candidates", len(want))
u = [{"role": "system", "content": "You read code with tools."}, {"role": "user", "content": "vaishnavi596/volume-king की auto_bot.py पढ़ो"}]
for m in want[:40]:
    body = {"model": m, "messages": u, "max_tokens": 400, "temperature": 0.2, "tools": schema, "tool_choice": "auto"}
    try:
        with urllib.request.urlopen(urllib.request.Request("https://integrate.api.nvidia.com/v1/chat/completions", data=json.dumps(body).encode(), headers=H), timeout=60) as r:
            msg = json.loads(r.read().decode())["choices"][0]["message"]
            print("NV", m, "OK tool_calls=%s" % bool(msg.get("tool_calls")))
    except urllib.error.HTTPError as e:
        print("NV", m, "HTTP", e.code, e.read().decode()[:120].replace("\n", " "))
    except Exception as e:
        print("NV", m, "ERR", type(e).__name__)
