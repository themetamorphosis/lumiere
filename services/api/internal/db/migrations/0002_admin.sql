-- Roles, suspension, and an audit trail for the admin panel.

ALTER TABLE "User" ADD COLUMN IF NOT EXISTS role VARCHAR NOT NULL DEFAULT 'user';
ALTER TABLE "User" ADD COLUMN IF NOT EXISTS "disabledAt" TIMESTAMPTZ;
ALTER TABLE "User" ADD COLUMN IF NOT EXISTS "lastLoginAt" TIMESTAMPTZ;

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'user_role_check') THEN
        ALTER TABLE "User" ADD CONSTRAINT user_role_check CHECK (role IN ('user', 'admin'));
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS ix_user_role ON "User" (role);
CREATE INDEX IF NOT EXISTS ix_user_createdat ON "User" ("createdAt" DESC);

CREATE TABLE IF NOT EXISTS "AdminAuditLog" (
    id              VARCHAR PRIMARY KEY,
    -- SET NULL so deleting an admin keeps the record of what they did.
    "actorId"       VARCHAR REFERENCES "User"(id) ON DELETE SET NULL,
    "actorEmail"    VARCHAR NOT NULL,
    action          VARCHAR NOT NULL,
    "targetType"    VARCHAR NOT NULL,
    "targetId"      VARCHAR,
    details         JSONB NOT NULL DEFAULT '{}'::jsonb,
    "createdAt"     TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS ix_adminauditlog_createdat ON "AdminAuditLog" ("createdAt" DESC);
CREATE INDEX IF NOT EXISTS ix_adminauditlog_target ON "AdminAuditLog" ("targetType", "targetId");
