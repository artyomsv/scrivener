#!/usr/bin/env bash
# The rules of the chart that need an own case, and the list of all (part 09, section 14.6).
# ci/test-chart.sh reads this file and has the functions that it uses.
# shellcheck disable=SC2016 # Variables of jq in single quotes.
# shellcheck disable=SC2154 # Variables that both files use.
set -euo pipefail

# The case of each rule. Each one needs a planted fault too. "|" stands between two cases of one rule.
chart_rules=(
  "every image has a digest|the images are those of release.json|release: no digest 'latest'"
  "the fixed settings of every container"
  "default-deny in test-data"
  "vault-service runs once, and the old pod ends first"
  "no pod has an API token or an account of its own"
  "nobody gets a right in the cluster"
  "the migration secret is only in the init container|the Secret docvault-s3-backup is only in the two backup jobs"
  "no secret value is in the output"
  "bundled: a Service has only the port of its program, inside the cluster"
  "nothing of the node is in a pod"
  "without the value publicHost"
  "the example of a stage has no bundled service"
  "three namespaces, each restricted"
  "nothing opens the TLS before web"
  "each object has its component and the commit"
  "a new version alone changes no pod|vault-service reads the version from a folder, so it can change"
  "each pod has the pull secret, and without one none|with a registry for the copies, each image comes from there"
  "no object is a hook of Helm"
)

# Before the first render, because Helm refuses a stage with half of the bundled services.
test_example() {
  same "the example of a stage has no bundled service" false \
    "$("$yq" eval-all 'select(fileIndex == 0) * select(fileIndex == 1) | .bundled.enabled' "$chart/values.yaml" "$chart/examples/production.yaml")"
}

both() { # question for jq. The answers for a stage and for the bundled services
  echo "$(ask "$1") | $(objects=bundled ask "$1")"
}

test_rules() {
  local kinds='[.[] | select(.kind | test($pattern)) | "\(.kind)/\(.metadata.name)"] | unique[]'
  same "every image has a digest" " | " \
    "$(both '.. | objects | .image? // empty | select(test("^[^@]+@sha256:[0-9a-f]{64}$") | not)')"
  same "no pod has an API token or an account of its own" "false | false" \
    "$(both '[.[] | .spec.template?.spec? | select(. != null)
      | .automountServiceAccountToken, .serviceAccountName // empty, .serviceAccount // empty,
        (.volumes[] | .projected?.sources[]? | select(.serviceAccountToken) | "token")] | unique[]')"
  # The runner is the first one that gets a Role. Then this case compares it with part 04, section 16.4.
  same "nobody gets a right in the cluster" " | " "$(both "\"Role|ServiceAccount\" as \$pattern | $kinds")"
  # A Secret, a value from one, a variable with a secret name that is no file, or a password in an address.
  same "no secret value is in the output" " | " \
    "$(both '[(.[] | select(.kind == "Secret") | "Secret \(.metadata.name)"),
      (.. | objects | select(.secretKeyRef? or .secretRef?) | "value from a Secret"),
      (.. | objects | select(.name? and (.value? | type) == "string")
        | select((.name | test("PASSWORD|SECRET|TOKEN|KEY$")) and (.value | startswith("/run/secrets/") | not)
          or (.value | test("://[^/]*@"))) | .name)] | unique[]')"
  same "nothing opens the TLS before web" " | " "$(both "\"Ingress|Gateway|Route\" as \$pattern | $kinds")"
}

# At the end of the good run. The file "titles" has all cases of this run.
test_rule_list() {
  local number=0 rule title titles
  for rule in "${chart_rules[@]}"; do
    number=$((number + 1))
    IFS='|' read -ra titles <<<"$rule"
    for title in "${titles[@]}"; do
      same "rule $number has a case and a planted fault: $title" "yes yes" \
        "$(grep -qxF "$title" "$work/titles" && echo yes || echo no) $(grep -qxF "planted fault: $title" "$work/titles" && echo yes || echo no)"
    done
  done
  same "the list has the rules of part 09, section 14.6" "$number" \
    "$(sed -n '/^### 14.6 /,/^### 14.7 /p' "$root/docs/spec/09-build-deploy-operate.md" | grep -cE '^\| [0-9]+ \|')"
}

# The object stands in web.yaml, before the first one.
plant_object() { # title of the case, apiVersion, kind
  plant "$1" templates/web.yaml "1i apiVersion: $2\nkind: $3\nmetadata: { name: test, namespace: test }\n---"
}

plant_rule_faults() {
  local service=templates/vault-service.yaml
  plant "the example of a stage has no bundled service" examples/production.yaml '$a bundled: { enabled: true }'
  plant "every image has a digest" templates/bundled-db-init.yaml 's|image: .*|image: test.example/ops-tools:1.0|'
  plant "no pod has an API token or an account of its own" templates/_helpers.tpl \
    's/^automountServiceAccountToken: false/automountServiceAccountToken: true/'
  plant "no pod has an API token or an account of its own" "$service" 's/terminationGracePeriodSeconds: 60/&\n      serviceAccountName: test/'
  plant_object "nobody gets a right in the cluster" rbac.authorization.k8s.io/v1 ClusterRoleBinding
  plant "no secret value is in the output" "$service" 's|value: /run/secrets/oidc_web|value: TEST-word|'
  plant "no secret value is in the output" "$service" 's|jdbc:postgresql://|&TEST-user:TEST-word@|'
  plant_object "no secret value is in the output" v1 Secret
  plant_object "nothing opens the TLS before web" networking.k8s.io/v1 Ingress
  plant "three namespaces, each restricted" templates/namespaces.yaml 's/"-sandbox"/""/'
}
