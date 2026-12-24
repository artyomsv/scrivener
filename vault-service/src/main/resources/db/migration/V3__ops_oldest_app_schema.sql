-- Part 11, section 11.6. The number of the oldest schema whose version of the app still works on
-- this database. A file that breaks older versions replaces this function and returns its own
-- number. ci/migration-check.sh reads the number, so it must stay in this form.
CREATE FUNCTION ops.oldest_app_schema() RETURNS integer LANGUAGE sql STABLE
  RETURN 3;

-- The running service asks it at its start (part 09, section 13).
REVOKE ALL ON FUNCTION ops.oldest_app_schema() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION ops.oldest_app_schema() TO docvault_worker;
