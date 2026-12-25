#!/usr/bin/env bash
# T-OPS-08: cases for deploy/ops/log-clean.sh. ci/test-local-stack.sh reads this file and has the functions
# "same" and "sql". The job is the service "log-clean" of compose.yml. The planted faults change the
# rights and the policy in the database.
# shellcheck disable=SC2016 # Texts for the shell in the container and for the templates of Docker.
set -euo pipefail

work=${work:?set by ci/test-local-stack.sh}
clean_name=docvault-test-log-clean
clean_id=00000000-0000-4000-8000-0000000000c1

# The time moves on during the test, so the young line at the edge has ten minutes.
add_log_lines() {
  sql dbname=docvault >/dev/null <<SQL
DELETE FROM audit.access_log WHERE log_user_id = '$clean_id';
INSERT INTO audit.access_log (log_user_id, record_id, action, at) VALUES
  ('$clean_id', '$clean_id', 'TEST_OLD_DAY', now() - interval '12 months 1 day'),
  ('$clean_id', '$clean_id', 'TEST_OLD_EDGE', now() - interval '12 months' - interval '1 second'),
  ('$clean_id', '$clean_id', 'TEST_YOUNG_EDGE', now() - interval '12 months' + interval '10 minutes'),
  ('$clean_id', '$clean_id', 'TEST_YOUNG_MONTH', now() - interval '11 months'),
  ('$clean_id', '$clean_id', 'TEST_YOUNG_NOW', now());
SQL
}

log_lines() {
  sql dbname=docvault <<<"SELECT string_agg(action, ' ' ORDER BY action COLLATE \"C\") FROM audit.access_log WHERE log_user_id = '$clean_id'"
}

# Prints the whole output, so an ID or a message of a tool is seen in each case, and the exit code.
run_log_clean() { # option of "docker compose run"...
  local code
  docker compose run --detach --no-deps -T --name "$clean_name" "$@" log-clean >"$work/launch" 2>&1 </dev/null ||
    cat "$work/launch" >&2
  code=$(timeout 60 docker wait "$clean_name") || code=none
  echo "$(docker logs "$clean_name" 2>&1) exit $code" | xargs
  docker inspect "$clean_name" >"$work/log-clean.json" || true
  docker rm --force --volumes "$clean_name" >/dev/null || true
}

young_lines="TEST_YOUNG_EDGE TEST_YOUNG_MONTH TEST_YOUNG_NOW"

test_log_clean_run() {
  add_log_lines
  same "log-clean: the table has old and young lines" "TEST_OLD_DAY TEST_OLD_EDGE $young_lines" "$(log_lines)"
  same "log-clean: the job deletes two lines and says only the number" "log-clean.sh: deleted 2 exit 0" "$(run_log_clean)"
  same "log-clean: only the lines older than 12 months are gone" "$young_lines" "$(log_lines)"
  same "log-clean: read-only root, no capability, no new rights, only in the network data" \
    "true $(id -u):$(id -g) [\"ALL\"] [\"no-new-privileges:true\"] ${COMPOSE_PROJECT_NAME}_data" \
    "$(jq --raw-output '.[0] | "\(.HostConfig.ReadonlyRootfs) \(.Config.User) \(.HostConfig.CapDrop | tojson) \(.HostConfig.SecurityOpt | tojson) \(.NetworkSettings.Networks | keys | join(" "))"' "$work/log-clean.json")"
  same "log-clean: the job gets only its secrets, and no other folder" "/run/secrets/db_logclean /run/secrets/tls_ca" \
    "$(jq --raw-output '[.[0].Mounts[].Destination] | sort | join(" ")' "$work/log-clean.json")"
  same "log-clean: a second run on the same day deletes nothing" "log-clean.sh: deleted 0 exit 0 $young_lines" \
    "$(run_log_clean) $(log_lines)"
}

test_log_clean_settings() {
  add_log_lines
  same "log-clean: no setting changes the role, the database or the limit" "log-clean.sh: deleted 2 exit 0 $young_lines" \
    "$(run_log_clean -e PGUSER=postgres -e PGDATABASE=keycloak -e PGTZ=Etc/GMT+12 \
      -e PGOPTIONS='-c row_security=off -c TimeZone=Etc/GMT+12') $(log_lines)"
}

# Each right of the role on a table or a column of the app, also a right of PUBLIC
clean_rights() { # SQL that runs before, and is taken back
  sql dbname=docvault <<SQL
BEGIN;
$1
WITH app_table AS (
  SELECT c.oid, n.nspname || '.' || c.relname AS name
    FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
   WHERE c.relkind IN ('r', 'p', 'v', 'm', 'f') AND n.nspname !~ '^pg_' AND n.nspname <> 'information_schema')
SELECT string_agg(line, ', ' ORDER BY line COLLATE "C") FROM (
  SELECT name || ' ' || kind AS line
    FROM app_table, unnest(ARRAY['SELECT', 'INSERT', 'UPDATE', 'DELETE', 'TRUNCATE', 'REFERENCES', 'TRIGGER', 'MAINTAIN']) AS kind
   WHERE has_table_privilege('docvault_logclean', oid, kind)
  UNION ALL
  SELECT name || '.' || attname || ' ' || kind
    FROM app_table JOIN pg_attribute ON attrelid = oid AND attnum > 0 AND NOT attisdropped,
         unnest(ARRAY['SELECT', 'INSERT', 'UPDATE', 'REFERENCES']) AS kind
   WHERE has_column_privilege('docvault_logclean', oid, attnum, kind) AND NOT has_table_privilege('docvault_logclean', oid, kind)
) AS found;
ROLLBACK;
SQL
}

# With the password of the job. Prints the answers, and the code of each refusal. The two streams are joined in
# the container: outside of it, they arrive in any order.
as_log_clean() { # SQL
  docker compose run --rm --no-deps -T log-clean bash -c 'PGPASSWORD=$(cat /run/secrets/db_logclean) exec psql -X -q -w -At \
    -v VERBOSITY=sqlstate "user=docvault_logclean dbname=docvault sslmode=verify-full" 2>&1' <<<"$1" |
    grep -oE '^[0-9]+$|ERROR: +[0-9A-Z]{5}' | sed 's/ERROR: *//' | xargs
}

test_log_clean_rights() {
  local good="audit.access_log DELETE, audit.access_log.at SELECT"
  same "log-clean: the role has two rights and no other" "$good" "$(clean_rights "")"
  same "planted fault: one more right of the role is found" "$good, vault.app_user.sub SELECT" \
    "$(clean_rights "GRANT SELECT (sub) ON vault.app_user TO docvault_logclean;")"
  same "planted fault: one more right of PUBLIC is found" "audit.access_log DELETE, audit.access_log.action SELECT, audit.access_log.at SELECT" \
    "$(clean_rights "GRANT SELECT (action) ON audit.access_log TO PUBLIC;")"
  add_log_lines
  same "log-clean: with its password somebody can count old lines, but not read, add or change one" \
    "2 42501 42501 42501 42501 42501 42501 42501 42501" "$(as_log_clean "SELECT count(at) FROM audit.access_log;
SELECT action FROM audit.access_log;
SELECT record_id FROM audit.access_log;
SELECT log_user_id FROM audit.access_log;
INSERT INTO audit.access_log (log_user_id, action) VALUES ('$clean_id', 'TEST_ADDED');
UPDATE audit.access_log SET at = now() - interval '2 years';
TRUNCATE audit.access_log;
SELECT sub FROM vault.app_user;
DELETE FROM vault.app_user;")"
}

test_log_clean_failures() {
  add_log_lines
  same "log-clean: a missing address stops the job" "log-clean.sh: config_not_valid PGHOST exit 1" "$(run_log_clean -e PGHOST=)"
  same "log-clean: a missing password stops the job" "log-clean.sh: config_not_valid db_logclean exit 1" \
    "$(run_log_clean -e DOCVAULT_SECRETS=/tmp)"
  same "log-clean: the job refuses a wrong name of the server, also with a weaker setting" "log-clean.sh: delete_failed exit 1" \
    "$(run_log_clean -e PGHOST=postgres -e PGSSLMODE=require)"
  sql <<<'ALTER ROLE docvault_logclean NOLOGIN' >/dev/null
  same "log-clean: when the database refuses the role, the job ends with a code" "log-clean.sh: delete_failed exit 1" "$(run_log_clean)"
  sql <<<'ALTER ROLE docvault_logclean LOGIN' >/dev/null
  same "log-clean: these runs deleted nothing" "TEST_OLD_DAY TEST_OLD_EDGE $young_lines" "$(log_lines)"
}

# Only the policy holds the young lines back.
test_log_clean_planted() {
  sql dbname=docvault <<<'CREATE POLICY test_more ON audit.access_log FOR ALL TO docvault_logclean
    USING (at < now() - interval '"'12 months'"' + interval '"'1 hour'"')' >/dev/null
  same "planted fault: a policy that is one hour too short is found" "log-clean.sh: deleted 3 exit 0 TEST_YOUNG_MONTH TEST_YOUNG_NOW" \
    "$(run_log_clean) $(log_lines)"
  sql dbname=docvault <<<'DROP POLICY test_more ON audit.access_log' >/dev/null
}

test_log_clean() {
  local start=$SECONDS
  test_log_clean_run
  test_log_clean_settings
  test_log_clean_rights
  test_log_clean_failures
  test_log_clean_planted
  sql dbname=docvault <<<"DELETE FROM audit.access_log WHERE log_user_id = '$clean_id'" >/dev/null
  echo "the cases of ci/log-clean-cases.sh needed $((SECONDS - start)) seconds"
}
