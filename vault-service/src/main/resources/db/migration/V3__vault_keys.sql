-- Part 02, sections 3, 6.2 and 7. The other tables of this file come with the keys.
CREATE TABLE vault.vault (
  id                 UUID PRIMARY KEY,
  owner_sub          TEXT NOT NULL REFERENCES vault.app_user (sub),
  state              TEXT NOT NULL DEFAULT 'SETUP',
  version            INT  NOT NULL DEFAULT 1,
  epoch              INT  NOT NULL DEFAULT 1,
  method_list_check  BYTEA,                       -- NULL until the first vault key exists
  locked_content     BYTEA,                       -- NULL only in SETUP
  last_key_number    INT  NOT NULL DEFAULT 0,     -- the highest number of a recovery key so far
  created_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT vault_owner_uq   UNIQUE (owner_sub),
  CONSTRAINT vault_state_ck   CHECK (state IN ('SETUP', 'ACTIVE', 'CLOSING')),
  CONSTRAINT vault_version_ck CHECK (version >= 1),
  CONSTRAINT vault_epoch_ck   CHECK (epoch >= 1),
  CONSTRAINT vault_number_ck  CHECK (last_key_number >= 0),
  CONSTRAINT vault_check_ck   CHECK (octet_length(method_list_check) = 32),
  CONSTRAINT vault_active_ck  CHECK (state <> 'ACTIVE' OR num_nulls(method_list_check, locked_content) = 0)
);

GRANT SELECT, INSERT, UPDATE, DELETE ON vault.vault TO docvault_app;
GRANT SELECT (id, owner_sub, locked_content) ON vault.vault TO docvault_worker;

-- The direct rule. With may_access the rule would call itself.
ALTER TABLE vault.vault ENABLE ROW LEVEL SECURITY;
ALTER TABLE vault.vault FORCE ROW LEVEL SECURITY;
CREATE POLICY user_rows ON vault.vault FOR ALL TO docvault_app
  USING (owner_sub = current_setting('docvault.sub', true))
  WITH CHECK (owner_sub = current_setting('docvault.sub', true));
CREATE POLICY worker_rows ON vault.vault FOR ALL TO docvault_worker
  USING (true) WITH CHECK (true);

-- The rule of each table with a vault_id.
CREATE FUNCTION vault.may_access(vault_id uuid) RETURNS boolean
LANGUAGE sql STABLE SECURITY INVOKER
SET search_path = pg_catalog
AS $$
  SELECT EXISTS (
    SELECT 1 FROM vault.vault v
     WHERE v.id = $1
       AND v.owner_sub = current_setting('docvault.sub', true))
$$;

GRANT EXECUTE ON FUNCTION vault.may_access(uuid) TO docvault_app;
