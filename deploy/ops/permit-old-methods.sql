-- For one person after a restore (docs/spec/01, section 6.2; docs/runbooks/R05-deletion-late.md, section 8),
-- as the PostgreSQL superuser, in the database "docvault":
--
--   psql -X -d docvault -v sub=00000000-0000-4000-8000-000000000000 -f permit-old-methods.sql
--
-- "sub" is the ID of the login in Keycloak. A restore can bring back a vault code or a recovery key that
-- the person had replaced. The service refuses it while another method of the vault works. When the person
-- does not have this other method any more, nothing opens the vault. This script makes each method of the
-- vault an old one. Then all of them work again, with a line in the access log at each use, until the
-- person has replaced them. Somebody else who knows an old code can then open the vault too, with the
-- login of the person. So first make sure that the right person asks.
--
-- It deletes nothing and opens nothing. It works only for a vault that has an old method already. A second
-- run changes nothing.

\set ON_ERROR_STOP on
\set VERBOSITY terse
\if :{?sub}
\else
  \set sub ''
\endif

BEGIN;
SET LOCAL search_path = pg_catalog;

-- The variables of psql do not reach the block below.
SELECT set_config('docvault.sub', :'sub', true) <> '' AS has_sub \gset
DO $$
BEGIN
  -- Another role sees no row of another user. It would change nothing in silence.
  IF current_setting('is_superuser') <> 'on' THEN
    RAISE EXCEPTION 'permit-old-methods.sql: only the superuser may run it';
  END IF;
  IF NOT EXISTS (SELECT 1 FROM vault.deletion_task
                  WHERE sub = current_setting('docvault.sub')
                    AND target_type = 'UNLOCK_METHOD' AND state = 'PLANNED') THEN
    RAISE EXCEPTION 'permit-old-methods.sql: this login has no old method, or "sub" is missing';
  END IF;
END $$;

WITH added AS (
  INSERT INTO vault.deletion_task (id, sub, vault_id, target_type, target_id, state, after_restore)
  SELECT gen_random_uuid(), v.owner_sub, v.id, 'UNLOCK_METHOD', m.id, 'PLANNED', true
    FROM vault.vault v
    JOIN vault.unlock_method m ON m.vault_id = v.id
   WHERE v.owner_sub = current_setting('docvault.sub') AND m.state = 'ACTIVE'
     AND NOT EXISTS (SELECT 1 FROM vault.deletion_task t
                      WHERE t.vault_id = v.id AND t.target_type = 'UNLOCK_METHOD'
                        AND t.target_id = m.id AND t.state IN ('PLANNED', 'RUNNING'))
  RETURNING 1)
SELECT count(*) AS added FROM added \gset

COMMIT;
\echo 'permit-old-methods.sql: methods that count as old ones now:' :added
\echo 'permit-old-methods.sql: done'
