# Functions for the rows of ci/repo-settings.expected. Each one reads one answer of the GitHub API.
# null means: GitHub did not show the value, so the row is a fault and never a pass.
# Variables: $check, $owner, and $files, the names of all workflow files.

def master: ["~ALL", "~DEFAULT_BRANCH", "refs/heads/master"];
def tags: ["~ALL", "refs/tags/v*"];

# All rulesets that are on for the target. An exclusion could be our branch, so it does not count.
def active($target; $refs):
  .[] | select(.target == $target and .enforcement == "active")
  | select(.conditions.ref_name | .exclude == [] and any(.include[]; IN($refs[])));
def rule($target; $refs; $type):
  active($target; $refs) | .bypass_actors as $bypass | .rules[] | select(.type == $type)
  | {bypass: $bypass, parameters};

# Role 5 is the administrator of a repository. Here it is only the owner.
def actor:
  if .actor_type == "RepositoryRole" and .actor_id == 5 then "administrators"
  else "\(.actor_type) \(.actor_id)" end;

def on_master($type): if any(rule("branch"; master; $type); true) then "on" else "missing" end;
def bypass_of_master:
  [active("branch"; master) | .bypass_actors]
  | if . == [] then "there is no rule" elif any(.[]; . == null) then null
    else [.[][] | actor] | unique end;
def merge_methods:
  [rule("branch"; master; "pull_request").parameters.allowed_merge_methods]
  | if . == [] then "missing" else min_by(length) end;
def threads_answered:
  [rule("branch"; master; "pull_request").parameters.required_review_thread_resolution]
  | if any(.[]; . == true) then "on" elif any(.[]; . == null) then null else "off" end;
# 15368 is GitHub Actions. Without it any app can report a green check with this name.
def required_check:
  [rule("branch"; master; "required_status_checks").parameters.required_status_checks[] | select(.context == $check)]
  | if . == [] then "missing" elif any(.[]; .integration_id == 15368) then "on"
    else "not only from GitHub Actions" end;

def on_tags($type):
  [rule("tag"; tags; $type).bypass]
  | if . == [] then "missing" elif any(.[]; . == []) then "on" elif any(.[]; . == null) then null
    else "on, but not for everybody" end;
def makers_of_tags:
  [rule("tag"; tags; "creation").bypass]
  | if . == [] then "everybody who can write" elif any(.[]; . == null) then null
    else min_by(length) | map(actor) end;

def other_environments($known): [.environments[].name] - $known;
def environments_with_bypass: [.environments[] | select(.can_admins_bypass != false) | .name];
# GitHub makes a missing environment without any rule when a workflow first uses it. So it must exist
# as soon as its workflow does.
def environment($name; $file; read):
  [.environments[] | select(.name == $name)]
  | if . != [] then .[0] | read elif ($files | index($file)) then "missing" else "later" end;
def places($name; $file):
  environment($name; $file;
    if .deployment_branch_policy == null then "every branch and tag"
    elif .deployment_branch_policy.custom_branch_policies != true then "protected branches"
    else [.places[] | "\(.type) \(.name)"] end);
def approval($name; $file):
  environment($name; $file;
    [.protection_rules[] | select(.type == "required_reviewers") | .reviewers[]
      | if .type == "User" and .reviewer.login == $owner then "the owner" else "\(.type) \(.reviewer.login // .reviewer.slug)" end]);
