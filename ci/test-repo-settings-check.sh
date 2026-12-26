#!/usr/bin/env bash
# Tests ci/repo-settings-check.sh with made answers of the API. A small program stands for gh, so
# nothing here talks to GitHub. First all cases must pass: each row of ci/repo-settings.expected has a
# case with a weaker setting. Then each planted fault in a copy of the scripts must turn the named
# case red.
# shellcheck disable=SC2016 # The jq and sed commands hold the text of variables.
set -euo pipefail

self=$(cd "$(dirname "$0")" && pwd)/$(basename "$0")
scripts=${SCRIPTS:-$(dirname "$self")}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cases=0
red=0
base=repos/artyomsv/scrivener

same() { # title, expected, actual
  cases=$((cases + 1))
  if [[ $2 == "$3" ]]; then
    echo "ok   $1"
  else
    red=$((red + 1))
    printf 'FAIL %s\n  expected: %s\n  actual:   %s\n' "$1" "$2" "$3"
  fi
}

# shellcheck source=ci/planted-faults.sh
. "$(dirname "$self")/planted-faults.sh"

# Refuses every call that is not a GET. A path without an answer is an HTTP 403. The error of a
# real gh could hold a token, so this one always does.
make_gh() {
  mkdir "$work/bin"
  cat >"$work/bin/gh" <<'END'
#!/usr/bin/env bash
echo "$*" >>"$FAKE/calls"
if [[ $* == --version ]]; then
  cat "$FAKE/version"
elif [[ $# -eq 6 && "$1 $2 $3 $4 $5" == "api --hostname github.com --method GET" ]]; then
  file=$FAKE/answers/${6//[^A-Za-z0-9]/_}
  if [[ -f $file ]]; then exec cat "$file"; fi
  echo "gh: TEST-refused $GH_TOKEN (HTTP 403)" >&2
  exit 1
else
  exit 99
fi
END
  chmod +x "$work/bin/gh"
}

answer() { # path after the repository. The content comes from standard input
  local path=$base$1
  cat >"$work/good/answers/${path//[^A-Za-z0-9]/_}"
}

make_answers() {
  mkdir -p "$work/good/answers"
  echo "gh version 2.107.0 (1970-01-01)" >"$work/good/version"
  answer "" <<<'{"default_branch": "master", "pull_request_creation_policy": "collaborators_only"}'
  answer "/rulesets?includes_parents=true&per_page=100" <<<'[{"id": 1}, {"id": 2}, {"id": 3}]'
  answer /rulesets/1 <<'END'
{"target": "branch", "enforcement": "active", "bypass_actors": [],
  "conditions": {"ref_name": {"include": ["~DEFAULT_BRANCH"], "exclude": []}},
  "rules": [{"type": "deletion"}, {"type": "non_fast_forward"}, {"type": "required_linear_history"},
    {"type": "pull_request", "parameters": {"allowed_merge_methods": ["squash"], "required_review_thread_resolution": true}},
    {"type": "required_status_checks", "parameters": {"required_status_checks": [
      {"context": "TEST gate", "integration_id": 15368}, {"context": "TEST-only", "integration_id": 15368}]}}]}
END
  answer /rulesets/2 <<'END'
{"target": "tag", "enforcement": "active", "bypass_actors": [],
  "conditions": {"ref_name": {"include": ["refs/tags/v*"], "exclude": []}},
  "rules": [{"type": "deletion"}, {"type": "update"}]}
END
  answer /rulesets/3 <<'END'
{"target": "tag", "enforcement": "active",
  "bypass_actors": [{"actor_type": "RepositoryRole", "actor_id": 5, "bypass_mode": "always"}],
  "conditions": {"ref_name": {"include": ["refs/tags/v*"], "exclude": []}}, "rules": [{"type": "creation"}]}
END
  answer /actions/permissions <<<'{"enabled": true, "allowed_actions": "selected", "sha_pinning_required": true}'
  answer /actions/permissions/selected-actions <<<'{"github_owned_allowed": true, "verified_allowed": false, "patterns_allowed": ["gradle/actions/*"]}'
  answer /actions/permissions/workflow <<<'{"default_workflow_permissions": "read", "can_approve_pull_request_reviews": false}'
  answer /actions/permissions/fork-pr-contributor-approval <<<'{"approval_policy": "all_external_contributors"}'
  answer "/environments?per_page=100" <<'END'
{"environments": [
  {"name": "release", "can_admins_bypass": false, "deployment_branch_policy": {"custom_branch_policies": true},
    "protection_rules": [{"type": "required_reviewers", "reviewers": [{"type": "User", "reviewer": {"login": "artyomsv"}}]}]},
  {"name": "ai-quality", "can_admins_bypass": false, "deployment_branch_policy": {"custom_branch_policies": true},
    "protection_rules": [{"type": "required_reviewers", "reviewers": [{"type": "User", "reviewer": {"login": "artyomsv"}}]}]}]}
END
  answer "/environments/release/deployment-branch-policies?per_page=100" <<<'{"branch_policies": [{"name": "v*", "type": "tag"}]}'
  answer "/environments/ai-quality/deployment-branch-policies?per_page=100" <<<'{"branch_policies": [{"name": "master", "type": "branch"}]}'
}

make_workflows() {
  mkdir -p "$work/kit/ci" "$work/kit/.github/workflows"
  cp "$scripts/repo-settings-check.sh" "$scripts/repo-settings.expected" "$scripts/repo-settings.jq" "$work/kit/ci"
  cd "$work/kit/.github/workflows"
  printf 'on:\n  pull_request:\njobs:\n  TEST-a:\n    name: TEST-no-gate\n  gate:\n    name: "TEST gate" # TEST\n' >TEST-several.yml
  printf 'on: [push, pull_request]\njobs:\n  TEST-only:\n    steps: []\n' >TEST-one.yml
  printf 'on:\n  push:\n  # pull_request:\njobs:\n  TEST-push:\n    steps: []\n' >TEST-push.yml
  printf 'on: workflow_dispatch\njobs:\n  TEST-release:\n    steps: []\n' >release.yml
  cp release.yml ai-quality.yml
}

run() { # mode. Sets $code and writes the log
  code=0
  FAKE=$work/now PATH=$work/bin:$PATH GH_TOKEN=TEST-token "$work/kit/ci/repo-settings-check.sh" "$@" \
    >"$work/log" 2>&1 || code=$?
  cat "$work/now/calls" >>"$work/all-calls" 2>/dev/null || true
  cat "$work/log" >>"$work/all-logs"
}
fresh() {
  rm -rf "$work/now"
  cp -R "$work/good" "$work/now"
}
edit() { # path after the repository, jq filter
  local path=$base$1 file
  file=$work/now/answers/${path//[^A-Za-z0-9]/_}
  jq "$2" "$file" >"$work/edited"
  cp "$work/edited" "$file"
}
result() { # setting: the first word of its line, and the exit code
  local word
  word=$(grep -F -- " $1: " "$work/log" | head -n 1 | cut -d ' ' -f 1) || true
  echo "${word:-nothing} $code"
}

weaker() { # setting, path, jq filter
  fresh
  edit "$2" "$3"
  run B
  same "weaker: $1 ($3)" "WEAKER 1" "$(result "$1")"
}

test_good() {
  fresh
  run B
  same "mode B: all settings are as wanted" "0 0" "$code $(grep -cv '^ok \|^repo-settings: mode B, 0 weaker, 0 not read$' "$work/log")"
  same "mode B: the gate and the only job are required" 2 "$(grep -cE '^ok     Required check "(TEST gate|TEST-only)"$' "$work/log")"
  run A
  same "mode A: all settings are as wanted" 0 "$code"
  same "mode A asks for no pull request" 0 "$(grep -c 'pull request changes\|Required check' "$work/log")"
  run
  same "no mode is refused" 2 "$code"
}

test_rulesets() {
  local first=/rulesets/1 second=/rulesets/2 third=/rulesets/3
  weaker "Nobody deletes master" $first 'del(.rules[0])'
  weaker "No force push to master" $first 'del(.rules[1])'
  weaker "No force push to master" $first '.enforcement = "evaluate"'
  weaker "No force push to master" $first '.conditions.ref_name.include = ["refs/heads/TEST"]'
  weaker "No force push to master" $first '.conditions.ref_name.exclude = ["refs/heads/master"]'
  weaker "The history of master is straight" $first 'del(.rules[2])'
  weaker "Only a pull request changes master" $first 'del(.rules[3])'
  weaker "A merge is always a squash" $first '.rules[3].parameters.allowed_merge_methods += ["merge"]'
  weaker "All review threads are answered" $first '.rules[3].parameters.required_review_thread_resolution = false'
  weaker 'Required check "TEST gate"' $first 'del(.rules[4].parameters.required_status_checks[0])'
  weaker 'Required check "TEST-only"' $first '.rules[4].parameters.required_status_checks[1].integration_id = null'
  weaker "Nobody passes the rules of master" $first '.bypass_actors = [{"actor_type": "RepositoryRole", "actor_id": 5}]'
  weaker "Nobody deletes a tag v*" $second 'del(.rules[0])'
  weaker "Nobody moves a tag v*" $second 'del(.rules[1])'
  weaker "Nobody moves a tag v*" $second '.bypass_actors = [{"actor_type": "RepositoryRole", "actor_id": 5}]'
  weaker "Only administrators make a tag v*" $third '.enforcement = "disabled"'
  weaker "Only administrators make a tag v*" $third '.bypass_actors[0].actor_id = 4'
}

test_other_settings() {
  local rights=/actions/permissions list="/environments?per_page=100"
  weaker "The default branch is master" "" '.default_branch = "TEST"'
  weaker "Pull requests only from collaborators" "" '.pull_request_creation_policy = "all"'
  weaker "Approval for the runs of all outside people" $rights/fork-pr-contributor-approval '.approval_policy = "first_time_contributors"'
  weaker "Only listed foreign actions" $rights '.allowed_actions = "all"'
  weaker "An action needs a full commit ID" $rights '.sha_pinning_required = false'
  weaker "No action only because its maker is verified" $rights/selected-actions '.verified_allowed = true'
  weaker "No other action in the list" $rights/selected-actions '.patterns_allowed += ["TEST/*"]'
  weaker "The default token only reads" $rights/workflow '.default_workflow_permissions = "write"'
  weaker "The default token approves no pull request" $rights/workflow '.can_approve_pull_request_reviews = true'
  weaker "No environment that part 11 does not name" "$list" '.environments += [{"name": "TEST", "can_admins_bypass": false}]'
  weaker "Administrators cannot pass an environment" "$list" '.environments[0].can_admins_bypass = true'
  weaker "Environment release: only tags v*" "/environments/release/deployment-branch-policies?per_page=100" \
    '.branch_policies += [{"name": "master", "type": "branch"}]'
  weaker "Environment release: only tags v*" "$list" '.environments[0].deployment_branch_policy = null'
  weaker "Environment release: only tags v*" "$list" 'del(.environments[0])'
  weaker "Environment release: the owner approves" "$list" '.environments[0].protection_rules = []'
  weaker "Environment ai-quality: only master" "$list" \
    '.environments[1].deployment_branch_policy = {"custom_branch_policies": false, "protected_branches": true}'
  weaker "Environment ai-quality: the owner approves" "$list" \
    '.environments[1].protection_rules[0].reviewers += [{"type": "User", "reviewer": {"login": "TEST"}}]'
}

test_every_row() {
  local modes setting without=""
  while IFS='|' read -r modes setting _; do
    [[ -n $modes && $modes != "#"* ]] || continue
    setting=$(sed -E 's/^ +| +$//g; s/"\$check"/"TEST gate"/' <<<"$setting")
    grep -qF -- "WEAKER $setting: " "$work/all-logs" || without+="$setting. "
  done <"$scripts/repo-settings.expected"
  same "each row has a case with a weaker setting" "" "$without"
}

test_not_read() {
  local file=$work/now/answers/repos_artyomsv_scrivener
  fresh
  rm "${file}_actions_permissions"
  run B
  same "a refused document is a fault" "FAULT 2" "$(result "Only listed foreign actions")"
  same "the reason is printed" 1 "$(grep -c '^FAULT  Only listed foreign actions: cannot be read, HTTP 403' "$work/log")"
  same "a refused document hides no other row" "ok     The default token only reads" "$(grep -F "The default token only reads" "$work/log")"
  fresh
  rm "${file}_rulesets_2"
  run B
  same "one refused ruleset is a fault" "FAULT 2" "$(result "Nobody deletes master")"
  fresh
  edit "" 'del(.pull_request_creation_policy)'
  run B
  same "a value that GitHub does not show is a fault" "FAULT 2" "$(result "Pull requests only from collaborators")"
  fresh
  edit /rulesets/1 'del(.bypass_actors)'
  run B
  same "a hidden list of people is a fault" "FAULT 2" "$(result "Nobody passes the rules of master")"
  fresh
  echo "gh version 2.92.0 (1970-01-01)" >"$work/now/version"
  run B
  same "an old gh is refused before the first call" "2 --version" "$code $(cat "$work/now/calls")"
}

test_workflows() {
  local folder=$work/kit/.github/workflows
  fresh
  edit "/environments?per_page=100" '.environments = []'
  rm "$folder/release.yml" "$folder/ai-quality.yml"
  run B
  same "an environment without its workflow comes later" "later 0" "$(result "Environment release: only tags v*")"
  printf 'on:\n  pull_request:\njobs:\n  TEST-a:\n    steps: []\n  TEST-b:\n    steps: []\n' >"$folder/TEST-bad.yml"
  run B
  same "a workflow with several jobs and no gate" "WEAKER 1" "$(result TEST-bad.yml)"
  test_paths "$folder/TEST-bad.yml"
  rm "${folder:?}"/*
  run B
  same "no workflow with a check is a fault" 2 "$code"
  cp "$(dirname "$self")"/../.github/workflows/{ci,security,images,cluster,official-samples}.yml "$folder"
  run B
  same "the real workflows give their four checks" 4 \
    "$(grep -cE '^WEAKER Required check "(ci|security|images|cluster) gate": ' "$work/log")"
  same "the real workflow with paths gives no check" "skip 1" "$(result official-samples.yml)"
}

test_paths() { # workflow file
  local jobs='jobs:\n  TEST-a:\n    steps: []\n  TEST-b:\n    steps: []\n' key
  for key in paths paths-ignore; do
    printf '%b' "on:\n  push:\n  pull_request:\n    $key:\n      - TEST/**\n$jobs" >"$1"
    run B
    same "a pull request with $key needs no gate" "skip 0" "$(result TEST-bad.yml)"
    printf '%b' "on:\n  pull_request:\n  push:\n    $key:\n      - TEST/**\n$jobs" >"$1"
    run B
    same "a push with $key still needs a gate" "WEAKER 1" "$(result TEST-bad.yml)"
  done
  printf '%b' "on:\n  pull_request: { paths: [TEST/**] }\n$jobs" >"$1"
  run B
  same "paths in one line need no gate" "skip 0" "$(result TEST-bad.yml)"
  printf 'on:\n  pull_request:\n    paths: [TEST/**]\njobs:\n  TEST-paths:\n    steps: []\n' >"$1"
  run B
  same "the only job of a workflow with paths is not required" "0 0" "$code $(grep -c 'Required check "TEST-paths"' "$work/log")"
}

test_calls() {
  same "every call only reads" "" "$(grep -vE '^(--version|api --hostname github\.com --method GET repos/artyomsv/scrivener[^ ]*)$' "$work/all-calls" | sort -u)"
  same "no log shows a token" 0 "$(grep -c TEST-token "$work/all-logs")"
}

plant() { fault_later "$1" find_fault "$@"; } # title of the case that must turn red, file, sed command, more tests that the copy runs

find_fault() { # as for "plant"
  local copy out code=0
  copy=$(mktemp -d "$work/copy.XXXXXX")
  cp "$scripts"/repo-settings* "$copy"
  sed "$3" "$copy/$2" >"$copy/new"
  if cmp -s "$copy/new" "$copy/$2"; then
    echo "the sed command changed nothing in $2"
    return
  fi
  cat "$copy/new" >"$copy/$2" # keeps the file mode
  out=$(SCRIPTS=$copy "$self" "${@:4}" 2>&1) || code=$?
  # The second case shows that the copy still works: a fault that only breaks the script proves nothing.
  if [[ $code -eq 1 ]] && grep -qxF "FAIL $1" <<<"$out" && grep -qxF "ok   mode A asks for no pull request" <<<"$out"; then
    echo found
  else
    echo "not found, exit $code"
  fi
}

make_gh
make_answers
make_workflows
test_good
if [[ $# -gt 0 ]]; then
  for test in "$@"; do "$test"; done
else
  test_rulesets
  test_other_settings
  test_every_row
  test_not_read
  test_workflows
  test_calls
fi
if [[ -z ${SCRIPTS:-} ]]; then
  check=repo-settings-check.sh
  plant "a refused document is a fault" $check 's/ || exit 2$/ || true/' test_not_read
  plant "every call only reads" $check 's/^check_gh$/check_gh; gh api --method PATCH TEST || true/' test_calls
  plant "no log shows a token" $check "s/grep -oE 'HTTP .*error\"/cat \"\$work\/error\"/" test_not_read test_calls
  plant "a hidden list of people is a fault" repo-settings.jq 's/^def bypass_of_master:$/def bypass_of_master: []; def unused:/' test_not_read
  plant "each row has a case with a weaker setting" repo-settings.expected '/^AB | No force push/s/$/\nAB | TEST | TEST | repository | "TEST" | "TEST"/'
  plant "a pull request with paths needs no gate" $check 's/ filtered = 1$/ filtered = 0/' test_workflows
  plant "a push with paths still needs a gate" $check 's/event == "pull_request" && //' test_workflows
  plant "the real workflows give their four checks" $check 's/"gate" in name/"TEST" in name/' test_workflows
  fault_results
fi

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]
