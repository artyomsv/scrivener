-- Part 02, sections 6.2, 6.3 and 7.1. Each locked and sealed value is closed before it comes here.
CREATE TABLE vault.unlock_method (
  id                UUID PRIMARY KEY,
  vault_id          UUID NOT NULL REFERENCES vault.vault (id) ON DELETE CASCADE,
  kind              TEXT NOT NULL,
  state             TEXT NOT NULL DEFAULT 'UNTESTED',
  public_key        BYTEA,                        -- X25519, 32 bytes
  sealed_vault_key  BYTEA,
  epoch             INT,
  locked_content    BYTEA,                        -- label, key number of a recovery key
  created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
  tested_at         TIMESTAMPTZ,
  last_used_at      TIMESTAMPTZ,
  CONSTRAINT unlock_method_vault_uq      UNIQUE (vault_id, id),
  CONSTRAINT unlock_method_kind_ck       CHECK (kind IN ('VAULT_CODE', 'RECOVERY_KEY')),
  CONSTRAINT unlock_method_state_ck      CHECK (state IN ('UNTESTED', 'ENROLLED', 'ACTIVE')),
  CONSTRAINT unlock_method_sealed_ck     CHECK (
    (state = 'UNTESTED' AND num_nonnulls(public_key, sealed_vault_key, epoch) = 0)
    OR (state <> 'UNTESTED' AND num_nulls(public_key, sealed_vault_key, epoch) = 0)),
  CONSTRAINT unlock_method_sizes_ck      CHECK (octet_length(public_key) = 32),
  CONSTRAINT unlock_method_tested_ck     CHECK ((state = 'ACTIVE') = (tested_at IS NOT NULL))
);
-- L09: for each kind at most one working method, and at most one that is being made
CREATE UNIQUE INDEX unlock_method_one_active_uq
  ON vault.unlock_method (vault_id, kind) WHERE state = 'ACTIVE';
CREATE UNIQUE INDEX unlock_method_one_new_uq
  ON vault.unlock_method (vault_id, kind) WHERE state <> 'ACTIVE';

CREATE TABLE vault.data_key (
  id              UUID PRIMARY KEY,
  vault_id        UUID NOT NULL REFERENCES vault.vault (id) ON DELETE CASCADE,
  record_type     TEXT NOT NULL,
  record_id       UUID NOT NULL,
  part            TEXT NOT NULL,
  version         INT  NOT NULL,
  epoch           INT  NOT NULL,
  locked_key      BYTEA NOT NULL,
  format_version  INT GENERATED ALWAYS AS (get_byte(locked_key, 0)) STORED,
  CONSTRAINT data_key_record_uq  UNIQUE (vault_id, record_type, record_id, part, version),
  CONSTRAINT data_key_type_ck    CHECK (record_type IN ('vault', 'unlock_method', 'stored_object', 'upload',
    'page_set', 'document', 'value_set', 'split_plan', 'index_snapshot', 'job', 'agent_run', 'proposal',
    'open_question', 'period', 'filing', 'frozen_filing')),
  CONSTRAINT data_key_part_ck    CHECK (part IN ('content', 'values')),
  CONSTRAINT data_key_version_ck CHECK (version >= 1),
  CONSTRAINT data_key_format_ck  CHECK (format_version >= 1)
);
CREATE INDEX data_key_epoch_ix ON vault.data_key (vault_id, epoch);

CREATE TABLE vault.old_vault_key (
  vault_id    UUID NOT NULL REFERENCES vault.vault (id) ON DELETE CASCADE,
  old_epoch   INT  NOT NULL,
  new_epoch   INT  NOT NULL,
  locked_key  BYTEA NOT NULL,                     -- old vault key, locked under the new one
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT old_vault_key_pk       PRIMARY KEY (vault_id, old_epoch),
  CONSTRAINT old_vault_key_epoch_ck CHECK (old_epoch >= 1 AND new_epoch = old_epoch + 1)
);

CREATE TABLE vault.key_change (
  vault_id     UUID NOT NULL REFERENCES vault.vault (id) ON DELETE CASCADE,
  new_epoch    INT  NOT NULL,
  kind         TEXT NOT NULL,
  state        TEXT NOT NULL DEFAULT 'KEY_CHANGED',
  done_rows    BIGINT NOT NULL DEFAULT 0,
  total_rows   BIGINT NOT NULL,
  cursor_key   UUID,                              -- only REENCRYPT: last finished data_key.id
  started_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
  finished_at  TIMESTAMPTZ,
  CONSTRAINT key_change_pk        PRIMARY KEY (vault_id, new_epoch),
  CONSTRAINT key_change_kind_ck   CHECK (kind IN ('RELOCK', 'REENCRYPT')),
  CONSTRAINT key_change_state_ck  CHECK (state IN ('KEY_CHANGED', 'RELOCKING', 'REENCRYPTING', 'DONE')),
  CONSTRAINT key_change_only_ck   CHECK (state <> 'REENCRYPTING' OR kind = 'REENCRYPT'),
  CONSTRAINT key_change_rows_ck   CHECK (done_rows >= 0 AND total_rows >= 0),
  CONSTRAINT key_change_done_ck   CHECK ((state = 'DONE') = (finished_at IS NOT NULL))
);
-- a second key change must wait: 409 key_change_running
CREATE UNIQUE INDEX key_change_one_running_uq ON vault.key_change (vault_id) WHERE state <> 'DONE';

-- "The database refuses a write with an old epoch". The lock makes a writer and the first
-- transaction of a key change wait for each other.
CREATE FUNCTION vault.refuse_old_epoch() RETURNS trigger
LANGUAGE plpgsql SECURITY INVOKER SET search_path = pg_catalog
AS $$
DECLARE
  vault_epoch integer;
BEGIN
  IF NEW.epoch IS NULL THEN
    RETURN NEW;
  END IF;
  SELECT v.epoch INTO vault_epoch FROM vault.vault v WHERE v.id = NEW.vault_id FOR SHARE;
  -- This runs before the policy of the table and gives the same answer as the policy.
  IF vault_epoch IS NULL THEN
    RAISE EXCEPTION 'no vault of this user' USING ERRCODE = '42501';
  END IF;
  IF NEW.epoch <> vault_epoch THEN
    RAISE EXCEPTION 'old epoch' USING ERRCODE = 'DV001';
  END IF;
  RETURN NEW;
END
$$;
-- A trigger needs no right to run its function.
REVOKE ALL ON FUNCTION vault.refuse_old_epoch() FROM PUBLIC;

CREATE TRIGGER data_key_epoch_tr BEFORE INSERT OR UPDATE OF epoch ON vault.data_key
  FOR EACH ROW EXECUTE FUNCTION vault.refuse_old_epoch();
CREATE TRIGGER unlock_method_epoch_tr BEFORE INSERT OR UPDATE OF epoch ON vault.unlock_method
  FOR EACH ROW EXECUTE FUNCTION vault.refuse_old_epoch();

-- Only the app has rights here. The worker has none, because it never works with a key.
GRANT SELECT, INSERT, UPDATE, DELETE ON vault.unlock_method, vault.data_key TO docvault_app;
-- Nobody changes an old key.
GRANT SELECT, INSERT, DELETE ON vault.old_vault_key TO docvault_app;
-- A key change goes only with its vault.
GRANT SELECT, INSERT, UPDATE ON vault.key_change TO docvault_app;

ALTER TABLE vault.unlock_method ENABLE ROW LEVEL SECURITY;
ALTER TABLE vault.unlock_method FORCE ROW LEVEL SECURITY;
CREATE POLICY user_rows ON vault.unlock_method FOR ALL TO docvault_app
  USING (vault.may_access(vault_id)) WITH CHECK (vault.may_access(vault_id));

ALTER TABLE vault.data_key ENABLE ROW LEVEL SECURITY;
ALTER TABLE vault.data_key FORCE ROW LEVEL SECURITY;
CREATE POLICY user_rows ON vault.data_key FOR ALL TO docvault_app
  USING (vault.may_access(vault_id)) WITH CHECK (vault.may_access(vault_id));

ALTER TABLE vault.old_vault_key ENABLE ROW LEVEL SECURITY;
ALTER TABLE vault.old_vault_key FORCE ROW LEVEL SECURITY;
CREATE POLICY user_rows ON vault.old_vault_key FOR ALL TO docvault_app
  USING (vault.may_access(vault_id)) WITH CHECK (vault.may_access(vault_id));

ALTER TABLE vault.key_change ENABLE ROW LEVEL SECURITY;
ALTER TABLE vault.key_change FORCE ROW LEVEL SECURITY;
CREATE POLICY user_rows ON vault.key_change FOR ALL TO docvault_app
  USING (vault.may_access(vault_id)) WITH CHECK (vault.may_access(vault_id));
