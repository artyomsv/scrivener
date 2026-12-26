-- Part 02, sections 6.11 and 7.1. One row for each vault with a saved index. The list of the index
-- files is only in locked_content.
CREATE TABLE vault.index_snapshot (
  vault_id        UUID PRIMARY KEY REFERENCES vault.vault (id) ON DELETE CASCADE,
  version         INT    NOT NULL DEFAULT 1,
  padded_bytes    BIGINT NOT NULL,                -- sum of all index files
  locked_content  BYTEA  NOT NULL,
  format_version  INT GENERATED ALWAYS AS (get_byte(locked_content, 0)) STORED,
  saved_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT index_snapshot_numbers_ck CHECK (version >= 1 AND padded_bytes >= 0 AND format_version >= 1)
);

-- Only the app has rights here, and no row moves to another vault.
GRANT SELECT, INSERT, DELETE ON vault.index_snapshot TO docvault_app;
GRANT UPDATE (version, padded_bytes, locked_content, saved_at) ON vault.index_snapshot TO docvault_app;

ALTER TABLE vault.index_snapshot ENABLE ROW LEVEL SECURITY;
ALTER TABLE vault.index_snapshot FORCE ROW LEVEL SECURITY;
CREATE POLICY user_rows ON vault.index_snapshot FOR ALL TO docvault_app
  USING (vault.may_access(vault_id)) WITH CHECK (vault.may_access(vault_id));
