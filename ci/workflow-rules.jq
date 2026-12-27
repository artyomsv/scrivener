# The rules of part 09, section 5.1 that actionlint and zizmor do not have or can be told to ignore.
# Input: one workflow or action as JSON. Output: one line "<rule>: <text>" for each finding.
# Nothing can switch these rules off. ci/workflow-lint.sh runs them.

def names: if type == "object" then keys[] elif type == "array" then .[] else . end | tostring;

# The label of a machine that GitHub owns. The variable is rule 10 of part 11, section 3.
def hosted:
  type == "string"
  and (. == "${{ vars.CI_RUNNER || 'ubuntu-24.04' }}" or test("^(ubuntu|windows|macos)-[0-9][0-9a-z.-]*$"));

# All labels of a job, also from its matrix. null: the label cannot be known here.
def labels:
  (.strategy.matrix? // {}) as $matrix
  | .["runs-on"]
  | if type == "string" and test("^\\$\\{\\{ *matrix\\.[A-Za-z0-9_-]+ *\\}\\}$") then
      capture("matrix\\.(?<key>[A-Za-z0-9_-]+)").key as $key
      | if ($matrix | type) != "object" then null
        # An expression instead of a list can hold any label.
        elif any($matrix[$key], $matrix.include; . != null and type != "array") then null
        else [($matrix[$key] // [])[], (($matrix.include // [])[] | if type == "object" then select(has($key)) | .[$key] else null end)]
        | if . == [] then null else .[] end end
    elif type == "array" and . != [] then .[]
    else . end;

( .on? | names
  | select(IN("pull_request_target", "workflow_run", "issue_comment", "discussion_comment",
      "pull_request_review_comment"))
  | "trigger is not permitted: \(.)" ),

( .jobs? | objects | to_entries[]
  | .key as $job | .value | objects | select(has("uses") | not)
  | labels | select(hosted | not)
  | "runner is not one of GitHub: \(tojson) in job \($job)" ),

( .jobs? | objects | to_entries[] | .key as $job | .value | objects
  | (.container?, (.services? | objects | .[])) | objects | select(has("credentials"))
  | "login to a registry is not permitted: credentials in job \($job)" ),

( .. | objects | .uses? | strings | select(startswith("$/") | not)
  | select(test("^[A-Za-z0-9_.-]+/[A-Za-z0-9_./-]+@([0-9a-f]{40}|[0-9a-f]{64})$") | not)
  | "action has no full commit ID: \(tojson)" ),

( .. | objects | select(.uses? | strings | ascii_downcase | startswith("actions/checkout@"))
  | select(([.with? | objects | .["persist-credentials"] | tostring] | first) != "false")
  | "checkout without persist-credentials: false: \(.uses | tojson)" ),

# GitHub ignores upper and lower case in an expression. ci/base-check.sh may know the name of the base.
( walk(if type == "object" and .run? == "ci/base-check.sh \"$BASE_NAME\" HEAD \"$HEAD\""
      and (.env? | type) == "object" and .env.BASE_NAME == "${{ github.event.pull_request.base.ref }}"
    then del(.env.BASE_NAME) else . end)
  | .. | strings
  | select(test("\\bbase\\b['\"\\s]*\\]?\\s*(\\.|\\[)[\\s'\"]*(sha|ref)\\b|\\b(github_)?base_ref\\b"; "i"))
  | "compares with the base of the pull request, use refs/remotes/origin/master: \(tojson)" ),

# Git takes a tag "origin/master" before the branch.
( .. | strings | select(test("(?<!refs/remotes/)\\borigin/"; "i"))
  | "short name of a branch, use refs/remotes/origin/: \(tojson)" ),

( .. | objects | .run? | strings | split("\n")[] | select(contains("${{"))
  | "expression inside run, use env: \(tojson)" )
