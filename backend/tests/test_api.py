import os
import tempfile

os.environ["APPFORGE_API_TOKEN"] = "test-owner-token"
_db = tempfile.NamedTemporaryFile(suffix=".db", delete=False)
os.environ["APPFORGE_DB_PATH"] = _db.name

from fastapi.testclient import TestClient
from app.main import app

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
