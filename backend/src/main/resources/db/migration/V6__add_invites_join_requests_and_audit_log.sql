ALTER TABLE projects
    ADD COLUMN join_code VARCHAR(32);

UPDATE projects
SET join_code = UPPER(SUBSTRING(REPLACE(gen_random_uuid()::text, '-', ''), 1, 16))
WHERE join_code IS NULL;

ALTER TABLE projects
    ALTER COLUMN join_code SET NOT NULL;

ALTER TABLE projects
    ADD COLUMN join_code_updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    ADD CONSTRAINT uq_projects_join_code UNIQUE (join_code);

CREATE TABLE project_invites (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    invited_email VARCHAR(255) NOT NULL,
    role VARCHAR(20) NOT NULL,
    token_hash VARCHAR(64) NOT NULL,
    invited_by UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    expires_at TIMESTAMPTZ NOT NULL,
    responded_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_project_invites_token_hash UNIQUE (token_hash),
    CONSTRAINT chk_project_invites_role CHECK (role IN ('ADMIN', 'DEVELOPER', 'FREELANCER', 'VIEWER')),
    CONSTRAINT chk_project_invites_status CHECK (status IN ('PENDING', 'ACCEPTED', 'DECLINED', 'REVOKED'))
);

CREATE INDEX idx_project_invites_project_id ON project_invites(project_id);
CREATE INDEX idx_project_invites_email ON project_invites(invited_email);

CREATE TABLE project_join_requests (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    assigned_role VARCHAR(20),
    reviewed_by UUID REFERENCES users(id) ON DELETE SET NULL,
    reviewed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_project_join_requests_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'CLOSED')),
    CONSTRAINT chk_project_join_requests_role CHECK (assigned_role IS NULL OR assigned_role IN ('ADMIN', 'DEVELOPER', 'FREELANCER', 'VIEWER'))
);

CREATE UNIQUE INDEX uq_project_join_requests_pending
    ON project_join_requests(project_id, user_id)
    WHERE status = 'PENDING';

CREATE INDEX idx_project_join_requests_project_id ON project_join_requests(project_id);

CREATE TABLE project_audit_logs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id UUID NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    actor_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    actor_email VARCHAR(255) NOT NULL,
    action VARCHAR(40) NOT NULL,
    target_type VARCHAR(40) NOT NULL,
    target_id VARCHAR(64),
    target_label VARCHAR(255),
    details VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_project_audit_logs_project_created
    ON project_audit_logs(project_id, created_at DESC);
