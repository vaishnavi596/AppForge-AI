"""Least-privilege GitHub App authentication and read-only file access."""
from __future__ import annotations

import base64
import json
import os
import re
import time
import urllib.error
import urllib.request
from typing import Any

import jwt


API = "https://api.github.com"
API_VERSION = "2022-11-28"
TIMEOUT_SECONDS = 20
MAX_API_RESPONSE_BYTES = 2_000_000
MAX_FILE_BYTES = 1_000_000
OWNER_RE = re.compile(r"^[A-Za-z0-9_.-]{1,100}$")


class GitHubAppNotConfigured(Exception):
    pass


class GitHubAppFailure(Exception):
    def __init__(self, message: str, status_code: int = 502):
        super().__init__(message)
        self.status_code = status_code


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def _configuration() -> tuple[str, str]:
    app_id = os.environ.get("GITHUB_APP_ID", "").strip()
    private_key = os.environ.get("GITHUB_APP_PRIVATE_KEY", "").strip().replace("\\n", "\n")
    if not app_id or not private_key:
        raise GitHubAppNotConfigured(
            "GitHub App access is not configured on the backend."
        )
    if not app_id.isdigit() or len(app_id) > 30:
        raise GitHubAppNotConfigured("GitHub App configuration is invalid.")
    return app_id, private_key


def _open_json(url: str, token: str, data: dict[str, Any] | None = None) -> dict[str, Any]:
    body = json.dumps(data).encode("utf-8") if data is not None else None
    headers = {
        "Authorization": f"Bearer {token}",
        "Accept": "application/vnd.github+json",
        "X-GitHub-Api-Version": API_VERSION,
        "User-Agent": "AppForge-AI",
    }
    if body is not None:
        headers["Content-Type"] = "application/json"
    request = urllib.request.Request(url, data=body, headers=headers,
                                     method="POST" if body is not None else "GET")
    opener = urllib.request.build_opener(_NoRedirect())
    try:
        with opener.open(request, timeout=TIMEOUT_SECONDS) as response:
            raw = response.read(MAX_API_RESPONSE_BYTES + 1)
    except urllib.error.HTTPError as exc:
        if exc.code == 404:
            raise GitHubAppFailure("GitHub repository file was not found.", 404) from None
        raise GitHubAppFailure(f"GitHub API returned HTTP {exc.code}.") from None
    except (urllib.error.URLError, TimeoutError, OSError):
        raise GitHubAppFailure("GitHub API request failed or timed out.") from None
    if len(raw) > MAX_API_RESPONSE_BYTES:
        raise GitHubAppFailure("GitHub API response exceeded the 2 MB safety limit.")
    try:
        value = json.loads(raw.decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError):
        raise GitHubAppFailure("GitHub API returned invalid JSON.") from None
    if not isinstance(value, dict):
        raise GitHubAppFailure("GitHub API returned an unexpected response.")
    return value


def _mint_installation_token(installation_id: str) -> str:
    app_id, private_key = _configuration()
    if not installation_id.isdigit() or len(installation_id) > 30:
        raise ValueError("Invalid GitHub installation ID.")
    now = int(time.time())
    try:
        app_jwt = jwt.encode(
            {"iat": now - 60, "exp": now + 540, "iss": app_id},
            private_key,
            algorithm="RS256",
        )
    except Exception:
        raise GitHubAppNotConfigured("GitHub App private key could not be loaded.") from None
    response = _open_json(
        f"{API}/app/installations/{installation_id}/access_tokens",
        app_jwt,
        {"permissions": {"contents": "read"}},
    )
    token = response.get("token")
    if not isinstance(token, str) or not token:
        raise GitHubAppFailure("GitHub did not issue an installation token.")
    return token


def read_repository_file(installation_id: str, owner: str, repo: str,
                         path: str) -> dict[str, Any]:
    if not OWNER_RE.fullmatch(owner) or owner in {".", ".."}:
        raise ValueError("Invalid GitHub owner name.")
    if not OWNER_RE.fullmatch(repo) or repo in {".", ".."}:
        raise ValueError("Invalid GitHub repository name.")
    if (not path or len(path) > 1024 or path.startswith("/")
            or "\\" in path or any(part in {".", "..", ""} for part in path.split("/"))):
        raise ValueError("Invalid repository file path.")
    token = _mint_installation_token(installation_id)
    response = _open_json(
        f"{API}/repos/{owner}/{repo}/contents/{urllib.parse.quote(path, safe='/')}",
        token,
    )
    if response.get("type") != "file" or response.get("encoding") != "base64":
        raise GitHubAppFailure("Requested GitHub content is not a supported text file.")
    encoded = response.get("content")
    if not isinstance(encoded, str):
        raise GitHubAppFailure("GitHub file content is missing.")
    try:
        raw = base64.b64decode("".join(encoded.split()), validate=True)
        if len(raw) > MAX_FILE_BYTES:
            raise GitHubAppFailure("Repository file exceeds the 1 MB safety limit.")
        text = raw.decode("utf-8")
    except (ValueError, UnicodeDecodeError):
        raise GitHubAppFailure("Repository file is not valid UTF-8 text or base64.") from None
    return {"sha": str(response.get("sha") or ""), "size": len(raw), "text": text}
