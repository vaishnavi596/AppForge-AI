"""AppForge AI API: first secure project/policy/approval foundation.

No AI provider, GitHub write, shell, SSH, deployment or code execution endpoint
is exposed in this milestone. Those tools must be added behind isolated workers.
"""
from __future__ import annotations

import json
import os
import uuid
from datetime import datetime, timezone
from contextlib import asynccontextmanager
from typing import Any

from fastapi import Depends, FastAPI, HTTPException, Request, status
from pydantic import BaseModel, ConfigDict, Field, HttpUrl, field_validator

from .policy import evaluate, validate_rules
from .security import require_owner, verify_github_webhook
from .store import connection, default_policy, initialize, row_dict, write_audit
from .provider import ProviderFailure, ProviderUnavailable, generate_task_plan, provider_configured
from .github_app import GitHubAppFailure, GitHubAppNotConfigured, read_repository_file


@asynccontextmanager
async def lifespan(_: FastAPI):
    initialize()
    yield


app = FastAPI(
    title="AppForge AI API",
    version="0.1.0",
    description="Owner-authenticated project registry and policy foundation.",
    lifespan=lifespan,
)


class StrictRequestModel(BaseModel):
    model_config = ConfigDict(extra="forbid")


class ProjectCreate(StrictRequestModel):
    name: str = Field(min_length=1, max_length=120)
    description: str = Field(default="", max_length=2000)
    repository_url: HttpUrl | None = None

    @field_validator("name")
    @classmethod
    def name_must_not_be_blank(cls, value: str) -> str:
        value = value.strip()
        if not value:
            raise ValueError("Project name cannot be blank.")
        return value

    @field_validator("description")
    @classmethod
    def trim_description(cls, value: str) -> str:
        return value.strip()


class ProjectUpdate(StrictRequestModel):
    name: str | None = Field(default=None, min_length=1, max_length=120)
    description: str | None = Field(default=None, max_length=2000)
    repository_url: HttpUrl | None = None

    @field_validator("name")
    @classmethod
    def optional_name_must_not_be_blank(cls, value: str | None) -> str | None:
        if value is None:
            return value
        value = value.strip()
        if not value:
            raise ValueError("Project name cannot be blank.")
        return value

    @field_validator("description")
    @classmethod
    def trim_optional_description(cls, value: str | None) -> str | None:
        return value.strip() if value is not None else None


class PolicyUpdate(StrictRequestModel):
    rules: dict[str, str]


class ActionRequest(StrictRequestModel):
    action: str = Field(min_length=1, max_length=120)
    summary: str = Field(min_length=1, max_length=1000)
    details: dict[str, Any] = Field(default_factory=dict)

    @field_validator("action", "summary")
    @classmethod
    def required_text_must_not_be_blank(cls, value: str) -> str:
        value = value.strip()
        if not value:
            raise ValueError("Field cannot be blank.")
        return value

    @field_validator("details")
    @classmethod
    def details_must_be_bounded(cls, value: dict[str, Any]) -> dict[str, Any]:
        if len(json.dumps(value, ensure_ascii=False).encode("utf-8")) > 10000:
            raise ValueError("Action details must not exceed 10 KB.")
        return value


class ApprovalDecision(StrictRequestModel):
    decision: str = Field(pattern="^(approve|deny)$")


class JobCreate(StrictRequestModel):
    request_text: str = Field(min_length=5, max_length=12000)

    @field_validator("request_text")
    @classmethod
    def request_must_not_be_blank(cls, value: str) -> str:
        value = value.strip()
        if len(value) < 5:
            raise ValueError("Task request must contain at least 5 non-whitespace characters.")
        return value


class KnowledgeCreate(StrictRequestModel):
    project_id: str | None = None
    title: str = Field(min_length=1, max_length=240)
    source_url: HttpUrl
    publisher: str = Field(min_length=1, max_length=160)
    retrieved_at: str = Field(min_length=10, max_length=40)
    version_label: str = Field(default="", max_length=120)
    confidence: float = Field(ge=0.0, le=1.0)
    review_after: str | None = Field(default=None, max_length=40)
    content: str = Field(min_length=1, max_length=20000)

    @field_validator("title", "publisher", "content")
    @classmethod
    def knowledge_text_must_not_be_blank(cls, value: str) -> str:
        value = value.strip()
        if not value:
            raise ValueError("Knowledge text fields cannot be blank.")
        return value


AGENT_ROLES = [
    {"id": "project_manager", "name": "Project Manager", "scope": "requirements, milestones and task tracking"},
    {"id": "researcher", "name": "Researcher", "scope": "source-backed technical and market research"},
    {"id": "architect", "name": "Software Architect", "scope": "system design, APIs and data models"},
    {"id": "ui_ux", "name": "UI/UX Designer", "scope": "flows, wireframes and visual review"},
    {"id": "developer", "name": "Developer", "scope": "code analysis and implementation"},
    {"id": "database_api", "name": "Database/API Engineer", "scope": "schemas, migrations and API contracts"},
    {"id": "qa", "name": "QA Engineer", "scope": "tests, regressions and evidence"},
    {"id": "security", "name": "Security Reviewer", "scope": "threat modeling and security review"},
    {"id": "server_ops", "name": "Server Operations", "scope": "approved infrastructure operations"},
]


@app.get("/health")
def health():
    return {"status": "ok", "service": "appforge-api", "version": app.version}


@app.get("/v1/system/capabilities")
def system_capabilities(_: str = Depends(require_owner)):
    """Machine-readable feature contract for clients; never imply unavailable work is live."""
    return {
        "service": "appforge-api",
        "api_version": app.version,
        "capabilities": [
            {"id": "project_registry", "status": "available"},
            {"id": "policy_and_version_history", "status": "available"},
            {"id": "approval_recording", "status": "available", "executes_actions": False},
            {"id": "audit_history", "status": "available"},
            {"id": "task_intake_and_cancellation", "status": "available", "executes_tasks": False},
            {"id": "github_webhook_metadata", "status": "available", "reads_repository_contents": False},
            {"id": "source_attributed_knowledge", "status": "available", "automatic_verification": False},
            {"id": "ai_model_execution", "status": "not_configured"},
            {"id": "ai_task_planning", "status": "available" if os.environ.get("OPENAI_API_KEY") and os.environ.get("OPENAI_MODEL") else "not_configured", "executes_code": False},
            {"id": "isolated_code_workers", "status": "not_implemented"},
            {"id": "android_backend_sync", "status": "not_implemented"},
            {"id": "production_identity_and_mfa", "status": "not_implemented"},
        ],
    }


@app.get("/v1/projects")
def list_projects(include_archived: bool = False, limit: int = 100, offset: int = 0,
                  _: str = Depends(require_owner)):
    if limit < 1 or limit > 200 or offset < 0:
        raise HTTPException(status_code=422, detail="limit must be 1..200 and offset must be non-negative.")
    with connection() as conn:
        where = "" if include_archived else "WHERE archived_at IS NULL"
        rows = conn.execute(
            f"SELECT * FROM projects {where} ORDER BY updated_at DESC, id DESC LIMIT ? OFFSET ?",
            (limit, offset),
        ).fetchall()
        total = conn.execute(f"SELECT COUNT(*) FROM projects {where}").fetchone()[0]
        return {"items": [row_dict(row) for row in rows], "total": total,
                "limit": limit, "offset": offset}


@app.post("/v1/projects", status_code=status.HTTP_201_CREATED)
def create_project(payload: ProjectCreate, _: str = Depends(require_owner)):
    project_id = str(uuid.uuid4())
    with connection() as conn:
        conn.execute(
            "INSERT INTO projects(id,name,description,repository_url) VALUES(?,?,?,?)",
            (project_id, payload.name.strip(), payload.description,
             str(payload.repository_url) if payload.repository_url else None),
        )
        initial_rules = default_policy()
        initial_json = json.dumps(initial_rules, sort_keys=True)
        conn.execute(
            "INSERT INTO policies(project_id,version,rules_json) VALUES(?,?,?)",
            (project_id, 1, initial_json),
        )
        conn.execute(
            "INSERT INTO policy_versions(project_id,version,rules_json) VALUES(?,?,?)",
            (project_id, 1, initial_json),
        )
        write_audit(conn, project_id, "project.create", "allow", "Owner created project.")
        row = conn.execute("SELECT * FROM projects WHERE id=?", (project_id,)).fetchone()
        return row_dict(row)


def _project_or_404(conn, project_id: str):
    row = conn.execute("SELECT * FROM projects WHERE id=?", (project_id,)).fetchone()
    if row is None:
        raise HTTPException(status_code=404, detail="Project not found.")
    return row


def _active_project_or_409(conn, project_id: str):
    row = _project_or_404(conn, project_id)
    if row["archived_at"] is not None:
        raise HTTPException(status_code=409, detail="Project is archived; restore it before making changes.")
    return row


@app.get("/v1/projects/{project_id}")
def get_project(project_id: str, _: str = Depends(require_owner)):
    with connection() as conn:
        return row_dict(_project_or_404(conn, project_id))


@app.patch("/v1/projects/{project_id}")
def update_project(project_id: str, payload: ProjectUpdate, _: str = Depends(require_owner)):
    changes = payload.model_dump(exclude_unset=True)
    if not changes:
        raise HTTPException(status_code=422, detail="Provide at least one project field to update.")
    if "name" in changes and changes["name"] is not None:
        changes["name"] = changes["name"].strip()
        if not changes["name"]:
            raise HTTPException(status_code=422, detail="Project name cannot be blank.")
    if "repository_url" in changes and changes["repository_url"] is not None:
        changes["repository_url"] = str(changes["repository_url"])
    with connection() as conn:
        _active_project_or_409(conn, project_id)
        assignments = ", ".join(f"{key}=?" for key in changes)
        conn.execute(
            f"UPDATE projects SET {assignments}, updated_at=strftime('%Y-%m-%dT%H:%M:%fZ','now') WHERE id=?",
            (*changes.values(), project_id),
        )
        write_audit(conn, project_id, "project.update", "allow",
                    "Owner updated project metadata.", {"fields": sorted(changes)})
        return row_dict(_project_or_404(conn, project_id))


@app.post("/v1/projects/{project_id}/archive")
def archive_project(project_id: str, _: str = Depends(require_owner)):
    with connection() as conn:
        row = _project_or_404(conn, project_id)
        if row["archived_at"] is not None:
            raise HTTPException(status_code=409, detail="Project is already archived.")
        conn.execute(
            "UPDATE projects SET archived_at=strftime('%Y-%m-%dT%H:%M:%fZ','now'), updated_at=strftime('%Y-%m-%dT%H:%M:%fZ','now') WHERE id=?",
            (project_id,),
        )
        write_audit(conn, project_id, "project.archive", "allow",
                    "Owner archived project; data was retained.")
        return {"project_id": project_id, "archived": True, "data_deleted": False}


@app.post("/v1/projects/{project_id}/restore")
def restore_project(project_id: str, _: str = Depends(require_owner)):
    with connection() as conn:
        row = _project_or_404(conn, project_id)
        if row["archived_at"] is None:
            raise HTTPException(status_code=409, detail="Project is not archived.")
        conn.execute(
            "UPDATE projects SET archived_at=NULL, updated_at=strftime('%Y-%m-%dT%H:%M:%fZ','now') WHERE id=?",
            (project_id,),
        )
        write_audit(conn, project_id, "project.restore", "allow",
                    "Owner restored archived project.")
        return {"project_id": project_id, "archived": False, "data_deleted": False}


@app.get("/v1/projects/{project_id}/policy")
def get_policy(project_id: str, _: str = Depends(require_owner)):
    with connection() as conn:
        _project_or_404(conn, project_id)
        row = conn.execute("SELECT * FROM policies WHERE project_id=?", (project_id,)).fetchone()
        return {"project_id": project_id, "version": row["version"], "rules": json.loads(row["rules_json"])}


@app.put("/v1/projects/{project_id}/policy")
def update_policy(project_id: str, payload: PolicyUpdate, _: str = Depends(require_owner)):
    try:
        rules = validate_rules(payload.rules)
    except ValueError as exc:
        raise HTTPException(status_code=422, detail=str(exc)) from exc
    with connection() as conn:
        _active_project_or_409(conn, project_id)
        current = conn.execute("SELECT version FROM policies WHERE project_id=?", (project_id,)).fetchone()
        version = int(current["version"]) + 1
        rules_json = json.dumps(rules, sort_keys=True)
        conn.execute(
            "UPDATE policies SET version=?,rules_json=? WHERE project_id=?",
            (version, rules_json, project_id),
        )
        conn.execute(
            "INSERT INTO policy_versions(project_id,version,rules_json) VALUES(?,?,?)",
            (project_id, version, rules_json),
        )
        write_audit(conn, project_id, "policy.update", "allow", "Owner updated project policy.", {"version": version})
        return {"project_id": project_id, "version": version, "rules": rules}


@app.post("/v1/projects/{project_id}/actions")
def request_action(project_id: str, payload: ActionRequest, _: str = Depends(require_owner)):
    with connection() as conn:
        _active_project_or_409(conn, project_id)
        row = conn.execute("SELECT rules_json FROM policies WHERE project_id=?", (project_id,)).fetchone()
        rules = json.loads(row["rules_json"])
        decision, reason = evaluate(rules, payload.action)
        if decision == "allow":
            write_audit(conn, project_id, payload.action, decision, reason, payload.details)
            return {"decision": decision, "reason": reason, "executed": False,
                    "message": "Authorized only; no external action is executed by this foundation API."}
        if decision == "deny":
            write_audit(conn, project_id, payload.action, decision, reason, payload.details)
            return {"decision": decision, "reason": reason, "executed": False}
        approval_id = str(uuid.uuid4())
        conn.execute(
            "INSERT INTO approvals(id,project_id,action,summary) VALUES(?,?,?,?)",
            (approval_id, project_id, payload.action, payload.summary),
        )
        write_audit(conn, project_id, payload.action, decision, reason,
                    {"approval_id": approval_id, **payload.details})
        return {"decision": decision, "reason": reason, "approval_id": approval_id, "executed": False}


@app.get("/v1/projects/{project_id}/audit")
def list_audit(project_id: str, limit: int = 100, offset: int = 0,
               action: str | None = None, decision: str | None = None,
               _: str = Depends(require_owner)):
    if limit < 1 or limit > 500 or offset < 0:
        raise HTTPException(status_code=422, detail="limit must be 1..500 and offset must be non-negative.")
    if decision is not None and decision not in {"allow", "deny", "require_approval"}:
        raise HTTPException(status_code=422, detail="Unsupported audit decision filter.")
    with connection() as conn:
        _project_or_404(conn, project_id)
        where = "WHERE project_id=?"
        params: list[Any] = [project_id]
        if action:
            where += " AND action=?"
            params.append(action)
        if decision:
            where += " AND decision=?"
            params.append(decision)
        rows = conn.execute(
            f"SELECT * FROM audit_events {where} ORDER BY id DESC LIMIT ? OFFSET ?",
            (*params, limit, offset),
        ).fetchall()
        total = conn.execute(f"SELECT COUNT(*) FROM audit_events {where}", params).fetchone()[0]
        result = [row_dict(row) for row in rows]
        for item in result:
            item["details"] = json.loads(item.pop("details_json"))
        return {"items": result, "total": total, "limit": limit, "offset": offset}


@app.get("/v1/projects/{project_id}/approvals")
def list_approvals(project_id: str, limit: int = 50, offset: int = 0,
                   approval_status: str | None = None, _: str = Depends(require_owner)):
    if limit < 1 or limit > 200 or offset < 0:
        raise HTTPException(status_code=422, detail="limit must be 1..200 and offset must be non-negative.")
    if approval_status is not None and approval_status not in {"pending", "approved", "rejected"}:
        raise HTTPException(status_code=422, detail="Unsupported approval status filter.")
    with connection() as conn:
        _project_or_404(conn, project_id)
        where = "WHERE project_id=?"
        params: list[Any] = [project_id]
        if approval_status:
            where += " AND status=?"
            params.append(approval_status)
        rows = conn.execute(
            f"SELECT * FROM approvals {where} ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?",
            (*params, limit, offset),
        ).fetchall()
        total = conn.execute(f"SELECT COUNT(*) FROM approvals {where}", params).fetchone()[0]
        return {"items": [row_dict(row) for row in rows], "total": total,
                "limit": limit, "offset": offset}


@app.post("/v1/projects/{project_id}/approvals/{approval_id}/decision")
def decide_approval(project_id: str, approval_id: str, payload: ApprovalDecision,
                    _: str = Depends(require_owner)):
    with connection() as conn:
        _active_project_or_409(conn, project_id)
        row = conn.execute(
            "SELECT * FROM approvals WHERE id=? AND project_id=?",
            (approval_id, project_id),
        ).fetchone()
        if row is None:
            raise HTTPException(status_code=404, detail="Approval request not found.")
        if row["status"] != "pending":
            raise HTTPException(status_code=409, detail="Approval request is no longer pending.")
        new_status = "approved" if payload.decision == "approve" else "rejected"
        changed = conn.execute(
            "UPDATE approvals SET status=? WHERE id=? AND project_id=? AND status='pending'",
            (new_status, approval_id, project_id),
        ).rowcount
        if changed != 1:
            raise HTTPException(status_code=409, detail="Approval state changed; refresh and retry.")
        write_audit(
            conn, project_id, "approval." + payload.decision, "allow",
            "Owner recorded an approval decision. This does not execute the requested action.",
            {"approval_id": approval_id, "requested_action": row["action"]},
        )
        return {
            "approval_id": approval_id,
            "status": new_status,
            "executed": False,
            "message": "Decision recorded only; no command, code change or deployment was executed.",
        }


@app.get("/v1/agents")
def list_agent_roles(_: str = Depends(require_owner)):
    return {
        "items": AGENT_ROLES,
        "execution_enabled": False,
        "message": "Role catalogue only. No AI models or agents are connected in this milestone.",
    }


@app.post("/v1/projects/{project_id}/jobs", status_code=status.HTTP_202_ACCEPTED)
def create_job(project_id: str, payload: JobCreate, _: str = Depends(require_owner)):
    job_id = str(uuid.uuid4())
    with connection() as conn:
        _active_project_or_409(conn, project_id)
        conn.execute(
            "INSERT INTO jobs(id,project_id,request_text,status) VALUES(?,?,?,'awaiting_provider')",
            (job_id, project_id, payload.request_text.strip()),
        )
        write_audit(conn, project_id, "job.submit", "allow",
                    "Task saved; no AI provider or execution worker is connected.",
                    {"job_id": job_id})
        return {
            "job_id": job_id,
            "status": "awaiting_provider",
            "executed": False,
            "message": "Request saved for future AI orchestration. No model was called and no code was changed.",
        }


@app.post("/v1/projects/{project_id}/jobs/{job_id}/plan")
def plan_job(project_id: str, job_id: str, _: str = Depends(require_owner)):
    """Generate a bounded text plan only; provider output is untrusted and never executed."""
    with connection() as conn:
        _active_project_or_409(conn, project_id)
        project = conn.execute("SELECT name,description FROM projects WHERE id=?", (project_id,)).fetchone()
        job = conn.execute("SELECT request_text,status FROM jobs WHERE id=? AND project_id=?", (job_id, project_id)).fetchone()
        if job is None:
            raise HTTPException(status_code=404, detail="Job not found.")
        if job["status"] == "planned":
            saved = conn.execute("SELECT plan_json,provider,model,created_at FROM task_plans WHERE job_id=?", (job_id,)).fetchone()
            if saved is not None:
                return {"job_id": job_id, "status": "planned", "plan": json.loads(saved["plan_json"]), "provider": saved["provider"], "model": saved["model"], "created_at": saved["created_at"], "executed": False, "untrusted_output": True}
        if job["status"] != "awaiting_provider":
            raise HTTPException(status_code=409, detail="Job is already being planned or cannot be planned.")
        rules_row = conn.execute("SELECT rules_json FROM policies WHERE project_id=?", (project_id,)).fetchone()
        decision, reason = evaluate(json.loads(rules_row["rules_json"]), "ai.plan")
        if decision != "allow":
            write_audit(conn, project_id, "job.plan", decision, reason, {"job_id": job_id})
            raise HTTPException(status_code=403, detail=f"AI planning blocked by project policy: {reason}")
        if not provider_configured():
            raise HTTPException(status_code=503, detail="AI planning is not configured on the backend.")
        try:
            daily_limit = int(os.environ.get("APPFORGE_AI_MAX_PLANS_PER_PROJECT_PER_DAY", "20"))
        except ValueError:
            raise HTTPException(status_code=503, detail="AI planning budget configuration is invalid.") from None
        if daily_limit < 1 or daily_limit > 1000:
            raise HTTPException(status_code=503, detail="AI planning budget must be between 1 and 1000 plans per project per UTC day.")
        usage_date = datetime.now(timezone.utc).date().isoformat()
        claimed = conn.execute(
            "UPDATE jobs SET status='planning' WHERE id=? AND project_id=? AND status='awaiting_provider'",
            (job_id, project_id),
        ).rowcount
        if claimed != 1:
            raise HTTPException(status_code=409, detail="Job state changed; refresh before retrying.")
        reserved = conn.execute(
            """INSERT INTO ai_plan_usage(project_id,usage_date,plan_count) VALUES(?,?,1)
            ON CONFLICT(project_id,usage_date) DO UPDATE SET plan_count=plan_count+1
            WHERE ai_plan_usage.plan_count < ?""",
            (project_id, usage_date, daily_limit),
        ).rowcount
        if reserved != 1:
            raise HTTPException(status_code=429, detail="Daily AI planning budget reached for this project.")
        request_text, project_name, project_description = job["request_text"], project["name"], project["description"]
    try:
        result = generate_task_plan(request_text, project_name, project_description)
    except ProviderUnavailable as exc:
        with connection() as conn:
            conn.execute("UPDATE jobs SET status='awaiting_provider' WHERE id=? AND project_id=? AND status='planning'", (job_id, project_id))
        raise HTTPException(status_code=503, detail=str(exc)) from exc
    except ProviderFailure as exc:
        with connection() as conn:
            conn.execute("UPDATE jobs SET status='awaiting_provider' WHERE id=? AND project_id=? AND status='planning'", (job_id, project_id))
        raise HTTPException(status_code=502, detail=str(exc)) from exc
    except Exception:
        with connection() as conn:
            conn.execute("UPDATE jobs SET status='awaiting_provider' WHERE id=? AND project_id=? AND status='planning'", (job_id, project_id))
        raise
    plan_json = json.dumps(result["plan"], ensure_ascii=False, separators=(",", ":"))
    try:
        with connection() as conn:
            _active_project_or_409(conn, project_id)
            changed = conn.execute("UPDATE jobs SET status='planned' WHERE id=? AND project_id=? AND status='planning'", (job_id, project_id)).rowcount
            if changed != 1:
                raise HTTPException(status_code=409, detail="Job state changed while planning; refresh before retrying.")
            conn.execute("INSERT INTO task_plans(job_id,provider,model,plan_json) VALUES(?,?,?,?)", (job_id, result["provider"], result["model"], plan_json))
            write_audit(conn, project_id, "job.plan", "allow", "AI generated a text-only plan; output is untrusted and no tools or code were executed.", {"job_id": job_id, "provider": result["provider"], "model": result["model"]})
            saved = conn.execute("SELECT created_at FROM task_plans WHERE job_id=?", (job_id,)).fetchone()
    except Exception:
        with connection() as conn:
            conn.execute("UPDATE jobs SET status='awaiting_provider' WHERE id=? AND project_id=? AND status='planning'", (job_id, project_id))
        raise
    return {"job_id": job_id, "status": "planned", "plan": result["plan"], "provider": result["provider"], "model": result["model"], "created_at": saved["created_at"], "executed": False, "untrusted_output": True}


@app.get("/v1/projects/{project_id}/ai-usage")
def get_ai_usage(project_id: str, _: str = Depends(require_owner)):
    try:
        daily_limit = int(os.environ.get("APPFORGE_AI_MAX_PLANS_PER_PROJECT_PER_DAY", "20"))
    except ValueError:
        raise HTTPException(status_code=503, detail="AI planning budget configuration is invalid.") from None
    if daily_limit < 1 or daily_limit > 1000:
        raise HTTPException(status_code=503, detail="AI planning budget must be between 1 and 1000 plans per project per UTC day.")
    usage_date = datetime.now(timezone.utc).date().isoformat()
    with connection() as conn:
        _project_or_404(conn, project_id)
        row = conn.execute("SELECT plan_count FROM ai_plan_usage WHERE project_id=? AND usage_date=?", (project_id, usage_date)).fetchone()
        used = int(row["plan_count"]) if row else 0
        return {"project_id": project_id, "period": "UTC day", "usage_date": usage_date,
                "used": used, "daily_limit": daily_limit, "remaining": max(0, daily_limit - used)}


def plan_job(project_id: str, job_id: str, _: str = Depends(require_owner)):
    """Generate a bounded text plan only; provider output is untrusted and never executed."""
    with connection() as conn:
        _active_project_or_409(conn, project_id)
        project = conn.execute("SELECT name,description FROM projects WHERE id=?", (project_id,)).fetchone()
        job = conn.execute("SELECT request_text,status FROM jobs WHERE id=? AND project_id=?", (job_id, project_id)).fetchone()
        if job is None:
            raise HTTPException(status_code=404, detail="Job not found.")
        if job["status"] == "cancelled":
            raise HTTPException(status_code=409, detail="Cancelled jobs cannot be planned.")
        if job["status"] == "planned":
            saved = conn.execute("SELECT plan_json,provider,model,created_at FROM task_plans WHERE job_id=?", (job_id,)).fetchone()
            if saved is not None:
                return {"job_id": job_id, "status": "planned", "plan": json.loads(saved["plan_json"]), "provider": saved["provider"], "model": saved["model"], "created_at": saved["created_at"], "executed": False, "untrusted_output": True}
        rules_row = conn.execute("SELECT rules_json FROM policies WHERE project_id=?", (project_id,)).fetchone()
        decision, reason = evaluate(json.loads(rules_row["rules_json"]), "ai.plan")
        if decision != "allow":
            write_audit(conn, project_id, "job.plan", decision, reason, {"job_id": job_id})
            raise HTTPException(status_code=403, detail=f"AI planning blocked by project policy: {reason}")
        request_text, project_name, project_description = job["request_text"], project["name"], project["description"]
    try:
        result = generate_task_plan(request_text, project_name, project_description)
    except ProviderUnavailable as exc:
        raise HTTPException(status_code=503, detail=str(exc)) from exc
    except ProviderFailure as exc:
        raise HTTPException(status_code=502, detail=str(exc)) from exc
    plan_json = json.dumps(result["plan"], ensure_ascii=False, separators=(",", ":"))
    with connection() as conn:
        _active_project_or_409(conn, project_id)
        changed = conn.execute("UPDATE jobs SET status='planned' WHERE id=? AND project_id=? AND status='awaiting_provider'", (job_id, project_id)).rowcount
        if changed != 1:
            raise HTTPException(status_code=409, detail="Job state changed while planning; refresh before retrying.")
        conn.execute("INSERT INTO task_plans(job_id,provider,model,plan_json) VALUES(?,?,?,?)", (job_id, result["provider"], result["model"], plan_json))
        write_audit(conn, project_id, "job.plan", "allow", "AI generated a text-only plan; output is untrusted and no tools or code were executed.", {"job_id": job_id, "provider": result["provider"], "model": result["model"]})
        saved = conn.execute("SELECT created_at FROM task_plans WHERE job_id=?", (job_id,)).fetchone()
    return {"job_id": job_id, "status": "planned", "plan": result["plan"], "provider": result["provider"], "model": result["model"], "created_at": saved["created_at"], "executed": False, "untrusted_output": True}

@app.get("/v1/projects/{project_id}/jobs")
def list_jobs(project_id: str, limit: int = 50, offset: int = 0,
              job_status: str | None = None, _: str = Depends(require_owner)):
    if limit < 1 or limit > 200 or offset < 0:
        raise HTTPException(status_code=422, detail="limit must be 1..200 and offset must be non-negative.")
    if job_status is not None and job_status not in {"awaiting_provider", "planning", "planned", "cancelled"}:
        raise HTTPException(status_code=422, detail="Unsupported job status filter.")
    with connection() as conn:
        _project_or_404(conn, project_id)
        where = "WHERE project_id=?"
        params: list[Any] = [project_id]
        if job_status:
            where += " AND status=?"
            params.append(job_status)
        rows = conn.execute(
            f"SELECT id,project_id,request_text,status,created_at FROM jobs {where} ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?",
            (*params, limit, offset),
        ).fetchall()
        total = conn.execute(f"SELECT COUNT(*) FROM jobs {where}", params).fetchone()[0]
        return {"items": [row_dict(row) for row in rows], "total": total,
                "limit": limit, "offset": offset}


@app.get("/v1/projects/{project_id}/jobs/{job_id}")
def get_job(project_id: str, job_id: str, _: str = Depends(require_owner)):
    with connection() as conn:
        _project_or_404(conn, project_id)
        row = conn.execute(
            "SELECT id,project_id,request_text,status,created_at FROM jobs WHERE id=? AND project_id=?",
            (job_id, project_id),
        ).fetchone()
        if row is None:
            raise HTTPException(status_code=404, detail="Job not found.")
        result = row_dict(row)
        plan = conn.execute("SELECT provider,model,plan_json,created_at FROM task_plans WHERE job_id=?", (job_id,)).fetchone()
        if plan is not None:
            result["plan"] = json.loads(plan["plan_json"])
            result["plan_provider"] = plan["provider"]
            result["plan_model"] = plan["model"]
            result["plan_created_at"] = plan["created_at"]
            result["plan_untrusted"] = True
        return result


@app.post("/v1/projects/{project_id}/jobs/{job_id}/cancel")
def cancel_job(project_id: str, job_id: str, _: str = Depends(require_owner)):
    with connection() as conn:
        _active_project_or_409(conn, project_id)
        row = conn.execute(
            "SELECT status FROM jobs WHERE id=? AND project_id=?",
            (job_id, project_id),
        ).fetchone()
        if row is None:
            raise HTTPException(status_code=404, detail="Job not found.")
        if row["status"] != "awaiting_provider":
            raise HTTPException(status_code=409, detail="Only jobs awaiting a provider can be cancelled.")
        changed = conn.execute(
            "UPDATE jobs SET status='cancelled' WHERE id=? AND project_id=? AND status='awaiting_provider'",
            (job_id, project_id),
        ).rowcount
        if changed != 1:
            raise HTTPException(status_code=409, detail="Job state changed; refresh and retry.")
        write_audit(conn, project_id, "job.cancel", "allow",
                    "Owner cancelled a queued task before execution.", {"job_id": job_id})
        return {"job_id": job_id, "status": "cancelled", "executed": False}


@app.post("/v1/knowledge", status_code=status.HTTP_201_CREATED)
def create_knowledge(payload: KnowledgeCreate, _: str = Depends(require_owner)):
    item_id = str(uuid.uuid4())
    with connection() as conn:
        if payload.project_id:
            _active_project_or_409(conn, payload.project_id)
        conn.execute(
            """INSERT INTO knowledge_items
            (id,project_id,title,source_url,publisher,retrieved_at,version_label,confidence,review_after,content)
            VALUES(?,?,?,?,?,?,?,?,?,?)""",
            (item_id, payload.project_id, payload.title, str(payload.source_url),
             payload.publisher, payload.retrieved_at, payload.version_label,
             payload.confidence, payload.review_after, payload.content),
        )
        write_audit(conn, payload.project_id, "knowledge.create", "allow",
                    "Source-attributed knowledge item stored.", {"knowledge_id": item_id})
        return {"id": item_id, "status": "stored", "verified": False,
                "message": "Source metadata stored; content has not been independently verified."}


@app.get("/v1/knowledge")
def list_knowledge(project_id: str | None = None, limit: int = 100, offset: int = 0,
                   _: str = Depends(require_owner)):
    if limit < 1 or limit > 200 or offset < 0:
        raise HTTPException(status_code=422, detail="limit must be 1..200 and offset must be non-negative.")
    with connection() as conn:
        if project_id:
            _project_or_404(conn, project_id)
            rows = conn.execute(
                "SELECT id,project_id,title,source_url,publisher,retrieved_at,version_label,confidence,review_after,created_at FROM knowledge_items WHERE project_id=? OR project_id IS NULL ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?",
                (project_id, limit, offset),
            ).fetchall()
        else:
            rows = conn.execute(
                "SELECT id,project_id,title,source_url,publisher,retrieved_at,version_label,confidence,review_after,created_at FROM knowledge_items ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?",
                (limit, offset),
            ).fetchall()
        total = conn.execute(
            "SELECT COUNT(*) FROM knowledge_items WHERE project_id=? OR project_id IS NULL" if project_id else "SELECT COUNT(*) FROM knowledge_items",
            (project_id,) if project_id else (),
        ).fetchone()[0]
        return {"items": [row_dict(row) for row in rows], "total": total, "limit": limit, "offset": offset}


@app.get("/v1/projects/{project_id}/policy/versions")
def list_policy_versions(project_id: str, limit: int = 100, offset: int = 0,
                         _: str = Depends(require_owner)):
    if limit < 1 or limit > 200 or offset < 0:
        raise HTTPException(status_code=422, detail="limit must be 1..200 and offset must be non-negative.")
    with connection() as conn:
        _project_or_404(conn, project_id)
        rows = conn.execute(
            "SELECT version,changed_at FROM policy_versions WHERE project_id=? ORDER BY version DESC LIMIT ? OFFSET ?",
            (project_id, limit, offset),
        ).fetchall()
        total = conn.execute("SELECT COUNT(*) FROM policy_versions WHERE project_id=?", (project_id,)).fetchone()[0]
        return {"items": [row_dict(row) for row in rows], "total": total, "limit": limit, "offset": offset}


@app.post("/v1/projects/{project_id}/policy/versions/{version}/restore")
def restore_policy_version(project_id: str, version: int, _: str = Depends(require_owner)):
    with connection() as conn:
        _active_project_or_409(conn, project_id)
        snapshot = conn.execute(
            "SELECT rules_json FROM policy_versions WHERE project_id=? AND version=?",
            (project_id, version),
        ).fetchone()
        if snapshot is None:
            raise HTTPException(status_code=404, detail="Policy version not found.")
        current = conn.execute(
            "SELECT version FROM policies WHERE project_id=?", (project_id,)
        ).fetchone()
        new_version = int(current["version"]) + 1
        rules_json = snapshot["rules_json"]
        conn.execute(
            "UPDATE policies SET version=?,rules_json=? WHERE project_id=?",
            (new_version, rules_json, project_id),
        )
        conn.execute(
            "INSERT INTO policy_versions(project_id,version,rules_json) VALUES(?,?,?)",
            (project_id, new_version, rules_json),
        )
        write_audit(
            conn, project_id, "policy.restore", "allow",
            "Owner restored a previous policy snapshot as a new version.",
            {"restored_from": version, "new_version": new_version},
        )
        return {
            "project_id": project_id,
            "version": new_version,
            "restored_from": version,
            "rules": json.loads(rules_json),
        }


@app.post("/v1/integrations/github/webhook", status_code=status.HTTP_202_ACCEPTED)
async def github_webhook(request: Request):
    """Verify GitHub delivery and sync installation/repository metadata only."""
    content_length = request.headers.get("content-length")
    if content_length:
        try:
            if int(content_length) > 1_000_000:
                raise HTTPException(status_code=413, detail="Webhook payload exceeds 1 MB.")
        except ValueError:
            raise HTTPException(status_code=400, detail="Invalid Content-Length header.")
    body = await request.body()
    if len(body) > 1_000_000:
        raise HTTPException(status_code=413, detail="Webhook payload exceeds 1 MB.")
    if not verify_github_webhook(body, request.headers.get("X-Hub-Signature-256")):
        raise HTTPException(status_code=401, detail="Invalid GitHub webhook signature.")
    delivery_id = request.headers.get("X-GitHub-Delivery")
    event_name = request.headers.get("X-GitHub-Event")
    if not delivery_id or len(delivery_id) > 200 or not event_name or len(event_name) > 100:
        raise HTTPException(status_code=400, detail="GitHub delivery and event headers are required.")
    try:
        payload = json.loads(body or b"{}")
    except (json.JSONDecodeError, UnicodeDecodeError):
        raise HTTPException(status_code=400, detail="Webhook body must be valid JSON.")
    if not isinstance(payload, dict):
        raise HTTPException(status_code=400, detail="Webhook JSON must be an object.")
    action_name = payload.get("action")
    if action_name is not None and not isinstance(action_name, str):
        action_name = None

    processed = False
    with connection() as conn:
        inserted = conn.execute(
            "INSERT INTO github_webhook_deliveries(delivery_id,event_name,action_name) VALUES(?,?,?) "
            "ON CONFLICT(delivery_id) DO NOTHING",
            (delivery_id, event_name, action_name),
        ).rowcount
        if inserted == 0:
            return {"accepted": True, "duplicate": True, "processed": False}

        if event_name == "installation":
            installation = payload.get("installation")
            if not isinstance(installation, dict):
                raise HTTPException(status_code=400, detail="Malformed installation webhook payload.")
            account = installation.get("account")
            if not isinstance(account, dict):
                raise HTTPException(status_code=400, detail="Malformed installation account payload.")
            installation_id = installation.get("id")
            login = account.get("login")
            if installation_id is not None and isinstance(login, str) and login:
                iid = str(installation_id)
                account_type = str(account.get("type") or "")[:80]
                state = {
                    "deleted": "deleted",
                    "suspend": "suspended",
                    "unsuspend": "active",
                    "created": "active",
                    "new_permissions_accepted": "active",
                }.get(action_name)
                if state:
                    conn.execute(
                        """INSERT INTO github_installations
                        (installation_id,account_login,account_type,status)
                        VALUES(?,?,?,?)
                        ON CONFLICT(installation_id) DO UPDATE SET
                        account_login=excluded.account_login,
                        account_type=excluded.account_type,
                        status=excluded.status,
                        updated_at=strftime('%Y-%m-%dT%H:%M:%fZ','now')""",
                        (iid, login[:160], account_type, state),
                    )
                    if state == "deleted":
                        conn.execute("DELETE FROM github_repositories WHERE installation_id=?", (iid,))
                    processed = True

        elif event_name == "installation_repositories":
            installation = payload.get("installation")
            if not isinstance(installation, dict):
                raise HTTPException(status_code=400, detail="Malformed installation repositories payload.")
            added_repositories = payload.get("repositories_added") or []
            removed_repositories = payload.get("repositories_removed") or []
            if not isinstance(added_repositories, list) or not isinstance(removed_repositories, list):
                raise HTTPException(status_code=400, detail="Repository change lists must be arrays.")
            installation_id = installation.get("id")
            if installation_id is not None:
                iid = str(installation_id)
                known = conn.execute(
                    "SELECT installation_id FROM github_installations WHERE installation_id=? AND status='active'",
                    (iid,),
                ).fetchone()
                if known:
                    for repo_item in added_repositories:
                        full_name = repo_item.get("full_name") if isinstance(repo_item, dict) else None
                        if isinstance(full_name, str) and "/" in full_name and len(full_name) <= 255:
                            conn.execute(
                                """INSERT INTO github_repositories(installation_id,full_name,private)
                                VALUES(?,?,?) ON CONFLICT(installation_id,full_name)
                                DO UPDATE SET private=excluded.private""",
                                (iid, full_name, 1 if repo_item.get("private") else 0),
                            )
                    for repo_item in removed_repositories:
                        full_name = repo_item.get("full_name") if isinstance(repo_item, dict) else None
                        if isinstance(full_name, str):
                            conn.execute(
                                "DELETE FROM github_repositories WHERE installation_id=? AND full_name=?",
                                (iid, full_name),
                            )
                    conn.execute(
                        "UPDATE github_installations SET updated_at=strftime('%Y-%m-%dT%H:%M:%fZ','now') WHERE installation_id=?",
                        (iid,),
                    )
                    processed = True

    return {
        "accepted": True,
        "duplicate": False,
        "processed": processed,
        "message": "Verified GitHub installation metadata synced only; no token minted and no repository operation executed.",
    }


@app.get("/v1/integrations/github/installations/{installation_id}/repositories/{owner}/{repo}/contents/{file_path:path}")
def read_github_repository_file(installation_id: str, owner: str, repo: str,
                                file_path: str, _: str = Depends(require_owner)):
    """Read one UTF-8 repository file using a short-lived, read-only GitHub App token."""
    full_name = f"{owner}/{repo}"
    with connection() as conn:
        installation = conn.execute(
            "SELECT status FROM github_installations WHERE installation_id=?",
            (installation_id,),
        ).fetchone()
        if installation is None or installation["status"] != "active":
            raise HTTPException(status_code=404, detail="Active GitHub installation not found.")
        linked = conn.execute(
            "SELECT 1 FROM github_repositories WHERE installation_id=? AND full_name=?",
            (installation_id, full_name),
        ).fetchone()
        if linked is None:
            raise HTTPException(status_code=404, detail="Repository is not linked to this GitHub installation.")
    try:
        result = read_repository_file(installation_id, owner, repo, file_path)
    except ValueError as exc:
        raise HTTPException(status_code=422, detail=str(exc)) from exc
    except GitHubAppNotConfigured as exc:
        raise HTTPException(status_code=503, detail=str(exc)) from exc
    except GitHubAppFailure as exc:
        raise HTTPException(status_code=exc.status_code, detail=str(exc)) from exc
    return {
        "installation_id": installation_id,
        "repository": full_name,
        "path": file_path,
        "sha": result["sha"],
        "size": result["size"],
        "text": result["text"],
        "read_only": True,
        "executed": False,
    }


@app.get("/v1/integrations/github/webhook-deliveries")
def list_github_webhook_deliveries(_: str = Depends(require_owner)):
    with connection() as conn:
        rows = conn.execute(
            "SELECT delivery_id,event_name,action_name,received_at FROM github_webhook_deliveries ORDER BY received_at DESC LIMIT 100"
        ).fetchall()
        return {
            "items": [row_dict(row) for row in rows],
            "message": "Metadata only; webhook payloads are not retained.",
        }


@app.get("/v1/integrations/github/installations")
def list_github_installations(_: str = Depends(require_owner)):
    with connection() as conn:
        rows = conn.execute(
            "SELECT installation_id,account_login,account_type,status,updated_at FROM github_installations ORDER BY updated_at DESC"
        ).fetchall()
        return {"items": [row_dict(row) for row in rows]}


@app.get("/v1/integrations/github/repositories")
def list_github_repositories(installation_id: str | None = None,
                             _: str = Depends(require_owner)):
    with connection() as conn:
        if installation_id:
            rows = conn.execute(
                """SELECT r.installation_id,r.full_name,r.private
                FROM github_repositories r JOIN github_installations i
                ON i.installation_id=r.installation_id
                WHERE r.installation_id=? AND i.status='active'
                ORDER BY r.full_name""",
                (installation_id,),
            ).fetchall()
        else:
            rows = conn.execute(
                """SELECT r.installation_id,r.full_name,r.private
                FROM github_repositories r JOIN github_installations i
                ON i.installation_id=r.installation_id
                WHERE i.status='active' ORDER BY r.full_name"""
            ).fetchall()
        items = [row_dict(row) for row in rows]
        for item in items:
            item["private"] = bool(item["private"])
        return {"items": items}
