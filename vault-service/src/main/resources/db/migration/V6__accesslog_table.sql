-- Part 02, sections 6.5, 7.1 and 7.3. No foreign key to app_user: the log stays when the account goes.
CREATE TABLE audit.access_log (
  id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  at           TIMESTAMPTZ NOT NULL DEFAULT now(),
  log_user_id  UUID NOT NULL,
  action       TEXT NOT NULL,
  reason       TEXT,                              -- only for VAULT_LOCKED
  record_id    UUID,
  session_id   UUID,
  CONSTRAINT access_log_action_ck CHECK (action ~ '^[A-Z][A-Z_]{2,39}$'),
  CONSTRAINT access_log_reason_ck CHECK (reason IS NULL OR (action = 'VAULT_LOCKED' AND reason IN
    ('IDLE', 'TOTAL', 'USER_LOCK', 'USER_LOCK_ALL', 'USER_ENDED_SESSION', 'LOGOUT', 'LOGIN_CHANGED',
     'METHOD_REMOVED', 'ACCOUNT_CLOSING', 'UNLOCK_FAILED')))
);
CREATE INDEX access_log_user_ix ON audit.access_log (log_user_id, id DESC);
CREATE INDEX access_log_at_ix   ON audit.access_log (at);

ALTER TABLE audit.access_log ENABLE ROW LEVEL SECURITY;
ALTER TABLE audit.access_log FORCE ROW LEVEL SECURITY;

-- No right to change or delete a line: the app can only make the log longer. The database sets the
-- time and the number, so the app cannot add a line with a false date or in another place.
GRANT SELECT ON audit.access_log TO docvault_app;
GRANT INSERT (log_user_id, action, reason, record_id, session_id) ON audit.access_log TO docvault_app;
CREATE POLICY user_read ON audit.access_log FOR SELECT TO docvault_app
  USING (log_user_id = (SELECT u.log_user_id FROM vault.app_user u
                         WHERE u.sub = current_setting('docvault.sub', true)));
CREATE POLICY user_add ON audit.access_log FOR INSERT TO docvault_app
  WITH CHECK (log_user_id = (SELECT u.log_user_id FROM vault.app_user u
                              WHERE u.sub = current_setting('docvault.sub', true)));

-- The time of L70 stands here, so a wrong configuration of the clean-up job deletes no newer line.
GRANT SELECT (at), DELETE ON audit.access_log TO docvault_logclean;
CREATE POLICY old_rows ON audit.access_log FOR ALL TO docvault_logclean
  USING (at < now() - interval '12 months');
