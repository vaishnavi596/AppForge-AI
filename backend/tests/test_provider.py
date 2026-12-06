import json

import pytest

from app import provider


class FakeResponse:
    def __init__(self, payload):
        self.payload = payload

    def __enter__(self):
        return self

    def __exit__(self, *args):
        return False

    def read(self, limit):
        return self.payload[:limit]


class FakeOpener:
    def __init__(self, payload):
        self.payload = payload
        self.request = None
        self.timeout = None

    def open(self, request, timeout):
        self.request = request
        self.timeout = timeout
        return FakeResponse(self.payload)


def completion(content):
    return json.dumps({
        "choices": [{"message": {"content": json.dumps(content)}}]
    }).encode()


def test_provider_uses_fixed_https_endpoint_and_server_side_key(monkeypatch):
    monkeypatch.setenv("OPENAI_API_KEY", "unit-test-secret")
    monkeypatch.setenv("OPENAI_MODEL", "unit-test-model")
    payload = completion({
        "summary": "Review safely.",
        "steps": [{
            "title": "Inspect code",
            "description": "Review API boundaries.",
            "verification": "Add regression tests.",
        }],
    })
    opener = FakeOpener(payload)
    monkeypatch.setattr(provider.urllib.request, "build_opener", lambda *handlers: opener)

    result = provider.generate_task_plan("Review app", "Demo", "A sample project")

    assert opener.request.full_url == "https://api.openai.com/v1/chat/completions"
    assert opener.request.get_method() == "POST"
    assert opener.request.get_header("Authorization") == "Bearer unit-test-secret"
    assert opener.timeout == provider.TIMEOUT_SECONDS
    assert result["provider"] == "openai"
    assert result["model"] == "unit-test-model"
    assert result["plan"]["steps"][0]["title"] == "Inspect code"


def test_provider_rejects_invalid_or_unbounded_plan_output(monkeypatch):
    monkeypatch.setenv("OPENAI_API_KEY", "unit-test-secret")
    monkeypatch.setenv("OPENAI_MODEL", "unit-test-model")
    bad_payload = completion({"summary": "Missing steps", "steps": []})
    monkeypatch.setattr(
        provider.urllib.request, "build_opener",
        lambda *handlers: FakeOpener(bad_payload),
    )
    with pytest.raises(provider.ProviderFailure, match="invalid task-plan format"):
        provider.generate_task_plan("Review app", "Demo", "")

    oversized = b"x" * (provider.MAX_RESPONSE_BYTES + 1)
    monkeypatch.setattr(
        provider.urllib.request, "build_opener",
        lambda *handlers: FakeOpener(oversized),
    )
    with pytest.raises(provider.ProviderFailure, match="1 MB safety limit"):
        provider.generate_task_plan("Review app", "Demo", "")


def test_provider_fails_closed_when_credentials_are_missing(monkeypatch):
    monkeypatch.delenv("OPENAI_API_KEY", raising=False)
    monkeypatch.delenv("OPENAI_MODEL", raising=False)
    with pytest.raises(provider.ProviderUnavailable):
        provider.generate_task_plan("Review app", "Demo", "")


def test_provider_redirect_handler_never_follows_redirects():
    handler = provider._NoRedirect()
    assert handler.redirect_request(None, None, 302, "Found", {}, "https://attacker.invalid") is None
