import hashlib
import hmac
import os
import sqlite3
import tempfile

os.environ["APPFORGE_API_TOKEN"] = "test-owner-token"
os.environ["GITHUB_WEBHOOK_SECRET"] = "test-webhook-secret"
_db = tempfile.NamedTemporaryFile(suffix=".db", delete=False)
os.environ["APPFORGE_DB_PATH"] = _db.name

from fastapi.testclient import TestClient
from app.main import app
from app.store import initialize, write_audit

initialize()
client = TestClient(app)
HEADERS = {"Authorization": "Bearer test-owner-token"}


def test_health_is_public():
    assert client.get("/health").json()["status"] == "ok"


def test_owner_auth_required():
    response = client.get("/v1/projects")
    assert response.status_code == 401


def test_project_policy_approval_and_audit_flow():
    created = client.post("/v1/projects", headers=HEADERS,
                          json={"name": "Demo Project", "description": "test"})
    assert created.status_code == 201
    project_id = created.json()["id"]

    policy = client.get(f"/v1/projects/{project_id}/policy", headers=HEADERS)
    assert policy.status_code == 200
    assert policy.json()["rules"]["repository.read"] == "allow"

    allowed = client.post(f"/v1/projects/{project_id}/actions", headers=HEADERS,
                          json={"action": "repository.read", "summary": "Inspect repo"})
    assert allowed.json()["decision"] == "allow"
    assert allowed.json()["executed"] is False

    critical = client.post(f"/v1/projects/{project_id}/actions", headers=HEADERS,
                           json={"action": "data.delete", "summary": "Remove old data"})
    assert critical.json()["decision"] == "require_approval"
    assert critical.json()["approval_id"]

    audit = client.get(f"/v1/projects/{project_id}/audit", headers=HEADERS)
    assert audit.status_code == 200
    assert len(audit.json()["items"]) >= 3


def test_unknown_project_is_not_accessible():
    response = client.get("/v1/projects/not-a-real-id/policy", headers=HEADERS)
    assert response.status_code == 404


def test_critical_action_cannot_be_auto_allowed():
    created = client.post("/v1/projects", headers=HEADERS, json={"name": "Policy Test"})
    project_id = created.json()["id"]
    response = client.put(f"/v1/projects/{project_id}/policy", headers=HEADERS,
                          json={"rules": {"data.delete": "allow"}})
    assert response.status_code == 200
    assert response.json()["rules"]["data.delete"] == "require_approval"


def test_approval_decision_records_but_never_executes():
    created = client.post("/v1/projects", headers=HEADERS, json={"name": "Approval Test"})
    project_id = created.json()["id"]
    pending = client.post(
        f"/v1/projects/{project_id}/actions", headers=HEADERS,
        json={"action": "production.deploy", "summary": "Deploy release"},
    ).json()
    response = client.post(
        f"/v1/projects/{project_id}/approvals/{pending['approval_id']}/decision",
        headers=HEADERS, json={"decision": "approve"},
    )
    assert response.status_code == 200
    assert response.json()["status"] == "approved"
    assert response.json()["executed"] is False



def test_task_intake_is_saved_but_not_executed():
    created = client.post("/v1/projects", headers=HEADERS, json={"name": "Task Project"})
    project_id = created.json()["id"]
    response = client.post(
        f"/v1/projects/{project_id}/jobs", headers=HEADERS,
        json={"request_text": "Review the app architecture and propose improvements."},
    )
    assert response.status_code == 202
    assert response.json()["status"] == "awaiting_provider"
    assert response.json()["executed"] is False
    roles = client.get("/v1/agents", headers=HEADERS).json()
    assert roles["execution_enabled"] is False
    assert len(roles["items"]) >= 5


def test_knowledge_requires_source_provenance():
    response = client.post(
        "/v1/knowledge", headers=HEADERS,
        json={
            "title": "Android architecture guidance",
            "source_url": "https://developer.android.com/topic/architecture",
            "publisher": "Android Developers",
            "retrieved_at": "2026-12-06T00:00:00Z",
            "version_label": "current docs",
            "confidence": 0.95,
            "review_after": "2027-03-06",
            "content": "Use UI and data layers with repositories as data boundaries.",
        },
    )
    assert response.status_code == 201
    assert response.json()["verified"] is False
    listed = client.get("/v1/knowledge", headers=HEADERS)
    assert listed.status_code == 200
    assert listed.json()["items"][0]["publisher"] == "Android Developers"



def test_audit_redacts_secret_like_fields():
    created = client.post("/v1/projects", headers=HEADERS, json={"name": "Redaction Test"})
    project_id = created.json()["id"]
    client.post(
        f"/v1/projects/{project_id}/actions", headers=HEADERS,
        json={
            "action": "repository.read",
            "summary": "Inspect metadata",
            "details": {"api_key": "never-store-this", "note": "safe metadata"},
        },
    )
    audit = client.get(f"/v1/projects/{project_id}/audit", headers=HEADERS).json()
    event = next(item for item in audit["items"] if item["action"] == "repository.read")
    assert event["details"]["api_key"] == "[REDACTED]"
    assert event["details"]["note"] == "safe metadata"



def test_policy_versions_are_immutable_and_restore_creates_new_version():
    created = client.post("/v1/projects", headers=HEADERS, json={"name": "Policy History"})
    project_id = created.json()["id"]

    updated = client.put(
        f"/v1/projects/{project_id}/policy", headers=HEADERS,
        json={"rules": {"repository.read": "deny", "research.run": "allow"}},
    )
    assert updated.status_code == 200
    assert updated.json()["version"] == 2

    versions = client.get(
        f"/v1/projects/{project_id}/policy/versions", headers=HEADERS
    ).json()["items"]
    assert [item["version"] for item in versions] == [2, 1]

    restored = client.post(
        f"/v1/projects/{project_id}/policy/versions/1/restore", headers=HEADERS
    )
    assert restored.status_code == 200
    assert restored.json()["version"] == 3
    assert restored.json()["restored_from"] == 1
    assert restored.json()["rules"]["repository.read"] == "allow"

    history = client.get(
        f"/v1/projects/{project_id}/policy/versions", headers=HEADERS
    ).json()["items"]
    assert [item["version"] for item in history] == [3, 2, 1]


def test_policy_restore_rejects_unknown_version():
    created = client.post("/v1/projects", headers=HEADERS, json={"name": "Missing Version"})
    project_id = created.json()["id"]
    response = client.post(
        f"/v1/projects/{project_id}/policy/versions/999/restore", headers=HEADERS
    )
    assert response.status_code == 404


def test_project_metadata_pagination_archive_and_restore():
    created = client.post("/v1/projects", headers=HEADERS,
                          json={"name": "Workspace", "description": "initial"})
    assert created.status_code == 201
    project_id = created.json()["id"]

    updated = client.patch(
        f"/v1/projects/{project_id}", headers=HEADERS,
        json={"name": "Workspace Renamed", "description": "updated"},
    )
    assert updated.status_code == 200
    assert updated.json()["name"] == "Workspace Renamed"
    assert updated.json()["description"] == "updated"

    page = client.get("/v1/projects?limit=1&offset=0", headers=HEADERS)
    assert page.status_code == 200
    assert page.json()["limit"] == 1
    assert page.json()["total"] >= 1

    archived = client.post(f"/v1/projects/{project_id}/archive", headers=HEADERS)
    assert archived.status_code == 200
    assert archived.json()["data_deleted"] is False
    assert client.get(f"/v1/projects/{project_id}", headers=HEADERS).json()["archived_at"]

    active = client.get("/v1/projects", headers=HEADERS).json()
    assert project_id not in [item["id"] for item in active["items"]]
    all_projects = client.get("/v1/projects?include_archived=true", headers=HEADERS).json()
    assert project_id in [item["id"] for item in all_projects["items"]]

    restored = client.post(f"/v1/projects/{project_id}/restore", headers=HEADERS)
    assert restored.status_code == 200
    assert restored.json()["archived"] is False
    assert client.get(f"/v1/projects/{project_id}", headers=HEADERS).json()["archived_at"] is None


def test_project_update_rejects_empty_payload_and_archive_conflicts():
    created = client.post("/v1/projects", headers=HEADERS, json={"name": "Guardrails"})
    project_id = created.json()["id"]
    assert client.patch(f"/v1/projects/{project_id}", headers=HEADERS, json={}).status_code == 422
    assert client.post(f"/v1/projects/{project_id}/restore", headers=HEADERS).status_code == 409
    assert client.post(f"/v1/projects/{project_id}/archive", headers=HEADERS).status_code == 200
    assert client.post(f"/v1/projects/{project_id}/archive", headers=HEADERS).status_code == 409


def test_github_webhook_requires_valid_signature_and_is_idempotent():
    body = b'{"action":"opened","repository":{"full_name":"owner/repo"}}'
    signature = "sha256=" + hmac.new(
        b"test-webhook-secret", body, hashlib.sha256
    ).hexdigest()
    headers = {
        "X-Hub-Signature-256": signature,
        "X-GitHub-Delivery": "delivery-test-001",
        "X-GitHub-Event": "pull_request",
        "Content-Type": "application/json",
    }

    rejected = client.post(
        "/v1/integrations/github/webhook",
        content=body,
        headers={**headers, "X-Hub-Signature-256": "sha256=bad"},
    )
    assert rejected.status_code == 401

    accepted = client.post(
        "/v1/integrations/github/webhook", content=body, headers=headers
    )
    assert accepted.status_code == 202
    assert accepted.json()["accepted"] is True
    assert accepted.json()["processed"] is False

    duplicate = client.post(
        "/v1/integrations/github/webhook", content=body, headers=headers
    )
    assert duplicate.status_code == 202
    assert duplicate.json()["duplicate"] is True

    records = client.get(
        "/v1/integrations/github/webhook-deliveries", headers=HEADERS
    )
    assert records.status_code == 200
    item = next(
        row for row in records.json()["items"]
        if row["delivery_id"] == "delivery-test-001"
    )
    assert item["event_name"] == "pull_request"
    assert item["action_name"] == "opened"
    assert "repository" not in item


def test_database_migration_adds_project_lifecycle_columns(tmp_path, monkeypatch):
    legacy_db = tmp_path / "legacy.db"
    conn = sqlite3.connect(legacy_db)
    conn.execute("""
        CREATE TABLE projects (
            id TEXT PRIMARY KEY,
            name TEXT NOT NULL,
            description TEXT NOT NULL DEFAULT '',
            repository_url TEXT,
            created_at TEXT NOT NULL DEFAULT '2026-01-01T00:00:00Z'
        )
    """)
    conn.execute(
        "INSERT INTO projects(id,name) VALUES(?,?)",
        ("legacy-project", "Legacy"),
    )
    conn.commit()
    conn.close()

    monkeypatch.setenv("APPFORGE_DB_PATH", str(legacy_db))
    initialize()

    migrated = sqlite3.connect(legacy_db)
    columns = {row[1] for row in migrated.execute("PRAGMA table_info(projects)")}
    row = migrated.execute(
        "SELECT archived_at,updated_at,created_at FROM projects WHERE id=?",
        ("legacy-project",),
    ).fetchone()
    migrated.close()

    assert "archived_at" in columns
    assert "updated_at" in columns
    assert row[0] is None
    assert row[1] == row[2]


def test_github_installation_and_repository_metadata_sync():
    def send(event, delivery, payload):
        body = __import__("json").dumps(payload, separators=(",", ":")).encode()
        signature = "sha256=" + hmac.new(
            b"test-webhook-secret", body, hashlib.sha256
        ).hexdigest()
        return client.post(
            "/v1/integrations/github/webhook",
            content=body,
            headers={
                "X-Hub-Signature-256": signature,
                "X-GitHub-Delivery": delivery,
                "X-GitHub-Event": event,
                "Content-Type": "application/json",
            },
        )

    installed = send(
        "installation", "install-created-01",
        {
            "action": "created",
            "installation": {
                "id": 98765,
                "account": {"login": "appforge-owner", "type": "User"},
            },
        },
    )
    assert installed.status_code == 202
    assert installed.json()["processed"] is True

    added = send(
        "installation_repositories", "install-repos-added-01",
        {
            "action": "added",
            "installation": {"id": 98765},
            "repositories_added": [
                {"full_name": "appforge-owner/sample-app", "private": True},
                {"full_name": "appforge-owner/public-demo", "private": False},
            ],
            "repositories_removed": [],
        },
    )
    assert added.json()["processed"] is True

    installations = client.get(
        "/v1/integrations/github/installations", headers=HEADERS
    ).json()["items"]
    installation = next(item for item in installations if item["installation_id"] == "98765")
    assert installation["account_login"] == "appforge-owner"
    assert installation["status"] == "active"

    repositories = client.get(
        "/v1/integrations/github/repositories?installation_id=98765",
        headers=HEADERS,
    ).json()["items"]
    assert len(repositories) == 2
    private_repo = next(item for item in repositories if item["full_name"].endswith("sample-app"))
    assert private_repo["private"] is True

    removed = send(
        "installation_repositories", "install-repos-removed-01",
        {
            "action": "removed",
            "installation": {"id": 98765},
            "repositories_added": [],
            "repositories_removed": [{"full_name": "appforge-owner/sample-app"}],
        },
    )
    assert removed.json()["processed"] is True
    remaining = client.get(
        "/v1/integrations/github/repositories?installation_id=98765",
        headers=HEADERS,
    ).json()["items"]
    assert [item["full_name"] for item in remaining] == ["appforge-owner/public-demo"]

    suspended = send(
        "installation", "install-suspended-01",
        {
            "action": "suspend",
            "installation": {
                "id": 98765,
                "account": {"login": "appforge-owner", "type": "User"},
            },
        },
    )
    assert suspended.json()["processed"] is True
    inactive_repos = client.get(
        "/v1/integrations/github/repositories?installation_id=98765",
        headers=HEADERS,
    ).json()["items"]
    assert inactive_repos == []


def test_job_can_be_inspected_and_cancelled_before_execution():
    created = client.post("/v1/projects", headers=HEADERS, json={"name": "Job Control"})
    project_id = created.json()["id"]
    submitted = client.post(
        f"/v1/projects/{project_id}/jobs", headers=HEADERS,
        json={"request_text": "Prepare a code review plan for this project."},
    )
    job_id = submitted.json()["job_id"]

    detail = client.get(
        f"/v1/projects/{project_id}/jobs/{job_id}", headers=HEADERS
    )
    assert detail.status_code == 200
    assert detail.json()["status"] == "awaiting_provider"

    cancelled = client.post(
        f"/v1/projects/{project_id}/jobs/{job_id}/cancel", headers=HEADERS
    )
    assert cancelled.status_code == 200
    assert cancelled.json()["status"] == "cancelled"
    assert cancelled.json()["executed"] is False

    repeated = client.post(
        f"/v1/projects/{project_id}/jobs/{job_id}/cancel", headers=HEADERS
    )
    assert repeated.status_code == 409

    audit = client.get(f"/v1/projects/{project_id}/audit", headers=HEADERS).json()["items"]
    assert any(item["action"] == "job.cancel" for item in audit)



def test_archived_project_rejects_mutations_and_job_queue_is_paginated():
    created = client.post("/v1/projects", headers=HEADERS, json={"name": "Archived Guard"})
    project_id = created.json()["id"]
    job_ids = []
    for number in range(3):
        response = client.post(
            f"/v1/projects/{project_id}/jobs", headers=HEADERS,
            json={"request_text": f"Queue review request number {number}."},
        )
        assert response.status_code == 202
        job_ids.append(response.json()["job_id"])

    page = client.get(
        f"/v1/projects/{project_id}/jobs?limit=2&offset=0", headers=HEADERS
    )
    assert page.status_code == 200
    assert page.json()["total"] == 3
    assert len(page.json()["items"]) == 2
    assert page.json()["limit"] == 2

    filtered = client.get(
        f"/v1/projects/{project_id}/jobs?job_status=awaiting_provider", headers=HEADERS
    )
    assert filtered.status_code == 200
    assert filtered.json()["total"] == 3
    assert client.get(
        f"/v1/projects/{project_id}/jobs?job_status=running", headers=HEADERS
    ).status_code == 422

    assert client.post(f"/v1/projects/{project_id}/archive", headers=HEADERS).status_code == 200
    assert client.post(
        f"/v1/projects/{project_id}/jobs/{job_ids[0]}/cancel", headers=HEADERS
    ).status_code == 409
    assert client.patch(
        f"/v1/projects/{project_id}", headers=HEADERS, json={"name": "Should Not Change"}
    ).status_code == 409
    assert client.put(
        f"/v1/projects/{project_id}/policy", headers=HEADERS,
        json={"rules": {"repository.read": "deny"}},
    ).status_code == 409
    assert client.post(
        f"/v1/projects/{project_id}/actions", headers=HEADERS,
        json={"action": "repository.read", "summary": "Read archived project"},
    ).status_code == 409
    assert client.post(f"/v1/projects/{project_id}/restore", headers=HEADERS).status_code == 200


def test_job_list_rejects_invalid_pagination():
    created = client.post("/v1/projects", headers=HEADERS, json={"name": "Job Pagination"})
    project_id = created.json()["id"]
    assert client.get(
        f"/v1/projects/{project_id}/jobs?limit=0", headers=HEADERS
    ).status_code == 422
    assert client.get(
        f"/v1/projects/{project_id}/jobs?offset=-1", headers=HEADERS
    ).status_code == 422



def test_audit_and_approval_queues_support_pagination_and_filters():
    created = client.post("/v1/projects", headers=HEADERS, json={"name": "Queue Filters"})
    project_id = created.json()["id"]
    for action in ("production.deploy", "data.delete", "repository.read"):
        response = client.post(
            f"/v1/projects/{project_id}/actions", headers=HEADERS,
            json={"action": action, "summary": f"Request {action}"},
        )
        assert response.status_code == 200

    audit = client.get(
        f"/v1/projects/{project_id}/audit?limit=2&offset=0&decision=require_approval",
        headers=HEADERS,
    )
    assert audit.status_code == 200
    assert audit.json()["total"] == 2
    assert len(audit.json()["items"]) == 2
    assert all(item["decision"] == "require_approval" for item in audit.json()["items"])

    pending = client.get(
        f"/v1/projects/{project_id}/approvals?approval_status=pending&limit=1",
        headers=HEADERS,
    )
    assert pending.status_code == 200
    assert pending.json()["total"] == 2
    assert len(pending.json()["items"]) == 1
    assert pending.json()["items"][0]["status"] == "pending"

    approval_id = pending.json()["items"][0]["id"]
    decided = client.post(
        f"/v1/projects/{project_id}/approvals/{approval_id}/decision",
        headers=HEADERS, json={"decision": "deny"},
    )
    assert decided.status_code == 200
    rejected = client.get(
        f"/v1/projects/{project_id}/approvals?approval_status=rejected",
        headers=HEADERS,
    )
    assert rejected.status_code == 200
    assert rejected.json()["total"] == 1

    assert client.get(
        f"/v1/projects/{project_id}/audit?decision=maybe", headers=HEADERS
    ).status_code == 422
    assert client.get(
        f"/v1/projects/{project_id}/approvals?approval_status=unknown", headers=HEADERS
    ).status_code == 422



def test_knowledge_cannot_be_attached_to_archived_project():
    created = client.post("/v1/projects", headers=HEADERS, json={"name": "Knowledge Archive"})
    project_id = created.json()["id"]
    assert client.post(f"/v1/projects/{project_id}/archive", headers=HEADERS).status_code == 200
    response = client.post(
        "/v1/knowledge", headers=HEADERS,
        json={
            "project_id": project_id,
            "title": "Archived project note",
            "source_url": "https://example.com/reference",
            "publisher": "Example Publisher",
            "retrieved_at": "2026-12-06T00:00:00Z",
            "confidence": 0.5,
            "content": "This must not be attached to an archived project.",
        },
    )
    assert response.status_code == 409



def test_capability_manifest_is_owner_only_and_marks_unbuilt_features():
    denied = client.get("/v1/system/capabilities")
    assert denied.status_code == 401
    response = client.get("/v1/system/capabilities", headers=HEADERS)
    assert response.status_code == 200
    capabilities = {item["id"]: item for item in response.json()["capabilities"]}
    assert capabilities["project_registry"]["status"] == "available"
    assert capabilities["approval_recording"]["executes_actions"] is False
    assert capabilities["ai_model_execution"]["status"] == "not_configured"
    assert capabilities["isolated_code_workers"]["status"] == "not_implemented"
    assert capabilities["android_backend_sync"]["status"] == "not_implemented"



def test_policy_restore_rejects_archived_project_and_versions_are_paginated():
    created = client.post("/v1/projects", headers=HEADERS, json={"name": "Policy Archive"})
    project_id = created.json()["id"]
    client.put(f"/v1/projects/{project_id}/policy", headers=HEADERS,
               json={"rules": {"repository.read": "deny"}})
    versions = client.get(f"/v1/projects/{project_id}/policy/versions?limit=1", headers=HEADERS)
    assert versions.status_code == 200
    assert versions.json()["total"] == 2
    assert len(versions.json()["items"]) == 1
    assert versions.json()["limit"] == 1
    assert client.post(f"/v1/projects/{project_id}/archive", headers=HEADERS).status_code == 200
    assert client.post(f"/v1/projects/{project_id}/policy/versions/1/restore",
                       headers=HEADERS).status_code == 409


def test_knowledge_list_is_paginated_and_validates_bounds():
    for n in range(3):
        response = client.post("/v1/knowledge", headers=HEADERS, json={
            "title": f"Knowledge page {n}",
            "source_url": "https://example.com/source",
            "publisher": "Example",
            "retrieved_at": "2026-12-06T00:00:00Z",
            "confidence": 0.7,
            "content": "A source-attributed note for pagination testing.",
        })
        assert response.status_code == 201
    page = client.get("/v1/knowledge?limit=2&offset=1", headers=HEADERS)
    assert page.status_code == 200
    assert page.json()["total"] >= 3
    assert len(page.json()["items"]) == 2
    assert page.json()["limit"] == 2
    assert client.get("/v1/knowledge?limit=0", headers=HEADERS).status_code == 422



def test_text_fields_reject_whitespace_and_normalize_valid_input():
    assert client.post("/v1/projects", headers=HEADERS, json={"name": "   "}).status_code == 422
    created = client.post("/v1/projects", headers=HEADERS, json={"name": "  Clean Name  "})
    assert created.status_code == 201
    assert created.json()["name"] == "Clean Name"
    project_id = created.json()["id"]
    assert client.patch(f"/v1/projects/{project_id}", headers=HEADERS,
                        json={"name": "   "}).status_code == 422
    assert client.post(f"/v1/projects/{project_id}/jobs", headers=HEADERS,
                       json={"request_text": "     "}).status_code == 422
    assert client.post(f"/v1/projects/{project_id}/actions", headers=HEADERS,
                       json={"action": "   ", "summary": "valid summary"}).status_code == 422
    assert client.post("/v1/knowledge", headers=HEADERS, json={
        "title": "   ", "source_url": "https://example.com",
        "publisher": "Publisher", "retrieved_at": "2026-12-06T00:00:00Z",
        "confidence": 0.5, "content": "Content",
    }).status_code == 422


def test_action_details_size_is_bounded():
    created = client.post("/v1/projects", headers=HEADERS, json={"name": "Bounded Details"})
    project_id = created.json()["id"]
    response = client.post(f"/v1/projects/{project_id}/actions", headers=HEADERS, json={
        "action": "repository.read", "summary": "Oversized details",
        "details": {"payload": "x" * 11000},
    })
    assert response.status_code == 422


def test_github_webhook_rejects_malformed_nested_objects():
    body = b'{"action":"created","installation":[]}'
    signature = "sha256=" + hmac.new(
        b"test-webhook-secret", body, hashlib.sha256
    ).hexdigest()
    response = client.post("/v1/integrations/github/webhook", content=body, headers={
        "X-Hub-Signature-256": signature,
        "X-GitHub-Delivery": "malformed-install-01",
        "X-GitHub-Event": "installation",
        "Content-Type": "application/json",
    })
    assert response.status_code == 400


def test_request_models_reject_unknown_fields():
    assert client.post("/v1/projects", headers=HEADERS,
                       json={"name": "Strict Schema", "unexpected": True}).status_code == 422
    created = client.post("/v1/projects", headers=HEADERS, json={"name": "Strict Action"})
    project_id = created.json()["id"]
    assert client.post(f"/v1/projects/{project_id}/actions", headers=HEADERS,
                       json={"action": "repository.read", "summary": "Read", "extra": "no"}).status_code == 422


def test_audit_redaction_handles_nested_camel_case_secret_keys():
    with sqlite3.connect(os.environ["APPFORGE_DB_PATH"]) as conn:
        project_id = client.post("/v1/projects", headers=HEADERS,
                                 json={"name": "Audit Redaction"}).json()["id"]
        write_audit(conn, project_id, "test.redaction", "allow", "test", {
            "apiKey": "hidden-one",
            "nested": [{"accessToken": "hidden-two", "clientSecret": "hidden-three"}],
            "ordinary": "visible",
        })
        row = conn.execute(
            "SELECT details_json FROM audit_events WHERE action='test.redaction' ORDER BY id DESC LIMIT 1"
        ).fetchone()
    details = __import__("json").loads(row[0])
    assert details["apiKey"] == "[REDACTED]"
    assert details["nested"][0]["accessToken"] == "[REDACTED]"
    assert details["nested"][0]["clientSecret"] == "[REDACTED]"
    assert details["ordinary"] == "visible"


def test_query_indexes_are_created_idempotently():
    initialize()
    with sqlite3.connect(os.environ["APPFORGE_DB_PATH"]) as conn:
        indexes = {row[0] for row in conn.execute(
            "SELECT name FROM sqlite_master WHERE type='index'"
        )}
    assert "idx_jobs_project_status_created" in indexes
    assert "idx_audit_project_action_decision_id" in indexes
    assert "idx_knowledge_project_created" in indexes



def test_ai_plan_endpoint_reports_missing_provider_without_changing_job(monkeypatch):
    monkeypatch.delenv("OPENAI_API_KEY", raising=False)
    monkeypatch.delenv("OPENAI_MODEL", raising=False)
    created = client.post("/v1/projects", headers=HEADERS, json={"name": "No Provider"})
    project_id = created.json()["id"]
    job = client.post(
        f"/v1/projects/{project_id}/jobs", headers=HEADERS,
        json={"request_text": "Review the app architecture and propose improvements."},
    ).json()
    response = client.post(
        f"/v1/projects/{project_id}/jobs/{job['job_id']}/plan", headers=HEADERS
    )
    assert response.status_code == 503
    detail = client.get(
        f"/v1/projects/{project_id}/jobs/{job['job_id']}", headers=HEADERS
    ).json()
    assert detail["status"] == "awaiting_provider"
    assert "plan" not in detail


def test_ai_plan_endpoint_persists_validated_plan_without_execution(monkeypatch):
    from app import main as main_module
    monkeypatch.setenv("OPENAI_API_KEY", "test-only-key")
    monkeypatch.setenv("OPENAI_MODEL", "test-model")
    monkeypatch.setattr(main_module, "generate_task_plan", lambda *args: {
        "provider": "openai", "model": "test-model",
        "plan": {"summary": "Review the project safely.", "steps": [{
            "title": "Inspect architecture",
            "description": "Review source structure and API boundaries.",
            "verification": "Record findings with file references.",
        }]},
    })
    created = client.post("/v1/projects", headers=HEADERS, json={"name": "Plan Project"})
    project_id = created.json()["id"]
    job = client.post(
        f"/v1/projects/{project_id}/jobs", headers=HEADERS,
        json={"request_text": "Review the app architecture and propose improvements."},
    ).json()
    planned = client.post(
        f"/v1/projects/{project_id}/jobs/{job['job_id']}/plan", headers=HEADERS
    )
    assert planned.status_code == 200
    assert planned.json()["status"] == "planned"
    assert planned.json()["executed"] is False
    assert planned.json()["untrusted_output"] is True
    assert planned.json()["plan"]["steps"][0]["title"] == "Inspect architecture"
    detail = client.get(
        f"/v1/projects/{project_id}/jobs/{job['job_id']}", headers=HEADERS
    ).json()
    assert detail["status"] == "planned"
    assert detail["plan_model"] == "test-model"
    assert detail["plan_untrusted"] is True
    repeated = client.post(
        f"/v1/projects/{project_id}/jobs/{job['job_id']}/plan", headers=HEADERS
    )
    assert repeated.status_code == 200
    assert repeated.json()["plan"] == planned.json()["plan"]


def test_ai_planning_obeys_project_policy(monkeypatch):
    from app import main as main_module
    monkeypatch.setattr(
        main_module, "generate_task_plan",
        lambda *args: (_ for _ in ()).throw(AssertionError("provider must not be called")),
    )
    created = client.post("/v1/projects", headers=HEADERS, json={"name": "Plan Policy"})
    project_id = created.json()["id"]
    client.put(
        f"/v1/projects/{project_id}/policy", headers=HEADERS,
        json={"rules": {"ai.plan": "deny"}},
    )
    job = client.post(
        f"/v1/projects/{project_id}/jobs", headers=HEADERS,
        json={"request_text": "Review the app architecture and propose improvements."},
    ).json()
    response = client.post(
        f"/v1/projects/{project_id}/jobs/{job['job_id']}/plan", headers=HEADERS
    )
    assert response.status_code == 403
    assert client.get(
        f"/v1/projects/{project_id}/jobs/{job['job_id']}", headers=HEADERS
    ).json()["status"] == "awaiting_provider"


def test_capabilities_distinguish_planning_from_general_model_execution(monkeypatch):
    monkeypatch.setenv("OPENAI_API_KEY", "never-return-this-secret")
    monkeypatch.setenv("OPENAI_MODEL", "test-model")
    response = client.get("/v1/system/capabilities", headers=HEADERS)
    assert response.status_code == 200
    capabilities = {item["id"]: item for item in response.json()["capabilities"]}
    assert capabilities["ai_task_planning"]["status"] == "available"
    assert capabilities["ai_task_planning"]["executes_code"] is False
    assert capabilities["ai_model_execution"]["status"] == "not_configured"
    assert "never-return-this-secret" not in response.text



def test_ai_planning_daily_budget_is_enforced_per_project(monkeypatch):
    from app import main as main_module
    monkeypatch.setenv("OPENAI_API_KEY", "test-only-key")
    monkeypatch.setenv("OPENAI_MODEL", "test-model")
    monkeypatch.setenv("APPFORGE_AI_MAX_PLANS_PER_PROJECT_PER_DAY", "1")
    calls = []
    monkeypatch.setattr(main_module, "generate_task_plan", lambda *args: (
        calls.append(args) or {
            "provider": "openai", "model": "test-model",
            "plan": {"summary": "Plan", "steps": [{
                "title": "Review", "description": "Inspect code.",
                "verification": "Tests pass.",
            }]},
        }
    ))
    created = client.post("/v1/projects", headers=HEADERS, json={"name": "Budget Project"})
    project_id = created.json()["id"]
    jobs = [
        client.post(f"/v1/projects/{project_id}/jobs", headers=HEADERS,
                    json={"request_text": request}).json()["job_id"]
        for request in ("Review the first feature request.", "Review the second feature request.")
    ]
    first = client.post(f"/v1/projects/{project_id}/jobs/{jobs[0]}/plan", headers=HEADERS)
    second = client.post(f"/v1/projects/{project_id}/jobs/{jobs[1]}/plan", headers=HEADERS)
    assert first.status_code == 200
    assert second.status_code == 429
    assert len(calls) == 1
    usage = client.get(f"/v1/projects/{project_id}/ai-usage", headers=HEADERS).json()
    assert usage["used"] == 1 and usage["daily_limit"] == 1 and usage["remaining"] == 0


def test_ai_provider_failure_releases_job_state_but_consumes_budget(monkeypatch):
    from app import main as main_module
    monkeypatch.setenv("OPENAI_API_KEY", "test-only-key")
    monkeypatch.setenv("OPENAI_MODEL", "test-model")
    monkeypatch.setenv("APPFORGE_AI_MAX_PLANS_PER_PROJECT_PER_DAY", "3")
    monkeypatch.setattr(main_module, "generate_task_plan",
                        lambda *args: (_ for _ in ()).throw(main_module.ProviderFailure("provider unavailable")))
    created = client.post("/v1/projects", headers=HEADERS, json={"name": "Retry State"})
    project_id = created.json()["id"]
    job = client.post(f"/v1/projects/{project_id}/jobs", headers=HEADERS,
                      json={"request_text": "Review the app and suggest improvements."}).json()
    failed = client.post(f"/v1/projects/{project_id}/jobs/{job['job_id']}/plan", headers=HEADERS)
    assert failed.status_code == 502
    detail = client.get(f"/v1/projects/{project_id}/jobs/{job['job_id']}", headers=HEADERS).json()
    assert detail["status"] == "awaiting_provider"
    usage = client.get(f"/v1/projects/{project_id}/ai-usage", headers=HEADERS).json()
    assert usage["used"] == 1 and usage["remaining"] == 2



def test_github_file_api_requires_active_allowlisted_repository(monkeypatch):
    from app.store import connection
    installation_id = "999001"
    with connection() as conn:
        conn.execute(
            "INSERT OR REPLACE INTO github_installations(installation_id,account_login,account_type,status) VALUES(?,?,?,?)",
            (installation_id, "appforge-test", "User", "active"),
        )
        conn.execute(
            "INSERT OR REPLACE INTO github_repositories(installation_id,full_name,private) VALUES(?,?,?)",
            (installation_id, "appforge-test/read-only-demo", 1),
        )
    monkeypatch.delenv("GITHUB_APP_ID", raising=False)
    monkeypatch.delenv("GITHUB_APP_PRIVATE_KEY", raising=False)
    linked = client.get(
        f"/v1/integrations/github/installations/{installation_id}/repositories/appforge-test/read-only-demo/contents/README.md",
        headers=HEADERS,
    )
    assert linked.status_code == 503
    unlinked = client.get(
        f"/v1/integrations/github/installations/{installation_id}/repositories/appforge-test/other/contents/README.md",
        headers=HEADERS,
    )
    assert unlinked.status_code == 404
