# The rules of ci/private-mode-check.sh. Output: one line "ok", "later" or "RED" for each point.
#
# $rows     the text of ci/required-checks
# $scripts  the files in ci/ that can be started, one per line
# $workflows, $actions  [{"file": <path>, "content": <the YAML as JSON>}]

# Actions that only bring files or programs and take reports away. They decide about nothing. Any
# other action of GitHub can be a check that ends when the repository becomes private.
def helpers: ["actions/checkout", "actions/setup-java", "actions/setup-node", "actions/setup-python",
  "actions/cache", "actions/cache/restore", "actions/cache/save", "actions/upload-artifact",
  "actions/download-artifact", "gradle/actions/setup-gradle"];

def starts_on($event): .content.on
  | if type == "object" then has($event) elif type == "array" then index([$event]) != null else . == $event end;

def shown_name: .value.name // .key;
def jobs: .content.jobs // {} | to_entries[];
def steps: .value.steps // [] | .[];
def scripts_in_run: [.run? | strings | scan("(?<![A-Za-z0-9_./-])(?:\\./)?(ci/[A-Za-z0-9_/-]+\\.(?:sh|mjs))")[0]];

# Foreign actions of a list of steps, also those inside of our own actions.
def foreign_actions:
  .uses? | strings
  | if startswith("$/") then ltrimstr("$/") as $folder
      | [$actions[] | select(.file | IN($folder + "/action.yml", $folder + "/action.yaml"))]
      | if . == [] then $folder else .[].content.runs.steps[]? | foreign_actions end
    else split("@")[0] end;

def faults_of_job($scripts):
  . as $job
  | ([steps | scripts_in_run[]] | unique) as $used
  | (select(.value.uses != null) | "calls another workflow"),
    (select($used == []) | "runs no script in ci/"),
    ($used - $scripts | .[] | "starts \(.), which is no program in Git"),
    ([steps | foreign_actions] | unique - helpers | .[] | "uses \(.), which can be a function of GitHub")
  | "the job \($job.key) \(.)";

($scripts | split("\n") - [""]) as $scripts
| [ $rows | split("\n")[] | rtrimstr("\r") | select(test("^#|^ *$") | not)
    | split("|") | map(gsub("^ +| +$"; ""))
    | if length == 4 and all(.[]; . != "") then {check: .[0], file: ".github/workflows/\(.[1])", script: .[3]}
      else error("a row of ci/required-checks is not complete") end ] as $rows
| if $rows == [] then error("ci/required-checks is empty") else . end
| ( # A gate that nobody wrote into the list.
    $workflows[] | select(starts_on("pull_request")) | .file as $file
    | jobs | shown_name | select(test(" gate$"; "i")) as $name
    | select(any($rows[]; .check == $name and .file == $file) | not)
    | "RED  \($name): no row in ci/required-checks for \($file)" ),
  ( $rows[] as $row
    | [$workflows[] | select(.file == $row.file)][0]
    | if . == null then "later  \($row.check): \($row.file) does not exist yet"
      else
        [ (select(starts_on("pull_request") | not) | "the workflow does not start on a pull request"),
          ([jobs | select(shown_name == $row.check)]
            | if length != 1 then "\(length) jobs have this name"
              else .[0] | select([steps | scripts_in_run[]] | index([$row.script]) == null)
                | "its job does not start \($row.script)" end),
          (jobs | faults_of_job($scripts)) ]
        | if . == [] then "ok   \($row.check): each job has its script in ci/"
          else .[] | "RED  \($row.check): \(.)" end
      end )
