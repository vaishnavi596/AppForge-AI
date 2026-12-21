"""B: the rest of a multi-part request runs on GitHub itself (phone may be off). After one part succeeds the next is dispatched here."""
import json
import os
import subprocess
import sys


def next_job(queue_json, outcome, tag):
    """Returns (request, rest_json, new_tag, dropped_count). request None = nothing to start."""
    try:
        q = [str(x) for x in json.loads(queue_json or "[]") if str(x).strip()]
    except Exception:
        return None, "[]", tag, 0
    if not q:
        return None, "[]", tag, 0
    if outcome != "success":
        return None, "[]", tag, len(q)
    n = 2
    base = tag.rsplit("-p", 1)[0] if "-p" in tag else tag
    if "-p" in tag:
        try:
            n = int(tag.rsplit("-p", 1)[1]) + 1
        except Exception:
            n = 2
    return q[0], json.dumps(q[1:], ensure_ascii=False), "%s-p%d" % (base, n), 0


def main():
    req, rest, tag, dropped = next_job(os.environ.get("QUEUE", ""), os.environ.get("OUTCOME", ""), os.environ.get("AIFIX_TAG", "") or "q")
    if dropped:
        sys.path.insert(0, os.path.dirname(__file__))
        import agent
        agent.journal("⏸ आगे के %d हिस्से रुके हैं, क्योंकि पिछला हिस्सा नहीं बना।" % dropped)
        return 0
    if req is None:
        return 0
    subprocess.run(["gh", "workflow", "run", "ai-fix.yml", "--ref", "main", "-f", "request=" + req, "-f", "queue=" + rest, "-f", "tag=" + tag], check=True)
    print("next part dispatched:", tag)
    return 0


if __name__ == "__main__":
    sys.exit(main())
