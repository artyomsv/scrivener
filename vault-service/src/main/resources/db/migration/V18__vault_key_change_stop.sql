-- Part 01, section 16.1. A key change that cannot end stops, and the old vault key stays. The page and
-- the operator see it by this time. No content and nothing about a user.
ALTER TABLE vault.key_change
  ADD COLUMN stopped_at  TIMESTAMPTZ;             -- empty when it runs or has ended
