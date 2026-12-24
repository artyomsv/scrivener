-- Part 02, sections 6.1 and 7.1.
CREATE TABLE vault.app_user (
  sub                 TEXT PRIMARY KEY,
  log_user_id         UUID NOT NULL,
  language            TEXT NOT NULL DEFAULT 'en',
  month_limit_micros  BIGINT,                     -- NULL = default L55
  state               TEXT NOT NULL DEFAULT 'ACTIVE',
  created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT app_user_log_id_uq   UNIQUE (log_user_id),
  CONSTRAINT app_user_sub_ck      CHECK (length(sub) BETWEEN 1 AND 64),
  CONSTRAINT app_user_language_ck CHECK (language IN ('de', 'en')),
  CONSTRAINT app_user_limit_ck    CHECK (month_limit_micros >= 0),
  CONSTRAINT app_user_state_ck    CHECK (state IN ('ACTIVE', 'CLOSING'))
);

GRANT SELECT, INSERT, UPDATE, DELETE ON vault.app_user TO docvault_app;

ALTER TABLE vault.app_user ENABLE ROW LEVEL SECURITY;
ALTER TABLE vault.app_user FORCE ROW LEVEL SECURITY;
CREATE POLICY user_rows ON vault.app_user FOR ALL TO docvault_app
  USING (sub = current_setting('docvault.sub', true))
  WITH CHECK (sub = current_setting('docvault.sub', true));
