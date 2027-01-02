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
-- It deletes no method and opens nothing. It works only for a vault that has an old method already. A second
-- run changes nothing.
--
-- With "-v back=yes" it takes its own permit back: the methods that only this script made old ones are good
-- again, and the old one of the delete list is refused again. It does not lock a vault that is open.
-- Do not use it for a permit from before another restore: a method of this permit can be on the new delete
-- list. It has no second task then, so this would make a replaced method good again, without a sign.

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

-- "after_restore" is true only for the tasks that the service made from the delete list.
\if :{?back}
WITH gone AS (
  DELETE FROM vault.deletion_task t
   USING vault.unlock_method m
   WHERE t.sub = current_setting('docvault.sub') AND t.target_type = 'UNLOCK_METHOD'
     AND t.state = 'PLANNED' AND NOT t.after_restore AND m.id = t.target_id AND m.state = 'ACTIVE'
  RETURNING 1)
SELECT 'permits taken back: ' || count(*) AS changed FROM gone \gset
\else
WITH added AS (
  INSERT INTO vault.deletion_task (id, sub, vault_id, target_type, target_id, state, after_restore)
  SELECT gen_random_uuid(), v.owner_sub, v.id, 'UNLOCK_METHOD', m.id, 'PLANNED', false
    FROM vault.vault v
    JOIN vault.unlock_method m ON m.vault_id = v.id
   WHERE v.owner_sub = current_setting('docvault.sub') AND m.state = 'ACTIVE'
     AND NOT EXISTS (SELECT 1 FROM vault.deletion_task t
                      WHERE t.vault_id = v.id AND t.target_type = 'UNLOCK_METHOD'
                        AND t.target_id = m.id AND t.state IN ('PLANNED', 'RUNNING'))
  RETURNING 1)
SELECT 'methods that count as old ones now: ' || count(*) AS changed FROM added \gset
\endif

COMMIT;
\echo 'permit-old-methods.sql:' :changed
\echo 'permit-old-methods.sql: done'
