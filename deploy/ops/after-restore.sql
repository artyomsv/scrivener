-- Runs once after a restore, before the first start of the service (docs/spec/09, section 21, step 6),
-- as the PostgreSQL superuser of the new server, in the database "docvault":
--
--   psql -X -d docvault -v ai_cost=0.01 -f after-restore.sql
--
-- "ai_cost" is the bill of the AI provider for this month (UTC) in CHF: only digits, and a point before
-- one or two decimals. 0 when there was no AI call. Never guess it.
--
-- The superuser goes around row-level security: each statement reaches the rows of all users. All
-- changes are one transaction. A second run before this first start stops the deletion of files without
-- a row again, starts their wait again, takes back the yes of a person to the delete list, and changes
-- nothing more. After the start it would also take back what people asked for since then. A backup from
-- before the migration V20 needs "migrate" first. A table of a later migration is left out while it does
-- not exist. A new table needs a line in section 21 of the specification.

\set ON_ERROR_STOP on
\set VERBOSITY terse
\if :{?ai_cost}
\else
  \set ai_cost ''
\endif

BEGIN;
SET LOCAL search_path = pg_catalog;

-- The variables of psql do not reach the block below.
SELECT set_config('docvault.ai_cost', :'ai_cost', true) AS ai_cost_text \gset
DO $$
BEGIN
  IF current_setting('docvault.ai_cost') !~ '^[0-9]{1,7}([.][0-9]{1,2})?$' THEN
    RAISE EXCEPTION 'after-restore.sql: ai_cost is missing or wrong. Give the bill in CHF like 0.01';
  END IF;
  -- Another role sees no row, because row-level security is forced. It would change nothing in silence.
  IF current_setting('is_superuser') <> 'on' THEN
    RAISE EXCEPTION 'after-restore.sql: only the superuser may run it';
  END IF;
  IF to_regclass('vault.idempotency_key') IS NULL THEN
    RAISE EXCEPTION 'after-restore.sql: this is not the restored database';
  END IF;
  -- Without this column nothing would say that the delete list must be read. Then each record that was
  -- deleted after the backup would stay, and nobody would notice it.
  IF NOT EXISTS (SELECT 1 FROM pg_attribute
                  WHERE attrelid = to_regclass('ops.installation')
                    AND attname = 'restored_at' AND NOT attisdropped) THEN
    RAISE EXCEPTION 'after-restore.sql: this backup is older than V20. Run "migrate" first';
  END IF;
END $$;

SELECT to_regclass('vault.consent') IS NOT NULL     AS has_consent,
       to_regclass('vault.job') IS NOT NULL         AS has_job,
       to_regclass('vault.job_attempt') IS NOT NULL AS has_job_attempt,
       to_regclass('vault.mail_outbox') IS NOT NULL AS has_mail_outbox,
       to_regclass('vault.ai_month') IS NOT NULL    AS has_ai_month
\gset

-- No old answers.
DELETE FROM vault.idempotency_key;

-- No old mail.
\if :has_mail_outbox
  DELETE FROM vault.mail_outbox;
\endif

-- A consent that was taken back after the backup would be active again.
\if :has_consent
  UPDATE vault.consent SET withdrawn_at = now() WHERE withdrawn_at IS NULL;
\endif

-- The person can have cancelled the deletion of the account after the backup, and the first round would
-- delete all keys for ever. So this leaves the same rows as a cancel by the person, also the line in the
-- access log. A deletion in RUNNING goes on: nobody could cancel it. Only the number is printed.
WITH back AS (
  UPDATE vault.deletion_task SET state = 'CANCELLED', finished_at = now()
   WHERE target_type = 'ACCOUNT' AND state = 'PLANNED'
  RETURNING sub),
active AS (
  UPDATE vault.app_user AS u SET state = 'ACTIVE', updated_at = now()
    FROM back WHERE u.sub = back.sub
  RETURNING u.log_user_id),
logged AS (
  INSERT INTO audit.access_log (log_user_id, action)
  SELECT log_user_id, 'ACCOUNT_DELETION_CANCELLED' FROM active)
SELECT count(*) AS taken_back FROM back \gset

-- The sandboxes are gone, and the old job tokens must not work. LeaseSweep settles the cost.
\if :has_job_attempt
  UPDATE vault.job_attempt SET ended_at = now(), end_code = 'vault_locked' WHERE ended_at IS NULL;
\endif
\if :has_job
  UPDATE vault.job
     SET state = 'WAITING_UNLOCK', lease_owner = NULL, lease_until = NULL, hard_stop_at = NULL, due_at = now()
   WHERE state IN ('STARTING', 'RUNNING');
\endif

-- The bill names no user, so it counts for each one, also for a user without a row in this month.
\if :has_ai_month
  INSERT INTO vault.ai_month AS m (sub, month, cost_micros)
  SELECT u.sub, date_trunc('month', now() AT TIME ZONE 'UTC')::date, (:'ai_cost'::numeric * 1000000)::bigint
    FROM vault.app_user u
  ON CONFLICT (sub, month) DO UPDATE
     SET cost_micros = EXCLUDED.cost_micros
   WHERE m.cost_micros < EXCLUDED.cost_micros;
\endif

-- Files that are newer than the backup look like garbage. So their deletion stops until a person has
-- compared the database with the bucket. Each run stops it, without the condition of the new ID below:
-- a second restore into this database can bring a backup that already holds the name of this database.
UPDATE ops.installation
   SET garbage_stopped_at = coalesce(garbage_stopped_at, now()), garbage_permitted = 0;

-- The mark of a restored database. With it the service is not ready before it has deleted the records
-- on the delete list again, and it does this only after the yes of a person to exactly this list
-- (part 02, section 14.3). The yes of an older restore does not count, so each run takes it back.
UPDATE ops.installation
   SET restored_at = coalesce(restored_at, now()), confirmed_list = NULL;

-- The times belong to another moment of the bucket. So each file without a row waits 7 days again.
DELETE FROM ops.unknown_object;
UPDATE ops.installation SET garbage_without_row = NULL;

-- A new ID, so this copy never deletes in the old live buckets. "made_for" is the number of the server
-- and of the database, so a second run finds its own ID. With "marked_at" the service never marks a
-- bucket by itself: a person looks at the buckets and starts "mark-storage".
UPDATE ops.installation
   SET id = gen_random_uuid(), marked_at = coalesce(marked_at, now()), made_for = here.name
  FROM (SELECT s.system_identifier || '/' || d.oid AS name
          FROM pg_control_system() AS s, pg_database AS d
         WHERE d.datname = current_database()) AS here
 WHERE made_for IS DISTINCT FROM here.name;

COMMIT;
\echo 'after-restore.sql: planned account deletions taken back:' :taken_back
\echo 'after-restore.sql: done'
