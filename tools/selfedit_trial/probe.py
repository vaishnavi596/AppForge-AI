"""Which NVIDIA request shape keeps the big model's thinking short enough to leave room for the answer."""
import json, os, sys, time, subprocess, urllib.request
sys.path.insert(0, os.path.dirname(__file__)); os.environ.setdefault("V2724", "1")
import run as R
subprocess.run("git init -q /tmp/vkp && git -C /tmp/vkp remote add origin https://github.com/vaishnavi596/volume-king && git -C /tmp/vkp fetch -q --depth 1 origin eeced979e1af04efee0e570c9e4090e8ef18d211 && git -C /tmp/vkp checkout -q FETCH_HEAD", shell=True, check=True)
src = open("/tmp/vkp/backend/server_report.py", encoding="utf-8").read()
req = "सर्वर की पूरी रिपोर्ट की NT लाइन में रात की सिम्युलेटर जाँच का हिस्सा 'dNone nNone wNone lNone' छपता है। आँकड़े न हों तो वहाँ None की जगह '-' आए। सिर्फ़ यही ठीक करो।"
code = R.excerpt_new(src, ["d%s n%s w%s l%s", "_nt_line"] + R.words(req))
prompt = R.GUIDE + "\n\nकोड:\n=== backend/server_report.py ===\n" + code + "\n\nमालिक का अनुरोध: " + req + "\nसिर्फ़ यह JSON: {\"line\":\"…\",\"summary\":\"…\",\"edits\":[{\"file\":\"backend/server_report.py\",\"old\":\"…\",\"new\":\"…\"}]}"
M = "nvidia/nemotron-3.5-super-vl-120b-a12b"
V = {
  "plain": ({}, R.SYS),
  "no_think_kwargs": ({"chat_template_kwargs": {"enable_thinking": False}}, R.SYS),
  "budget_2000": ({"chat_template_kwargs": {"enable_thinking": True}, "reasoning_budget": 2000}, R.SYS),
  "max_thinking_2000": ({"max_thinking_tokens": 2000}, R.SYS),
  "sys_no_think": ({}, "/no_think\n" + R.SYS),
  "reasoning_effort_low": ({"reasoning_effort": "low"}, R.SYS),
}
for name, (extra, sysm) in V.items():
    body = dict({"model": M, "messages": [{"role": "system", "content": sysm}, {"role": "user", "content": prompt}], "max_tokens": 8000, "temperature": 0.2}, **extra)
    t0 = time.time()
    c, t = R.http("https://integrate.api.nvidia.com/v1/chat/completions", json.dumps(body).encode(), {"Content-Type": "application/json", "Authorization": "Bearer " + os.environ["NVIDIA_API_KEY"]}, timeout=300)
    try:
        j = json.loads(t); ch = j["choices"][0]; content = ch["message"].get("content") or ""
        print("%-22s HTTP %s %.0fs finish=%s reasoning_tokens=%s content=%d chars json=%s" % (name, c, time.time() - t0, ch.get("finish_reason"), (j.get("usage") or {}).get("completion_tokens_details"), len(content), R.js(content) is not None))
    except Exception as e:
        print("%-22s HTTP %s %.0fs %s" % (name, c, time.time() - t0, t[:200]))
