-- Part 02, section 12.4. One row with the ID of this installation. Each bucket holds the same ID in its
-- marker, so the service never takes a wrong bucket for its own. No content and nothing about a user.
CREATE TABLE ops.installation (
  only_one   BOOLEAN PRIMARY KEY DEFAULT true,
  id         UUID NOT NULL DEFAULT gen_random_uuid(),
  marked_at  TIMESTAMPTZ,                         -- when both buckets had their marker (12.4)
  made_for   TEXT,                                -- set by after-restore.sql: server and database of this ID
  CONSTRAINT installation_only_one_ck CHECK (only_one)
);
INSERT INTO ops.installation DEFAULT VALUES;

-- The ID changes only after a restore, and then the superuser does it.
GRANT SELECT (id, marked_at), UPDATE (marked_at) ON ops.installation TO docvault_worker;
