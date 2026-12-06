"""AppForge AI API: first secure project/policy/approval foundation.

No AI provider, GitHub write, shell, SSH, deployment or code execution endpoint
is exposed in this milestone. Those tools must be added behind isolated workers.
"""
from __future__ import annotations

import json
import os
import uuid
from contextlib import asynccontextmanager
from typing import Any

from fastapi import Depends, FastAPI, HTTPException, status
from pydantic import BaseModel, Field, HttpUrl

from .policy import evaluate, validate_rules
from .security import require_owner
from .store import connection, default_policy, initialize, row_dict, write_audit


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


class ProjectCreate(BaseModel):
    name: str = Field(min_length=1, max_length=120)
    description: str = Field(default="", max_length=2000)
    repository_url: HttpUrl | None = None


class PolicyUpdate(BaseModel):
    rules: dict[str, str]


class ActionRequest(BaseModel):
    action: str = Field(min_length=1, max_length=120)
    summary: str = Field(min_length=1, max_length=1000)
    details: dict[str, Any] = Field(default_factory=dict)


class ApprovalDecision(BaseModel):
    decision: str = Field(pattern="^(approve|deny)$")


@app.get("/health")
def health():
    return {"status": "ok", "service": "appforge-api", "version": app.version}


@app.get("/v1/projects")
def list_projects(_: str = Depends(require_owner)):
    with connection() as conn:
        rows = conn.execute("SELECT * FROM projects ORDER BY created_at DESC").fetchall()
        return {"items": [row_dict(row) for row in rows]}


@app.post("/v1/projects", status_code=status.HTTP_201_CREATED)
def create_project(payload: ProjectCreate, _: str = Depends(require_owner)):
    project_id = str(uuid.uuid4())
    with connection() as conn:
        conn.execute(
            "INSERT INTO projects(id,name,description,repository_url) VALUES(?,?,?,?)",
            (project_id, payload.name.strip(), payload.description,
             str(payload.repository_url) if payload.repository_url else None),
        )
        conn.execute(
            "INSERT INTO policies(project_id,version,rules_json) VALUES(?,?,?)",
            (project_id, 1, json.dumps(default_policy())),
        )
        write_audit(conn, project_id, "project.create", "allow", "Owner created project.")
        row = conn.execute("SELECT * FROM projects WHERE id=?", (project_id,)).fetchone()
        return row_dict(row)


def _project_or_404(conn, project_id: str):
    row = conn.execute("SELECT * FROM projects WHERE id=?", (project_id,)).fetchone()
    if row is None:
        raise HTTPException(status_code=404, detail="Project not found.")
    return row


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
        _project_or_404(conn, project_id)
        current = conn.execute("SELECT version FROM policies WHERE project_id=?", (project_id,)).fetchone()
        version = int(current["version"]) + 1
        conn.execute(
            "UPDATE policies SET version=?,rules_json=? WHERE project_id=?",
            (version, json.dumps(rules), project_id),
        )
        write_audit(conn, project_id, "policy.update", "allow", "Owner updated project policy.", {"version": version})
        return {"project_id": project_id, "version": version, "rules": rules}


@app.post("/v1/projects/{project_id}/actions")
def request_action(project_id: str, payload: ActionRequest, _: str = Depends(require_owner)):
    with connection() as conn:
        _project_or_404(conn, project_id)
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
def list_audit(project_id: str, limit: int = 100, _: str = Depends(require_owner)):
    if limit < 1 or limit > 500:
        raise HTTPException(status_code=422, detail="limit must be between 1 and 500.")
    with connection() as conn:
        _project_or_404(conn, project_id)
        rows = conn.execute(
            "SELECT * FROM audit_events WHERE project_id=? ORDER BY id DESC LIMIT ?",
            (project_id, limit),
        ).fetchall()
        result = [row_dict(row) for row in rows]
        for item in result:
            item["details"] = json.loads(item.pop("details_json"))
        return {"items": result}


@app.get("/v1/projects/{project_id}/approvals")
def list_approvals(project_id: str, _: str = Depends(require_owner)):
    with connection() as conn:
        _project_or_404(conn, project_id)
        rows = conn.execute(
            "SELECT * FROM approvals WHERE project_id=? ORDER BY created_at DESC",
            (project_id,),
        ).fetchall()
        return {"items": [row_dict(row) for row in rows]}


@app.post("/v1/projects/{project_id}/approvals/{approval_id}/decision")
def decide_approval(project_id: str, approval_id: str, payload: ApprovalDecision,
                    _: str = Depends(require_owner)):
    with connection() as conn:
        _project_or_404(conn, project_id)
        row = conn.execute(
            "SELECT * FROM approvals WHERE id=? AND project_id=?",
            (approval_id, project_id),
        ).fetchone()
        if row is None:
            raise HTTPException(status_code=404, detail="Approval request not found.")
        if row["status"] != "pending":
            raise HTTPException(status_code=409, detail="Approval request is no longer pending.")
        new_status = "approved" if payload.decision == "approve" else "rejected"
        conn.execute("UPDATE approvals SET status=? WHERE id=?", (new_status, approval_id))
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
