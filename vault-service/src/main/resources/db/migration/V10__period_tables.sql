-- Part 02, sections 6.13 and 7.1. The year is only in locked_content. One file makes all three
-- tables, because a return and its frozen copies cannot be without their period.
CREATE TABLE vault.period (
  id              UUID NOT NULL,
  vault_id        UUID NOT NULL REFERENCES vault.vault (id) ON DELETE CASCADE,
  version         INT  NOT NULL DEFAULT 1,
  locked_content  BYTEA NOT NULL,
  sealed_note     BYTEA,
  format_version  INT GENERATED ALWAYS AS (get_byte(locked_content, 0)) STORED,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT period_pk         PRIMARY KEY (vault_id, id),
  CONSTRAINT period_numbers_ck CHECK (version >= 1 AND format_version >= 1)
);

CREATE TABLE vault.filing (
  id              UUID NOT NULL,
  vault_id        UUID NOT NULL,
  period_id       UUID NOT NULL,
  version         INT  NOT NULL DEFAULT 1,
  locked_content  BYTEA NOT NULL,
  format_version  INT GENERATED ALWAYS AS (get_byte(locked_content, 0)) STORED,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT filing_pk         PRIMARY KEY (vault_id, id),
  CONSTRAINT filing_period_fk  FOREIGN KEY (vault_id, period_id) REFERENCES vault.period (vault_id, id) ON DELETE CASCADE,
  CONSTRAINT filing_period_uq  UNIQUE (vault_id, period_id),
  CONSTRAINT filing_numbers_ck CHECK (version >= 1 AND format_version >= 1)
);

CREATE TABLE vault.frozen_filing (
  id              UUID NOT NULL,
  vault_id        UUID NOT NULL,
  filing_id       UUID NOT NULL,
  locked_content  BYTEA NOT NULL,
  format_version  INT GENERATED ALWAYS AS (get_byte(locked_content, 0)) STORED,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT frozen_filing_pk        PRIMARY KEY (vault_id, id),
  CONSTRAINT frozen_filing_filing_fk FOREIGN KEY (vault_id, filing_id) REFERENCES vault.filing (vault_id, id) ON DELETE CASCADE,
  CONSTRAINT frozen_filing_format_ck CHECK (format_version >= 1)
);
CREATE INDEX frozen_filing_filing_ix ON vault.frozen_filing (vault_id, filing_id);

-- Only the app has rights here. The worker has none, because it works with no period.
GRANT SELECT, INSERT, DELETE ON vault.period, vault.filing, vault.frozen_filing TO docvault_app;
-- No row moves to another vault, period or return.
GRANT UPDATE (version, locked_content, updated_at) ON vault.period, vault.filing TO docvault_app;
-- A frozen copy never changes. Only its encryption can become new.
GRANT UPDATE (locked_content) ON vault.frozen_filing TO docvault_app;

ALTER TABLE vault.period ENABLE ROW LEVEL SECURITY;
ALTER TABLE vault.period FORCE ROW LEVEL SECURITY;
CREATE POLICY user_rows ON vault.period FOR ALL TO docvault_app
  USING (vault.may_access(vault_id)) WITH CHECK (vault.may_access(vault_id));

ALTER TABLE vault.filing ENABLE ROW LEVEL SECURITY;
ALTER TABLE vault.filing FORCE ROW LEVEL SECURITY;
CREATE POLICY user_rows ON vault.filing FOR ALL TO docvault_app
  USING (vault.may_access(vault_id)) WITH CHECK (vault.may_access(vault_id));

ALTER TABLE vault.frozen_filing ENABLE ROW LEVEL SECURITY;
ALTER TABLE vault.frozen_filing FORCE ROW LEVEL SECURITY;
CREATE POLICY user_rows ON vault.frozen_filing FOR ALL TO docvault_app
  USING (vault.may_access(vault_id)) WITH CHECK (vault.may_access(vault_id));
