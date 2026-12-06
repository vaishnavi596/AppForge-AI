"""Authentication and policy enforcement primitives.

The mobile client never receives provider or GitHub private credentials.
This first backend slice uses one owner bearer token supplied by the runtime
environment; replace with an OIDC identity provider before multi-user rollout.
"""
from __future__ import annotations

import hmac
import os
from fastapi import Header, HTTPException, status


def require_owner(authorization: str | None = Header(default=None)) -> str:
    configured = os.environ.get("APPFORGE_API_TOKEN", "")
    if not configured:
        raise HTTPException(
            status_code=status.HTTP_503_SERVICE_UNAVAILABLE,
            detail="Backend owner authentication is not configured.",
        )
    scheme, _, supplied = (authorization or "").partition(" ")
    if scheme.lower() != "bearer" or not supplied or not hmac.compare_digest(supplied, configured):
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Valid owner bearer token required.",
            headers={"WWW-Authenticate": "Bearer"},
        )
    return "owner"


def verify_github_webhook(body: bytes, signature: str | None) -> bool:
    """Verify GitHub's X-Hub-Signature-256 with a runtime-only webhook secret."""
    secret = os.environ.get("GITHUB_WEBHOOK_SECRET", "")
    if not secret or not signature or not signature.startswith("sha256="):
        return False
    expected = "sha256=" + hmac.new(
        secret.encode("utf-8"), body, "sha256"
    ).hexdigest()
    return hmac.compare_digest(signature, expected)
