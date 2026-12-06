import base64
import json

import jwt
import pytest
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import rsa

from app import github_app


class FakeResponse:
    def __init__(self, payload):
        self.payload = payload

    def __enter__(self):
        return self

    def __exit__(self, *args):
        return False

    def read(self, limit):
        return self.payload[:limit]


class QueueOpener:
    def __init__(self, payloads):
        self.payloads = list(payloads)
        self.requests = []

    def open(self, request, timeout):
        self.requests.append((request, timeout))
        return FakeResponse(self.payloads.pop(0))


def test_github_app_mints_short_lived_token_and_reads_utf8_file(monkeypatch):
    key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    private_pem = key.private_bytes(
        serialization.Encoding.PEM,
        serialization.PrivateFormat.PKCS8,
        serialization.NoEncryption(),
    ).decode()
    public_key = key.public_key()
    monkeypatch.setenv("GITHUB_APP_ID", "123456")
    monkeypatch.setenv("GITHUB_APP_PRIVATE_KEY", private_pem)

    source = "package demo\n// safe read-only sample\n"
    file_payload = {
        "type": "file",
        "encoding": "base64",
        "content": base64.b64encode(source.encode()).decode(),
        "sha": "abc123",
    }
    opener = QueueOpener([
        json.dumps({"token": "ghs-temporary-secret"}).encode(),
        json.dumps(file_payload).encode(),
    ])
    monkeypatch.setattr(
        github_app.urllib.request, "build_opener",
        lambda *handlers: opener,
    )

    result = github_app.read_repository_file(
        "987654", "appforge-owner", "sample-app", "app/src/Main.kt"
    )

    assert result == {"sha": "abc123", "size": len(source.encode()), "text": source}
    assert len(opener.requests) == 2
    token_request, token_timeout = opener.requests[0]
    app_jwt = token_request.get_header("Authorization").removeprefix("Bearer ")
    claims = jwt.decode(app_jwt, public_key, algorithms=["RS256"])
    assert claims["iss"] == "123456"
    assert claims["exp"] - claims["iat"] <= 600
    assert token_timeout == github_app.TIMEOUT_SECONDS
    assert token_request.full_url.endswith("/app/installations/987654/access_tokens")
    assert json.loads(token_request.data)["permissions"] == {"contents": "read"}

    file_request, file_timeout = opener.requests[1]
    assert file_request.full_url.endswith("/repos/appforge-owner/sample-app/contents/app/src/Main.kt")
    assert file_request.get_header("Authorization") == "Bearer ghs-temporary-secret"
    assert file_timeout == github_app.TIMEOUT_SECONDS
    assert "ghs-temporary-secret" not in json.dumps(result)


def test_github_app_rejects_path_traversal_before_network(monkeypatch):
    monkeypatch.setenv("GITHUB_APP_ID", "123456")
    monkeypatch.setenv("GITHUB_APP_PRIVATE_KEY", "not-used")
    opener = QueueOpener([])
    monkeypatch.setattr(github_app.urllib.request, "build_opener", lambda *handlers: opener)
    with pytest.raises(ValueError, match="Invalid repository file path"):
        github_app.read_repository_file("987654", "owner", "repo", "../secrets.txt")
    assert opener.requests == []


def test_github_app_missing_credentials_fails_closed(monkeypatch):
    monkeypatch.delenv("GITHUB_APP_ID", raising=False)
    monkeypatch.delenv("GITHUB_APP_PRIVATE_KEY", raising=False)
    with pytest.raises(github_app.GitHubAppNotConfigured):
        github_app.read_repository_file("987654", "owner", "repo", "README.md")
