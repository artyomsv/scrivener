-- Part 02, sections 6.4 and 7. Both tables are UNLOGGED: a crash of the database empties them, and
-- the backup holds their definitions without a row.
CREATE UNLOGGED TABLE session.vault_session (
  lookup_id         BYTEA PRIMARY KEY,            -- HKDF of the session secret, 32 bytes
  id                UUID NOT NULL,                -- public ID for the session list
  sub               TEXT NOT NULL,
  sid               TEXT NOT NULL,
  vault_id          UUID NOT NULL REFERENCES vault.vault (id) ON DELETE CASCADE,
  epoch             INT  NOT NULL,
  device_type       TEXT NOT NULL,
  locked_vault_key  BYTEA NOT NULL,
  created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
  last_active_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
  idle_ends_at      TIMESTAMPTZ NOT NULL,
  total_ends_at     TIMESTAMPTZ NOT NULL,
  CONSTRAINT vault_session_id_uq     UNIQUE (id),
  CONSTRAINT vault_session_lookup_ck CHECK (octet_length(lookup_id) = 32),
  CONSTRAINT vault_session_sub_ck    CHECK (length(sub) BETWEEN 1 AND 64),
  CONSTRAINT vault_session_sid_ck    CHECK (length(sid) BETWEEN 1 AND 255),
  CONSTRAINT vault_session_device_ck CHECK (device_type IN ('DESKTOP', 'PHONE', 'TABLET', 'OTHER')),
  CONSTRAINT vault_session_times_ck  CHECK (idle_ends_at <= total_ends_at)
);
CREATE INDEX vault_session_vault_ix ON session.vault_session (vault_id);
CREATE INDEX vault_session_login_ix ON session.vault_session (sub, sid);
CREATE INDEX vault_session_end_ix   ON session.vault_session (idle_ends_at);
CREATE TRIGGER vault_session_epoch_tr BEFORE INSERT OR UPDATE OF epoch ON session.vault_session
  FOR EACH ROW EXECUTE FUNCTION vault.refuse_old_epoch();

CREATE UNLOGGED TABLE session.unlock_check (
  id          UUID PRIMARY KEY,
  sub         TEXT NOT NULL,
  sid         TEXT NOT NULL,
  vault_id    UUID NOT NULL REFERENCES vault.vault (id) ON DELETE CASCADE,
  purpose     TEXT NOT NULL,
  method_id   UUID,
  state       TEXT NOT NULL DEFAULT 'STARTED',
  expires_at  TIMESTAMPTZ NOT NULL,
  ended_at    TIMESTAMPTZ,                        -- when it became USED, FAILED or EXPIRED, for L08
  CONSTRAINT unlock_check_sub_ck       CHECK (length(sub) BETWEEN 1 AND 64),
  CONSTRAINT unlock_check_purpose_ck   CHECK (purpose IN ('UNLOCK', 'ENROL_METHOD', 'TEST_METHOD',
    'REPLACE_VAULT_CODE', 'REPLACE_RECOVERY_KEY', 'LOST_METHOD', 'EXPORT', 'GIVE_CONSENT', 'DELETE_ACCOUNT',
    'INVITE_MEMBER')),
  CONSTRAINT unlock_check_state_ck     CHECK (state IN ('STARTED', 'PASSED', 'USED', 'FAILED', 'EXPIRED')),
  CONSTRAINT unlock_check_end_ck       CHECK ((state IN ('STARTED', 'PASSED')) = (ended_at IS NULL))
);
CREATE INDEX unlock_check_sub_ix ON session.unlock_check (sub, expires_at);

GRANT SELECT, INSERT, DELETE ON session.vault_session, session.unlock_check TO docvault_app;
-- No row moves to another vault, user or login, and no session gets a later total end. A key change
-- locks the new vault key in the row of its own session.
GRANT UPDATE (last_active_at, idle_ends_at, epoch, locked_vault_key) ON session.vault_session TO docvault_app;
GRANT UPDATE (state, expires_at, ended_at) ON session.unlock_check TO docvault_app;
-- The worker deletes ended rows. It never sees locked_vault_key, and it changes no row.
GRANT SELECT (lookup_id, id, sub, sid, vault_id, epoch, device_type, created_at, last_active_at,
              idle_ends_at, total_ends_at),
      DELETE
   ON session.vault_session TO docvault_worker;
GRANT SELECT (id, sub, state, expires_at), DELETE ON session.unlock_check TO docvault_worker;

ALTER TABLE session.vault_session ENABLE ROW LEVEL SECURITY;
ALTER TABLE session.vault_session FORCE ROW LEVEL SECURITY;
CREATE POLICY user_rows ON session.vault_session FOR ALL TO docvault_app
  USING (sub = current_setting('docvault.sub', true))
  WITH CHECK (sub = current_setting('docvault.sub', true));
-- A row has a user and a vault, and both must be of the same person.
CREATE POLICY own_vault ON session.vault_session AS RESTRICTIVE FOR INSERT TO docvault_app
  WITH CHECK (vault.may_access(vault_id));
CREATE POLICY worker_rows ON session.vault_session FOR ALL TO docvault_worker
  USING (true) WITH CHECK (true);

ALTER TABLE session.unlock_check ENABLE ROW LEVEL SECURITY;
ALTER TABLE session.unlock_check FORCE ROW LEVEL SECURITY;
CREATE POLICY user_rows ON session.unlock_check FOR ALL TO docvault_app
  USING (sub = current_setting('docvault.sub', true))
  WITH CHECK (sub = current_setting('docvault.sub', true));
CREATE POLICY own_vault ON session.unlock_check AS RESTRICTIVE FOR INSERT TO docvault_app
  WITH CHECK (vault.may_access(vault_id));
CREATE POLICY worker_rows ON session.unlock_check FOR ALL TO docvault_worker
  USING (true) WITH CHECK (true);
