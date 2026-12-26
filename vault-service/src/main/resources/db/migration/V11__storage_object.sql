-- Part 02, sections 6.6 and 7. One row for each object with content of a vault in S3. The row comes
-- before the object and goes after it.
CREATE TABLE vault.stored_object (
  id              UUID PRIMARY KEY,
  vault_id        UUID NOT NULL REFERENCES vault.vault (id),   -- no cascade: the S3 object must go first
  object_name     UUID NOT NULL,                  -- name in S3, never the same as id
  owner_type      TEXT NOT NULL,
  owner_id        UUID NOT NULL,
  kind            TEXT NOT NULL,
  padded_bytes    BIGINT NOT NULL,
  format_version  INT  NOT NULL DEFAULT 1,        -- same number as the first byte of the S3 object
  state           TEXT NOT NULL DEFAULT 'WRITING',
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  stored_at       TIMESTAMPTZ,
  delete_after    TIMESTAMPTZ,
  CONSTRAINT stored_object_name_uq   UNIQUE (object_name),
  CONSTRAINT stored_object_names_ck  CHECK (object_name <> id),
  CONSTRAINT stored_object_owner_ck  CHECK (owner_type IN ('upload', 'page_set', 'index_snapshot', 'job')),
  CONSTRAINT stored_object_kind_ck   CHECK (
    (kind = 'UPLOAD_FILE' AND owner_type = 'upload')
    OR (kind IN ('PAGE_TEXT', 'PAGE_IMAGE') AND owner_type = 'page_set')
    OR (kind = 'INDEX_FILE' AND owner_type = 'index_snapshot')
    OR (kind IN ('RESULT', 'RESULT_PART') AND owner_type = 'job')),
  CONSTRAINT stored_object_state_ck  CHECK (state IN ('WRITING', 'STORED', 'DELETE_PENDING')),
  CONSTRAINT stored_object_size_ck   CHECK (padded_bytes > 0),
  CONSTRAINT stored_object_stored_ck CHECK (state <> 'STORED' OR stored_at IS NOT NULL),
  CONSTRAINT stored_object_delete_ck CHECK ((state = 'DELETE_PENDING') = (delete_after IS NOT NULL))
);
CREATE INDEX stored_object_owner_ix   ON vault.stored_object (vault_id, owner_type, owner_id);
CREATE INDEX stored_object_delete_ix  ON vault.stored_object (delete_after) WHERE state = 'DELETE_PENDING';
CREATE INDEX stored_object_writing_ix ON vault.stored_object (created_at) WHERE state = 'WRITING';

GRANT SELECT, INSERT, DELETE ON vault.stored_object TO docvault_app;
-- No row moves to another vault or owner. A new name and format come only with a new encryption.
GRANT UPDATE (object_name, format_version, state, stored_at, delete_after)
   ON vault.stored_object TO docvault_app;
-- The worker stores the outputs of a job and deletes objects, also while the vault is closed. The
-- table has no locked column.
GRANT SELECT, INSERT, DELETE ON vault.stored_object TO docvault_worker;
GRANT UPDATE (state, stored_at, delete_after, padded_bytes) ON vault.stored_object TO docvault_worker;

ALTER TABLE vault.stored_object ENABLE ROW LEVEL SECURITY;
ALTER TABLE vault.stored_object FORCE ROW LEVEL SECURITY;
CREATE POLICY user_rows ON vault.stored_object FOR ALL TO docvault_app
  USING (vault.may_access(vault_id)) WITH CHECK (vault.may_access(vault_id));
CREATE POLICY worker_rows ON vault.stored_object FOR ALL TO docvault_worker
  USING (true) WITH CHECK (true);

-- Part 11, section 11.6. An older version cannot delete a vault that has files.
CREATE OR REPLACE FUNCTION ops.oldest_app_schema() RETURNS integer LANGUAGE sql STABLE
  RETURN 11;
