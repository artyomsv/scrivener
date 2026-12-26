-- The values of a document (docs/spec/02, section 6.11). Fields, amounts, places and states are
-- only in the locked content. Each change adds a row, and no row ever changes.
CREATE TABLE vault.value_set (
  id              UUID NOT NULL,
  vault_id        UUID NOT NULL,
  document_id     UUID NOT NULL,
  version         INT  NOT NULL,
  locked_content  BYTEA NOT NULL,
  format_version  INT GENERATED ALWAYS AS (get_byte(locked_content, 0)) STORED,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT value_set_pk          PRIMARY KEY (vault_id, id),
  CONSTRAINT value_set_document_fk FOREIGN KEY (vault_id, document_id) REFERENCES vault.document (vault_id, id) ON DELETE CASCADE,
  CONSTRAINT value_set_version_uq  UNIQUE (vault_id, document_id, version),
  CONSTRAINT value_set_numbers_ck  CHECK (version >= 1 AND format_version >= 1)
);

-- Only the app has rights here, and it has no right to change a row.
GRANT SELECT, INSERT, UPDATE, DELETE ON vault.value_set TO docvault_app;

ALTER TABLE vault.value_set ENABLE ROW LEVEL SECURITY;
ALTER TABLE vault.value_set FORCE ROW LEVEL SECURITY;
CREATE POLICY user_rows ON vault.value_set FOR ALL TO docvault_app
  USING (vault.may_access(vault_id)) WITH CHECK (vault.may_access(vault_id));
