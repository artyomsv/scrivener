-- Part 02, sections 6.8, 7 and 14. One row for each deletion that is planned, runs or has ended. It
-- holds only IDs, words and times.
CREATE TABLE vault.deletion_task (
  id           UUID PRIMARY KEY,
  sub          TEXT NOT NULL,                     -- no foreign key: the task outlives the user row
  vault_id     UUID,                              -- NULL if the user never had a vault
  target_type  TEXT NOT NULL,
  target_id    UUID,
  step         TEXT NOT NULL DEFAULT 'NEW',
  state        TEXT NOT NULL DEFAULT 'PLANNED',
  created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
  due_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
  finished_at  TIMESTAMPTZ,
  CONSTRAINT deletion_task_sub_ck    CHECK (length(sub) BETWEEN 1 AND 64),
  CONSTRAINT deletion_task_type_ck   CHECK (target_type IN ('ACCOUNT', 'PERIOD', 'UPLOAD', 'DOCUMENT', 'AGENT_RUN',
    'FROZEN_FILING', 'UNLOCK_METHOD')),
  CONSTRAINT deletion_task_target_ck CHECK ((target_type = 'ACCOUNT') = (target_id IS NULL)),
  CONSTRAINT deletion_task_vault_ck  CHECK (vault_id IS NOT NULL OR target_type = 'ACCOUNT'),
  CONSTRAINT deletion_task_step_ck   CHECK (step IN ('NEW', 'LOCKED_OUT', 'KEYS', 'OBJECTS', 'ROWS', 'LOGIN', 'LISTED')),
  CONSTRAINT deletion_task_state_ck  CHECK (state IN ('PLANNED', 'RUNNING', 'DONE', 'CANCELLED')),
  CONSTRAINT deletion_task_done_ck   CHECK ((state IN ('DONE', 'CANCELLED')) = (finished_at IS NOT NULL))
);
CREATE UNIQUE INDEX deletion_task_one_account_uq
  ON vault.deletion_task (sub) WHERE target_type = 'ACCOUNT' AND state IN ('PLANNED', 'RUNNING');
CREATE INDEX deletion_task_due_ix ON vault.deletion_task (due_at) WHERE state IN ('PLANNED', 'RUNNING');

GRANT SELECT, INSERT, DELETE ON vault.deletion_task TO docvault_app;
-- No task gets another user, vault, target or time.
GRANT UPDATE (step, state, finished_at) ON vault.deletion_task TO docvault_app;
-- The worker finds the next task and deletes old ones. It changes none.
GRANT SELECT, DELETE ON vault.deletion_task TO docvault_worker;

ALTER TABLE vault.deletion_task ENABLE ROW LEVEL SECURITY;
ALTER TABLE vault.deletion_task FORCE ROW LEVEL SECURITY;
CREATE POLICY user_rows ON vault.deletion_task FOR ALL TO docvault_app
  USING (sub = current_setting('docvault.sub', true))
  WITH CHECK (sub = current_setting('docvault.sub', true));
-- The vault and the target of a task go to the delete list, and after a restore the list deletes them.
-- So nobody names the vault of another user.
CREATE POLICY own_vault ON vault.deletion_task AS RESTRICTIVE FOR INSERT TO docvault_app
  WITH CHECK (vault_id IS NULL OR vault.may_access(vault_id));
CREATE POLICY worker_rows ON vault.deletion_task FOR ALL TO docvault_worker
  USING (true) WITH CHECK (true);
