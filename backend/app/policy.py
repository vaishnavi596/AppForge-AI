"""Central policy evaluator. Client-side settings are never authoritative."""
from __future__ import annotations

VALID_DECISIONS = {"allow", "deny", "require_approval"}
CRITICAL_ACTIONS = {"production.deploy", "data.delete", "secrets.rotate", "server.command"}


def validate_rules(rules: dict) -> dict:
    if not isinstance(rules, dict):
        raise ValueError("Policy rules must be an object.")
    normalized = {}
    for action, decision in rules.items():
        if not isinstance(action, str) or not action or len(action) > 120:
            raise ValueError("Invalid action name.")
        if decision not in VALID_DECISIONS:
            raise ValueError(f"Invalid decision for {action}.")
        # Critical operations cannot be silently converted to unconditional allow.
        if action in CRITICAL_ACTIONS and decision == "allow":
            decision = "require_approval"
        normalized[action] = decision
    return normalized


def evaluate(rules: dict, action: str) -> tuple[str, str]:
    if action in CRITICAL_ACTIONS:
        return "require_approval", "Critical action requires explicit owner approval."
    decision = rules.get(action, "deny")
    if decision == "allow":
        return "allow", "Allowed by the project's current owner policy."
    if decision == "require_approval":
        return "require_approval", "The project's owner policy requires approval."
    return "deny", "This action is denied by policy or is not configured."
