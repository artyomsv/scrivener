-- Part 02, section 12.3. A stop of the deletion of objects without a row outlives a restart, until a
-- person has looked. And a count that fails for days must be seen, also after a restart. No content
-- and nothing about a user. Each installation starts with a stop, also a backup from before this
-- file. Only the first start of a new one with unused buckets ends it by itself (12.4).
ALTER TABLE ops.installation
  ADD COLUMN garbage_stopped_at  TIMESTAMPTZ DEFAULT now(),  -- when it stopped. Empty when nothing stops it
  ADD COLUMN garbage_permitted   INT NOT NULL DEFAULT 0 CHECK (garbage_permitted >= 0),  -- so many a person has permitted
  ADD COLUMN garbage_counted_at  TIMESTAMPTZ NOT NULL DEFAULT now();  -- the last full count of the bucket

GRANT SELECT (garbage_stopped_at, garbage_permitted, garbage_counted_at),
      UPDATE (garbage_stopped_at, garbage_permitted, garbage_counted_at)
   ON ops.installation TO docvault_worker;
