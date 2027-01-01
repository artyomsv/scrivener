#!/usr/bin/env bash
# T-OPS-04: tests the Helm chart without a cluster (part 09, section 14): helm lint, the schemas of
# Kubernetes, and the text that Helm renders. ci/test-cluster.sh starts it on a cluster. Needs bash, curl and jq. First the chart must pass all cases. Then each
# planted fault in a copy of it must turn the named case red, so a case that tests nothing is found. The
# rules of part 09, section 14.6, are listed in ci/chart-rule-cases.sh.
# The planted faults run at the same time, one for each core. Each has its own copy and its own run.
# shellcheck disable=SC2016 # Variables of jq in single quotes.
set -euo pipefail

self=$(cd "$(dirname "$0")" && pwd)/$(basename "$0")
root=$(dirname "$(dirname "$self")")
chart=${CHART:-$root/deploy/helm/docvault}
schemas=$root/deploy/helm/schemas
helm=$("$root/ci/load-tool.sh" helm)
kubeconform=$("$root/ci/load-tool.sh" kubeconform)
yq=$("$root/ci/load-tool.sh" yq)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cases=0
red=0
faults=$work/faults # for fault number n: n.title, n.result and n.log
fault=0
mkdir "$faults"

# shellcheck source=ci/chart-data-cases.sh
. "$root/ci/chart-data-cases.sh"
# shellcheck source=ci/chart-job-cases.sh
. "$root/ci/chart-job-cases.sh"
# shellcheck source=ci/chart-release-cases.sh
. "$root/ci/chart-release-cases.sh"
# shellcheck source=ci/chart-rule-cases.sh
. "$root/ci/chart-rule-cases.sh"

same() { # title, expected, actual
  cases=$((cases + 1))
  echo "$1" >>"$work/titles"
  if [[ $2 == "$3" ]]; then
    echo "ok   $1"
  else
    red=$((red + 1))
    printf 'FAIL %s\n  expected: %s\n  actual:   %s\n' "$1" "$2" "$3"
  fi
}

ends() { # command... Its messages are shown when it is red
  local code=0
  "$@" >"$work/out" 2>&1 || code=$?
  if [[ $code -ne 0 ]]; then cat "$work/out" >&2; fi
  echo "exit $code"
}

digest=sha256:$(printf '0%.0s' {1..64})

# A release gives the images, so the examples do not have them. One file is easier to change for a case.
make_values() {
  local with_release='.release = load(strenv(release))'
  release=$release "$yq" "$with_release" "$chart/examples/production.yaml" >"$work/values.yaml"
  release=$release "$yq" "$with_release" "$chart/examples/test-cluster.yaml" >"$work/bundled.yaml"
}

# The pod of a CronJob lies one step deeper than all others. Here it moves up, so each question finds it.
render_objects() { # file with values, name of the files
  render "$1" >"$work/$2-rendered.yaml"
  "$yq" --output-format json --indent 0 '.' "$work/$2-rendered.yaml" | jq --slurp 'map(select(. != null)
      | if .kind == "CronJob" then .spec.template = .spec.jobTemplate.spec.template | del(.spec.jobTemplate.spec.template) else . end)' \
    >"$work/$2.json"
}

render() { # file with values
  "$helm" template test "$chart" --namespace test-other --values "$1"
}

ask() { # question for jq about the list of all objects
  jq --raw-output "$1" "$work/${objects:-production}.json" | paste -sd ' ' -
}

test_tools() {
  same "helm lint finds nothing" "exit 0" "$(ends "$helm" lint "$chart" --strict --values "$work/values.yaml")"
  same "helm lint finds nothing with the bundled services" "exit 0" \
    "$(ends "$helm" lint "$chart" --strict --values "$work/bundled.yaml")"
  same "the schemas are the files that came" "exit 0" "$(cd "$schemas" && ends sha256sum --check SHA256SUMS)"
  same "each object has the form of Kubernetes" "exit 0" \
    "$(ends "$kubeconform" -strict -kubernetes-version 1.30.14 \
      -schema-location "$schemas/{{ .ResourceKind }}{{ .KindSuffix }}.json" "$work/production-rendered.yaml" "$work/bundled-rendered.yaml")"
}

test_namespaces() {
  local name
  same "three namespaces, each restricted" "test=restricted test-data=restricted test-sandbox=restricted" \
    "$(ask '.[] | select(.kind == "Namespace")
      | "\(.metadata.name)=\(.metadata.labels["pod-security.kubernetes.io/enforce"])"')"
  same "helm uninstall keeps the namespaces" "keep keep keep" \
    "$(ask '.[] | select(.kind == "Namespace") | .metadata.annotations["helm.sh/resource-policy"]')"
  for name in test test-data test-sandbox; do
    same "default-deny in $name" '{"podSelector":{},"policyTypes":["Ingress","Egress"]}' \
      "$(ask ".[] | select(.kind == \"NetworkPolicy\" and .metadata.name == \"default-deny\"
        and .metadata.namespace == \"$name\") | .spec | tojson")"
  done
  same "each other object names its namespace" "test test-data test-sandbox" \
    "$(ask '[.[] | select(.kind != "Namespace") | .metadata.namespace // "none"] | unique[]')"
}

# One line per container, so a new container without a setting is seen too.
settings() {
  ask '[.[] | .spec.template?.spec? | select(. != null) | . as $pod
      | ((.initContainers // []) + .containers)[] | . as $box
      | ($pod.volumes[] | select(.name == ($box.volumeMounts[] | select(.mountPath == "/tmp").name))) as $tmp
      | "\(.name) token=\($pod.automountServiceAccountToken) links=\($pod.enableServiceLinks)"
        + " root=\($pod.securityContext.runAsNonRoot) seccomp=\($pod.securityContext.seccompProfile.type)"
        + " grow=\(.securityContext.allowPrivilegeEscalation)"
        + " read-only=\(.securityContext.readOnlyRootFilesystem)"
        + " drop=\(.securityContext.capabilities.drop | tojson)"
        + " tmp=\($tmp.emptyDir.medium)/\($tmp.emptyDir.sizeLimit)"] | sort[]'
}

# A setting of a container wins over the one of its pod, and "add" gives a dropped right back.
security_names() {
  ask '[.[] | .spec.template?.spec? | select(. != null) | ((.initContainers // []) + .containers)[]
      | .securityContext | .. | objects | keys[]] | unique[]'
}

node_parts() {
  ask '.[] | .metadata.name as $name | [.. | objects | keys[]]
      | map(select(IN("hostPath", "hostNetwork", "hostPID", "hostIPC", "hostPort", "privileged")))[] | "\($name) \(.)"'
}

memory() {
  ask '[.[] | .spec.template?.spec? | select(. != null) | ((.initContainers // []) + .containers)[]
      | "\(.name)=\(.resources.requests.memory)/\(.resources.limits.memory)"] | sort[]'
}

services() {
  ask '[.[] | select(.kind == "Service")
      | "\(.metadata.name)=\([.spec.ports[].port | tostring] | join(","))\(.spec.type // "")"] | sort[]'
}

test_pods() {
  local good='token=false links=false root=true seccomp=RuntimeDefault grow=false read-only=true drop=["ALL"] tmp=Memory/64Mi'
  same "the fixed settings of every container" \
    "backup $good backup-request $good log-clean $good migrate $good vault-service $good web $good" "$(settings)"
  same "no container has another security setting" "allowPrivilegeEscalation capabilities drop readOnlyRootFilesystem" \
    "$(security_names)"
  same "nothing of the node is in a pod" "" "$(node_parts)"
  same "vault-service runs once, and the old pod ends first" "1 Recreate 60" \
    "$(ask '.[] | select(.kind == "Deployment" and .metadata.name == "vault-service")
      | "\(.spec.replicas) \(.spec.strategy.type) \(.spec.template.spec.terminationGracePeriodSeconds)"')"
  same "memory: request = limit" \
    "backup-request=512Mi/512Mi backup=512Mi/512Mi log-clean=128Mi/128Mi migrate=4Gi/4Gi vault-service=4Gi/4Gi web=128Mi/128Mi" "$(memory)"
  same "the probes of vault-service ask port 9000 with TLS" \
    "HTTPS:9000/q/health/started HTTPS:9000/q/health/ready HTTPS:9000/q/health/live" \
    "$(ask '.[] | .spec.template?.spec?.containers[]? | select(.name == "vault-service")
      | .startupProbe, .readinessProbe, .livenessProbe | .httpGet | "\(.scheme):\(.port)\(.path)"')"
  same "one red answer does not take vault-service away" "10 5 3" \
    "$(ask '.[] | .spec.template?.spec?.containers[]? | select(.name == "vault-service")
      | .readinessProbe | .periodSeconds, .timeoutSeconds, .failureThreshold')"
  same "a Service has only port 8443, inside the cluster" "vault-service=8443 web-proxy=8443 web=8443" \
    "$(services)"
}

# "who" gives each container that mounts a volume with the Secret.
who() { # name of the Secret
  ask ".[] | .spec.template?.spec? | select(. != null) | . as \$pod
    | ((.initContainers // [] | map(. + {first: true})) + .containers)[] | . as \$box
    | \$pod.volumes[] | select(.name | IN(\$box.volumeMounts[].name))
    | select([.. | strings] | index(\"$1\")) | \"\(\$box.name)\(if \$box.first then \":init\" else \"\" end)\""
}
named() { # name of the Secret
  ask "[.. | strings | select(. == \"$1\")] | length"
}

test_secrets() {
  local storage='.[] | select(.kind == "Deployment") | .. | objects | select(.name? | strings | startswith("DOCVAULT_STORAGE_")) | .value'
  same "the migration secret is only in the init container" "migrate:init, named 1 times" \
    "$(who docvault-db-migrate), named $(named docvault-db-migrate) times"
  same "the password of docvault_app is only in vault-service" "vault-service, named 1 times" \
    "$(who docvault-db-app), named $(named docvault-db-app) times"
  same "the corpus key is only in vault-service" "vault-service, named 1 times" \
    "$(who docvault-corpus-signing-key), named $(named docvault-corpus-signing-key) times"
  same "vault-service knows the file of the corpus key" "/run/secrets/corpus_signing_key corpus_signing_key" \
    "$(ask '(.. | objects | select(.name? == "DOCVAULT_CORPUS_SIGNING_KEY") | .value),
      (.. | objects | select(.secret?.name? == "docvault-corpus-signing-key") | .secret.items[].path)')"
  same "the S3 key app is only in vault-service" "vault-service, named 1 times" \
    "$(who docvault-s3-app), named $(named docvault-s3-app) times"
  same "vault-service knows its storage" "https://s3.invalid us-east-1 app /run/secrets/s3_app vault control" \
    "$(ask "$storage")"
  same "vault-service knows the CA of its storage" \
    "https://s3.test-data.svc.cluster.local:8333 us-east-1 /run/secrets/storage_ca app /run/secrets/s3_app vault control" \
    "$(objects=bundled ask "$storage")"
  same "the storage gives its files under the names that vault-service knows" "s3_app storage_ca" \
    "$(objects=bundled ask '.[] | select(.kind == "Deployment") | .. | objects
      | select(.secret?.name? | IN("docvault-s3-app", "docvault-storage-ca")) | .secret.items[].path')"
  same "the login secret is only in vault-service" "vault-service, named 1 times" \
    "$(who docvault-login-client), named $(named docvault-login-client) times"
  same "vault-service knows the files of the login" "/run/secrets/login_ca login_ca /run/secrets/oidc_web oidc_web" \
    "$(ask '(.. | objects | select(.name? == "DOCVAULT_LOGIN_CA") | .value),
      (.. | objects | select(.secret?.name? == "docvault-login-ca") | .secret.items[].path),
      (.. | objects | select(.name? == "DOCVAULT_LOGIN_SECRET_FILE") | .value),
      (.. | objects | select(.secret?.name? == "docvault-login-client") | .secret.items[].path)')"
  same "the secret for the end of a login is only in vault-service" "vault-service, named 1 times" \
    "$(who docvault-accounts-client), named $(named docvault-accounts-client) times"
  same "vault-service knows the file for the end of a login" "/run/secrets/oidc_accounts oidc_accounts" \
    "$(ask '(.. | objects | select(.name? == "DOCVAULT_ACCOUNTS_SECRET_FILE") | .value),
      (.. | objects | select(.secret?.name? == "docvault-accounts-client") | .secret.items[].path)')"
  same "the key of web is only in web" "web, named 1 times" "$(who docvault-web-tls), named $(named docvault-web-tls) times"
  same "the chart makes no Secret, and a stage has no bundled service" \
    "ConfigMap CronJob Deployment Namespace NetworkPolicy Service" "$(ask '[.[].kind] | unique[]')"
}

test_names() {
  same "vault-service knows its address for the browser" "https://app.invalid" \
    "$(ask '.. | objects | select(.name? == "DOCVAULT_PUBLIC_ORIGIN") | .value')"
  same "vault-service knows the realm" "https://id.invalid/realms/docvault" \
    "$(ask '.. | objects | select(.name? == "DOCVAULT_LOGIN_URL") | .value')"
  same "Keycloak and vault-service have the same address of the login" \
    "https://keycloak.test-data.svc.cluster.local:8444 https://keycloak.test-data.svc.cluster.local:8444/realms/docvault" \
    "$(objects=bundled ask '[.. | objects | select(.name? | IN("KC_HOSTNAME", "DOCVAULT_LOGIN_URL")) | .value] | sort[]')"
  "$yq" '.publicPort = 8443' "$work/values.yaml" >"$work/port.yaml"
  render "$work/port.yaml" >"$work/port-rendered.yaml"
  same "an address with a port" "https://app.invalid:8443 app.invalid:8443" \
    "$(grep -oE '(https://)?app\.invalid:8443' "$work/port-rendered.yaml" | LC_ALL=C sort -ru | paste -sd ' ' -)"
}

refused() { # text of the message, change of the values for yq
  local out
  "$yq" "$2" "$work/values.yaml" >"$work/bad.yaml"
  if out=$(render "$work/bad.yaml" 2>&1); then
    echo "rendered"
  elif grep -qF -- "$1" <<<"$out"; then
    echo "refused"
  else
    echo "another fault: $out"
  fi
}

test_values() {
  local name required
  same "no other number of replicas: 0" refused "$(refused /vaultService/replicas '.vaultService.replicas = 0')"
  same "no other number of replicas: 2" refused "$(refused /vaultService/replicas '.vaultService.replicas = 2')"
  same "a wrong name of a value" refused "$(refused TEST-name '.["TEST-name"] = 1')"
  same "no realm without https" refused "$(refused /login/url '.login.url = "http://id.invalid/realms/docvault"')"
  # keycloak-realm.sh refuses the same names, and then Keycloak would not start.
  # shellcheck disable=SC2016 # A name with this text, no variable.
  for name in 'TEST"' "TEST\\" 'TEST<' 'TEST>' 'TEST&' 'TEST{' 'TEST}' 'TEST$' 'TEST@' $'TEST\nTEST' "$(printf 'TEST%.0s' {1..16})"; do
    same "no name of the app such as ${name@Q}" refused "$(bad_name=$name refused /brand/name '.brand.name = strenv(bad_name)')"
  done
  same "a value of a secret has no field" refused "$(refused password '.secrets.password = "TEST-word"')"

  required="database.host ingress login.url publicHost secrets.corpusSigningKey secrets.databaseApp secrets.databaseCa"
  required+=" secrets.databaseMigrate secrets.databaseWorker secrets.loginCa secrets.loginClient secrets.accountsClient secrets.serviceCa secrets.vaultServiceTls secrets.webTls"
  required+=" release release.manifestVersion release.version release.commit release.images"
  required+=" secrets.databaseBackup secrets.databaseKeycloakBackup secrets.databaseLogClean secrets.storageBackupRead secrets.storageApp"
  required+=" secrets.storageBackupStatus secrets.backupPlace secrets.backupRecipient"
  required+=" storage.endpoint storage.provider storage.backupReadKeyId storage.backupStatusKeyId storage.region storage.appKeyId"
  required+=" backup.endpoint backup.provider backup.keyId backup.bucket backup.controlBucket"
  # "brand.name" and "bundled.enabled" have a default.
  # shellcheck disable=SC2086 # One word for each value.
  same "the list of required values is complete" \
    "$(printf '%s\n' brand.name bundled.enabled $required | LC_ALL=C sort | paste -sd ' ' -)" \
    "$(jq --raw-output '[.required[], (.properties | to_entries[] | .key as $key | .value.required[]? | "\($key).\(.)")]
      | sort[]' "$chart/values.schema.json" | paste -sd ' ' -)"
  for name in $required; do
    same "without the value $name" refused "$(refused "'${name##*.}'" "del(.$name)")"
  done
}

# Starts one run. It waits only while each core has one. planted_faults reads the results.
plant() { # title of the case that must turn red, file, sed command
  fault=$((fault + 1))
  echo "$1" >"$faults/$fault.title"
  while [[ $(jobs -rp | wc -l) -ge $(nproc) ]]; do wait -n || true; done
  run_fault "$faults/$fault" "$@" >"$faults/$fault.log" 2>&1 </dev/null &
}

run_fault() { # its files, title, file, sed command. Writes the word "found", or what is wrong
  local copy=$1/docvault out code=0
  mkdir "$1"
  cp -R "$chart" "$copy"
  sed "$4" "$chart/$3" >"$copy/$3"
  if cmp -s "$chart/$3" "$copy/$3"; then
    echo "the sed command changed nothing in $3" >"$1.result"
    return
  fi
  out=$(CHART=$copy "$self" 2>&1) || code=$?
  if [[ $code -eq 1 ]] && grep -qxF "FAIL $2" <<<"$out"; then
    echo found >"$1.result"
  else
    tail -n 5 <<<"$out"
    echo "not found, exit $code" >"$1.result"
  fi
}

# In the order of the list. A run that died has no result, and this is red.
planted_faults() {
  local n result
  wait
  for ((n = 1; n <= fault; n++)); do
    result=$(cat "$faults/$n.result" 2>/dev/null) || result="the run ended without a result"
    same "planted fault: $(<"$faults/$n.title")" found "$result"
    if [[ $result != found ]]; then cat "$faults/$n.log" >&2; fi
  done
  fault=0
}

# In a subshell, so its red cases do not count.
test_plant() {
  local name=templates/web.yaml title="the key of web is only in web" found
  found=$(
    faults=$work/plant-test
    fault=0
    mkdir "$faults"
    plant "$title" "$name" 's/^apiVersion/# TEST\n&/'
    plant "$title" "$name" 's/TEST-nothing//'
    # shellcheck disable=SC2329 # plant calls it.
    run_fault() { exit 1; }
    plant "$title" "$name" 's/^apiVersion/# TEST\n&/'
    # Not in a pipe: there, "wait" does not know the runs.
    planted_faults >"$faults/out" 2>/dev/null
    sed -n 's/^  actual:   //p' "$faults/out" | paste -sd '|' -
  )
  same "a fault that nobody finds, one that changes nothing, and a run that dies are red" \
    "not found, exit 0|the sed command changed nothing in $name|the run ended without a result" "$found"
}

test_example
make_values
render_objects "$work/values.yaml" production
render_objects "$work/bundled.yaml" bundled
test_tools
test_namespaces
test_pods
test_secrets
test_jobs
test_names
test_rules
test_release
test_values
test_same_as_local
test_bundled
test_network
if [[ -z ${CHART:-} ]]; then
  helpers=templates/_helpers.tpl
  service=templates/vault-service.yaml
  settings="the fixed settings of every container"
  plant "helm lint finds nothing" templates/web.yaml 's/"web-proxy"/"web_proxy"/'
  plant "each object has the form of Kubernetes" "$service" 's/terminationGracePeriodSeconds: 60/&\n      TEST-field: 0/'
  plant "three namespaces, each restricted" templates/namespaces.yaml 's/enforce: restricted/enforce: baseline/'
  plant "helm uninstall keeps the namespaces" templates/namespaces.yaml 's/resource-policy: keep/resource-policy: TEST/'
  plant "default-deny in test-data" templates/namespaces.yaml 's/^  policyTypes: .*/  policyTypes: [Ingress]/'
  plant "each other object names its namespace" "$helpers" '/^namespace:/d'
  plant "$settings" "$helpers" 's/^automountServiceAccountToken: false/automountServiceAccountToken: true/'
  plant "$settings" "$helpers" '/^enableServiceLinks/d'
  plant "$settings" "$helpers" '/runAsNonRoot/d'
  plant "$settings" "$helpers" 's/type: RuntimeDefault/type: Unconfined/'
  plant "$settings" "$helpers" '/allowPrivilegeEscalation/d'
  plant "$settings" "$helpers" '/readOnlyRootFilesystem/d'
  plant "$settings" "$helpers" 's/drop: \[ALL\]/drop: [NET_RAW]/'
  plant "$settings" "$helpers" '/medium: Memory/d'
  plant "no container has another security setting" "$helpers" 's/^    drop: \[ALL\]/&\n    add: [NET_RAW]/'
  plant "no container has another security setting" "$helpers" 's/^  allowPrivilegeEscalation: false/&\n  runAsNonRoot: false/'
  plant "nothing of the node is in a pod" "$helpers" 's/^automountServiceAccountToken: false/&\nhostPID: true/'
  plant "vault-service runs once, and the old pod ends first" "$service" 's/type: Recreate/type: RollingUpdate/'
  plant "memory: request = limit" "$service" '/^  requests:/,/memory/d'
  plant "the probes of vault-service ask port 9000 with TLS" "$service" 's|/q/health/live|/q/health/ready|'
  plant "one red answer does not take vault-service away" "$service" 's/failureThreshold: 3$/failureThreshold: 1/'
  plant "a Service has only port 8443, inside the cluster" "$service" 's/^    - port: 8443/&\n    - port: 9000/'
  plant "the migration secret is only in the init container" "$service" 's/secrets.databaseWorker/secrets.databaseMigrate/'
  plant "the password of docvault_app is only in vault-service" "$service" 's/secrets.databaseMigrate/secrets.databaseApp/'
  plant "the corpus key is only in vault-service" "$service" 's/secrets.databaseMigrate/secrets.corpusSigningKey/'
  plant "vault-service knows the file of the corpus key" "$service" '/DOCVAULT_CORPUS_SIGNING_KEY/,+1d'
  plant "the S3 key app is only in vault-service" "$service" 's/secrets.databaseMigrate/secrets.storageApp/'
  plant "vault-service knows its storage" "$service" '/DOCVAULT_STORAGE_REGION/,+1d'
  plant "vault-service knows the CA of its storage" "$service" 's|value: /run/secrets/storage_ca|value: /run/secrets/tls_ca|'
  plant "the storage gives its files under the names that vault-service knows" "$service" 's/"s3_app"/"TEST"/'
  plant "the login secret is only in vault-service" "$service" 's/secrets.databaseMigrate/secrets.loginClient/'
  plant "vault-service knows the files of the login" "$service" '/DOCVAULT_LOGIN_CA/,+1d'
  plant "vault-service knows the files of the login" "$service" 's/path: oidc_web/path: TEST/'
  plant "the secret for the end of a login is only in vault-service" "$service" 's/secrets.databaseMigrate/secrets.accountsClient/'
  plant "vault-service knows the file for the end of a login" "$service" '/DOCVAULT_ACCOUNTS_SECRET_FILE/,+1d'
  plant "vault-service knows the file for the end of a login" "$service" 's/"oidc_accounts"/"TEST"/'
  plant "vault-service knows the realm" "$service" '/DOCVAULT_LOGIN_URL/,+1d'
  plant "the key of web is only in web" "$service" 's/secrets.vaultServiceTls/secrets.webTls/'
  plant "the chart makes no Secret, and a stage has no bundled service" templates/web.yaml '1i apiVersion: v1\nkind: Secret\nmetadata: { name: test, namespace: test }\n---'
  plant "an address with a port" "$helpers" 's/ne (int .Values.publicPort) 443/false/'
  plant "no other number of replicas: 2" values.schema.json 's/"const": 1/"type": "integer", "minimum": 1/'
  plant "no other number of replicas: 0" values.schema.json 's/"const": 1/"type": "integer", "maximum": 1/'
  plant "a wrong name of a value" values.schema.json '0,/"additionalProperties": false/s//"additionalProperties": true/'
  plant "no name of the app such as 'TEST<'" values.schema.json 's/<>&{}/\&{}/'
  plant "no name of the app such as '$(printf 'TEST%.0s' {1..16})'" values.schema.json '/"maxLength": 60/d'
  plant "no realm without https" values.schema.json 's|\^https://|^https?://|'
  plant "without the value login.url" values.schema.json 's/"required": \["url"\]/"required": []/'
  plant "without the value publicHost" values.schema.json 's/"required": \["publicHost", /"required": [/'
  plant "Keycloak and vault-service have the same address of the login" templates/bundled-keycloak.yaml 's/docvault.loginOrigin/docvault.publicHostPort/'
  plant_data_faults
  plant_job_faults
  plant_release_faults
  plant_rule_faults
  planted_faults
  test_plant
  test_rule_list
fi

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]
