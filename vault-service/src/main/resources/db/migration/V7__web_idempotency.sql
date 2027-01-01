-- Part 02, sections 6.8 and 7. One row for each create request of the last 24 hours (L22).
CREATE TABLE vault.idempotency_key (
  sub         TEXT NOT NULL,
  key_hash    BYTEA NOT NULL,                     -- SHA-256 of the key
  route       TEXT NOT NULL,                      -- for example 'POST /api/uploads'
  body_check  BYTEA NOT NULL,                     -- HMAC-SHA-256 of path and body; key = the idempotency key itself
  record_id   UUID NOT NULL,
  expires_at  TIMESTAMPTZ NOT NULL,
  CONSTRAINT idempotency_key_pk       PRIMARY KEY (sub, key_hash),
  CONSTRAINT idempotency_key_sub_ck   CHECK (length(sub) BETWEEN 1 AND 64),
  CONSTRAINT idempotency_key_sizes_ck CHECK (octet_length(key_hash) = 32 AND octet_length(body_check) = 32),
  CONSTRAINT idempotency_key_route_ck CHECK (route ~ '^POST /api/[a-zA-Z0-9/{}-]{1,120}$')
);
CREATE INDEX idempotency_key_end_ix ON vault.idempotency_key (expires_at);

-- No right to change a row. The app deletes rows only at the end of an account.
GRANT SELECT, INSERT, DELETE ON vault.idempotency_key TO docvault_app;
-- The worker deletes old rows, and it cannot see what a request made.
GRANT SELECT (sub, key_hash, expires_at), DELETE ON vault.idempotency_key TO docvault_worker;

ALTER TABLE vault.idempotency_key ENABLE ROW LEVEL SECURITY;
ALTER TABLE vault.idempotency_key FORCE ROW LEVEL SECURITY;
CREATE POLICY user_rows ON vault.idempotency_key FOR ALL TO docvault_app
  USING (true) WITH CHECK (true);
CREATE POLICY worker_rows ON vault.idempotency_key FOR ALL TO docvault_worker
  USING (true) WITH CHECK (true);

CREATE TABLE vault.test_note (sub TEXT NOT NULL PRIMARY KEY);
GRANT SELECT, INSERT, UPDATE, DELETE ON vault.test_note TO docvault_app;
ALTER TABLE vault.test_note ENABLE ROW LEVEL SECURITY;
ALTER TABLE vault.test_note FORCE ROW LEVEL SECURITY;
CREATE POLICY user_rows ON vault.test_note FOR ALL TO docvault_app
  USING (sub = current_setting('docvault.sub', true))
  WITH CHECK (sub = current_setting('docvault.sub', true));
