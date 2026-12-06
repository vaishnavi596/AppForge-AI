"""Small SQLite persistence layer for the first backend milestone."""
from __future__ import annotations

import json
import os
import sqlite3
from contextlib import contextmanager
from pathlib import Path
from typing import Iterator

DEFAULT_DB = "appforge.db"


def db_path() -> str:
    return os.environ.get("APPFORGE_DB_PATH", DEFAULT_DB)


@contextmanager
def connection() -> Iterator[sqlite3.Connection]:
    path = db_path()
    if path != ":memory:":
        Path(path).parent.mkdir(parents=True, exist_ok=True)
    conn = sqlite3.connect(path, timeout=10)
    conn.row_factory = sqlite3.Row
    try:
        conn.execute("PRAGMA foreign_keys = ON")
        yield conn
        conn.commit()
    finally:
        conn.close()


def initialize() -> None:
    with connection() as conn:
        conn.executescript("""
        CREATE TABLE IF NOT EXISTS projects (
            id TEXT PRIMARY KEY,
            name TEXT NOT NULL,
            description TEXT NOT NULL DEFAULT '',
            repository_url TEXT,
            archived_at TEXT,
            created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now')),
            updated_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now'))
        );
        CREATE TABLE IF NOT EXISTS policies (
            project_id TEXT PRIMARY KEY REFERENCES projects(id) ON DELETE CASCADE,
            version INTEGER NOT NULL DEFAULT 1,
            rules_json TEXT NOT NULL
        );
        CREATE TABLE IF NOT EXISTS policy_versions (
            project_id TEXT NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
            version INTEGER NOT NULL,
            rules_json TEXT NOT NULL,
            changed_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now')),
            PRIMARY KEY(project_id, version)
        );
        CREATE TABLE IF NOT EXISTS audit_events (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            project_id TEXT REFERENCES projects(id) ON DELETE SET NULL,
            actor TEXT NOT NULL,
            action TEXT NOT NULL,
            decision TEXT NOT NULL,
            reason TEXT NOT NULL,
            details_json TEXT NOT NULL DEFAULT '{}',
            created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now'))
        );
        CREATE TABLE IF NOT EXISTS approvals (
            id TEXT PRIMARY KEY,
            project_id TEXT NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
            action TEXT NOT NULL,
            summary TEXT NOT NULL,
            status TEXT NOT NULL DEFAULT 'pending',
            created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now'))
        );
        CREATE TABLE IF NOT EXISTS jobs (
            id TEXT PRIMARY KEY,
            project_id TEXT NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
            request_text TEXT NOT NULL,
            status TEXT NOT NULL DEFAULT 'awaiting_provider',
            created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now'))
        );
        CREATE TABLE IF NOT EXISTS task_plans (
            job_id TEXT PRIMARY KEY REFERENCES jobs(id) ON DELETE CASCADE,
            provider TEXT NOT NULL,
            model TEXT NOT NULL,
            plan_json TEXT NOT NULL,
            created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now'))
        );
        CREATE TABLE IF NOT EXISTS ai_plan_usage (
            project_id TEXT NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
            usage_date TEXT NOT NULL,
            plan_count INTEGER NOT NULL CHECK(plan_count >= 0),
            PRIMARY KEY(project_id, usage_date)
        );
        CREATE TABLE IF NOT EXISTS github_installations (
            installation_id TEXT PRIMARY KEY,
            account_login TEXT NOT NULL,
            account_type TEXT NOT NULL DEFAULT '',
            status TEXT NOT NULL DEFAULT 'active',
            updated_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now'))
        );
        CREATE TABLE IF NOT EXISTS github_repositories (
            installation_id TEXT NOT NULL REFERENCES github_installations(installation_id) ON DELETE CASCADE,
            full_name TEXT NOT NULL,
            private INTEGER NOT NULL DEFAULT 0,
            PRIMARY KEY(installation_id, full_name)
        );
        CREATE TABLE IF NOT EXISTS github_webhook_deliveries (
            delivery_id TEXT PRIMARY KEY,
            event_name TEXT NOT NULL,
            action_name TEXT,
            received_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now'))
        );
        CREATE TABLE IF NOT EXISTS knowledge_items (
            id TEXT PRIMARY KEY,
            project_id TEXT REFERENCES projects(id) ON DELETE CASCADE,
            title TEXT NOT NULL,
            source_url TEXT NOT NULL,
            publisher TEXT NOT NULL,
            retrieved_at TEXT NOT NULL,
            version_label TEXT NOT NULL DEFAULT '',
            confidence REAL NOT NULL,
            review_after TEXT,
            content TEXT NOT NULL,
            created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now'))
        );
        """)
        # Idempotent forward migration for databases created by older app versions.
        project_columns = {row["name"] for row in conn.execute("PRAGMA table_info(projects)")}
        if "archived_at" not in project_columns:
            conn.execute("ALTER TABLE projects ADD COLUMN archived_at TEXT")
        if "updated_at" not in project_columns:
            conn.execute("ALTER TABLE projects ADD COLUMN updated_at TEXT")
            conn.execute("UPDATE projects SET updated_at=created_at WHERE updated_at IS NULL")

        # Indexes for owner-facing list/filter queries; safe for existing databases.
        conn.executescript("""
        CREATE INDEX IF NOT EXISTS idx_projects_active_updated
            ON projects(archived_at, updated_at DESC, id DESC);
        CREATE INDEX IF NOT EXISTS idx_audit_project_action_decision_id
            ON audit_events(project_id, action, decision, id DESC);
        CREATE INDEX IF NOT EXISTS idx_approvals_project_status_created
            ON approvals(project_id, status, created_at DESC, id DESC);
        CREATE INDEX IF NOT EXISTS idx_jobs_project_status_created
            ON jobs(project_id, status, created_at DESC, id DESC);
        CREATE INDEX IF NOT EXISTS idx_knowledge_project_created
            ON knowledge_items(project_id, created_at DESC, id DESC);
        CREATE INDEX IF NOT EXISTS idx_policy_versions_project_version
            ON policy_versions(project_id, version DESC);
        CREATE INDEX IF NOT EXISTS idx_ai_plan_usage_date
            ON ai_plan_usage(usage_date, project_id);
        """)


def row_dict(row: sqlite3.Row) -> dict:
    return dict(row)


def default_policy() -> dict:
    return {
        "repository.read": "allow",
        "ai.plan": "allow",
        "research.run": "allow",
        "build.run": "allow",
        "test.run": "allow",
        "repository.write": "require_approval",
        "server.command": "require_approval",
        "production.deploy": "require_approval",
        "data.delete": "require_approval",
        "secrets.rotate": "require_approval",
    }


def _redact(value):
    """Redact sensitive values recursively, including common camelCase variants."""
    sensitive_fragments = (
        "token", "password", "passwd", "secret", "private", "authorization",
        "credential", "apikey", "clientkey", "accesskey", "refreshkey",
        "cookie", "sessionid",
    )
    if isinstance(value, dict):
        safe = {}
        for key, item in value.items():
            normalized = "".join(char.lower() for char in str(key) if char.isalnum())
            safe[str(key)] = (
                "[REDACTED]"
                if any(fragment in normalized for fragment in sensitive_fragments)
                else _redact(item)
            )
        return safe
    if isinstance(value, (list, tuple)):
        return [_redact(item) for item in value]
    if isinstance(value, str) and len(value) > 2000:
        return value[:2000] + "…[TRUNCATED]"
    return value


def write_audit(conn: sqlite3.Connection, project_id: str | None, action: str,
                decision: str, reason: str, details: dict | None = None) -> None:
    conn.execute(
        "INSERT INTO audit_events(project_id,actor,action,decision,reason,details_json) VALUES(?,?,?,?,?,?)",
        (project_id, "owner", action, decision, reason, json.dumps(_redact(details or {}), ensure_ascii=False)),
    )
