-- Part 02, section 14.3. After a restore the service deletes again what the delete list names, but only
-- with the mark of after-restore.sql and after the yes of a person to exactly this list. No content and
-- nothing about a user.
ALTER TABLE ops.installation
  ADD COLUMN restored_at     TIMESTAMPTZ,          -- set by after-restore.sql. Empty when nothing waits
  ADD COLUMN confirmed_list  TEXT CHECK (length(confirmed_list) = 64);  -- SHA-256 of the list that a person confirmed

GRANT SELECT (restored_at, confirmed_list), UPDATE (restored_at, confirmed_list)
   ON ops.installation TO docvault_worker;

-- It outlives a restart: the service is not ready before these tasks are done.
ALTER TABLE vault.deletion_task
  ADD COLUMN after_restore   BOOLEAN NOT NULL DEFAULT false;

-- All tasks come in one transaction, so no single user can add them. The worker still changes no step
-- and no state, and it reads no target: the service looks for each target as its user.
GRANT INSERT (id, sub, vault_id, target_type, target_id, state, after_restore), UPDATE (after_restore)
   ON vault.deletion_task TO docvault_worker;
