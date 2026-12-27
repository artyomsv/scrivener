-- Part 02, section 12.3. Since when an object in the bucket has no row, so that a person has 7 days to
-- find a fault of the database. No user, no vault and no content: the names are random. A row goes
-- when the next full count does not find its object any more, or finds a row for it.
CREATE TABLE ops.unknown_object (
  object_name UUID PRIMARY KEY,
  since       TIMESTAMPTZ NOT NULL DEFAULT now()  -- the first count without a gap that found no row
);

GRANT SELECT, INSERT (object_name), DELETE ON ops.unknown_object TO docvault_worker;

ALTER TABLE ops.installation
  ADD COLUMN garbage_without_row BIGINT CHECK (garbage_without_row >= 0);  -- number of the last full count

GRANT SELECT (garbage_without_row), UPDATE (garbage_without_row) ON ops.installation TO docvault_worker;
