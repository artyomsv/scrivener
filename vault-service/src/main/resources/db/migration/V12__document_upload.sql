-- Part 02, sections 6.7 and 7.1. The name, the type and the reading state are only in locked_content.
CREATE TABLE vault.upload (
  id              UUID NOT NULL,
  vault_id        UUID NOT NULL REFERENCES vault.vault (id) ON DELETE CASCADE,
  version         INT  NOT NULL DEFAULT 1,
  locked_content  BYTEA NOT NULL,
  format_version  INT GENERATED ALWAYS AS (get_byte(locked_content, 0)) STORED,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT upload_pk         PRIMARY KEY (vault_id, id),
  CONSTRAINT upload_version_ck CHECK (version >= 1),
  CONSTRAINT upload_format_ck  CHECK (format_version >= 1)
);

-- The key of the parent has the vault, so a document never names an upload of another vault. The
-- policies cannot do this, because the check of a foreign key bypasses them.
CREATE TABLE vault.document (
  id              UUID NOT NULL,
  vault_id        UUID NOT NULL,
  upload_id       UUID NOT NULL,
  version         INT  NOT NULL DEFAULT 1,
  locked_content  BYTEA NOT NULL,
  format_version  INT GENERATED ALWAYS AS (get_byte(locked_content, 0)) STORED,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT document_pk         PRIMARY KEY (vault_id, id),
  CONSTRAINT document_upload_fk  FOREIGN KEY (vault_id, upload_id) REFERENCES vault.upload (vault_id, id) ON DELETE CASCADE,
  CONSTRAINT document_version_ck CHECK (version >= 1),
  CONSTRAINT document_format_ck  CHECK (format_version >= 1)
);
CREATE INDEX document_upload_ix ON vault.document (vault_id, upload_id);

-- Only the app has rights here. The worker has none, because it works with no upload or document.
GRANT SELECT, INSERT, DELETE ON vault.upload, vault.document TO docvault_app;
-- No row moves to another vault or upload.
GRANT UPDATE (version, locked_content, updated_at) ON vault.upload, vault.document TO docvault_app;

ALTER TABLE vault.upload ENABLE ROW LEVEL SECURITY;
ALTER TABLE vault.upload FORCE ROW LEVEL SECURITY;
CREATE POLICY user_rows ON vault.upload FOR ALL TO docvault_app
  USING (vault.may_access(vault_id)) WITH CHECK (vault.may_access(vault_id));

ALTER TABLE vault.document ENABLE ROW LEVEL SECURITY;
ALTER TABLE vault.document FORCE ROW LEVEL SECURITY;
CREATE POLICY user_rows ON vault.document FOR ALL TO docvault_app
  USING (vault.may_access(vault_id)) WITH CHECK (vault.may_access(vault_id));
GRANT SELECT (locked_content) ON vault.document TO docvault_worker;
