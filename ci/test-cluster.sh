#!/usr/bin/env bash
# T-OPS-04: tries the network rules of the chart (part 09, section 15) on a cluster of kind, and then
# installs the chart there with its bundled services, gives it a new release and runs its jobs. The
# network plugin is Calico.
# Only for a computer that nobody else uses: it switches swap and core dumps off, as a node must have it
# (part 09, section 14.7). Needs Linux with Docker, sudo, bash, curl, jq, openssl and the images of
# ci/build.sh. It prints no secret.
# shellcheck disable=SC2016 # Texts for the shell in a pod and variables of jq in single quotes.
# shellcheck disable=SC2329 # must, answer and wait_for call functions by their name.
set -euo pipefail

root=$(cd "$(dirname "$0")/.." && pwd)
chart=$root/deploy/helm/docvault
kind=$("$root/ci/load-tool.sh" kind)
kubectl=$("$root/ci/load-tool.sh" kubectl)
helm=$("$root/ci/load-tool.sh" helm)
yq=$("$root/ci/load-tool.sh" yq)
work=$(mktemp -d)
cluster=docvault-test
export KUBECONFIG=$work/kubeconfig
forward=""
holder=""
cases=0
red=0

clean_up() {
  if [[ -n $forward ]]; then kill "$forward" 2>/dev/null || true; fi
  "$kind" delete cluster --name "$cluster" >/dev/null 2>&1 || true
  rm -rf "$work"
}
trap clean_up EXIT

same() { # title, expected, actual
  cases=$((cases + 1))
  if [[ $2 == "$3" ]]; then
    echo "ok   $1"
  else
    red=$((red + 1))
    printf 'FAIL %s\n  expected: %s\n  actual:   %s\n' "$1" "$2" "$3"
  fi
}

finish() {
  echo "$cases cases, $red red"
  [[ $cases -gt 0 && $red -eq 0 ]] || exit 1
  exit 0
}

show_state() {
  "$kubectl" get pods --all-namespaces --output wide
  "$kubectl" get events --all-namespaces --field-selector type=Warning | tail -n 40
  local name
  for name in statefulset/postgres statefulset/s3 statefulset/keycloak job/db-init-1; do
    echo "--- $name"
    "$kubectl" --namespace test-data logs "$name" --all-containers --tail 30 || true
  done
  for name in deployment/vault-service deployment/web; do
    echo "--- $name"
    "$kubectl" --namespace test logs "$name" --all-containers --tail 30 || true
  done
  for name in test-backup test-backup-request test-log-clean; do
    echo "--- job/$name"
    "$kubectl" --namespace test logs "job/$name" --tail 30 || true
  done
} >&2

must() { # title, command... Nothing after it can work without it
  local title=$1 code=0
  shift
  "$@" >"$work/out" 2>&1 || code=$?
  if [[ $code -ne 0 ]]; then
    tail -n 20 "$work/out" >&2
    show_state || true
  fi
  same "$title" "exit 0" "exit $code"
  [[ $code -eq 0 ]] || finish
}

wait_for() { # seconds, command that ends with 0 when it is there
  local end=$((SECONDS + $1))
  shift
  until "$@"; do
    if [[ $SECONDS -ge $end ]]; then return 1; fi
    sleep 1
  done
}

image() { awk -v name="$1" '$1 == name { print $3 }' "$root/deploy/images.lock"; }

# Prints each line with an image that has no digest, and ends with 0 when there is one. An image can also be the
# first word of an entry in a list.
images_without_digest() { grep -E '^ *(- +)?image: ' | grep -vE '@sha256:[0-9a-f]{64}$'; }

finds_images_without_digest() {
  local good found
  good=test.example/test@sha256:$(printf '%064d' 0)
  found=$(printf '%s\n' "  image: $good" "  - image: $good" '  image: TEST:1' '  - image: TEST:2' | images_without_digest | xargs) || return 1
  [[ $found == "image: TEST:1 - image: TEST:2" ]] && ! images_without_digest <<<"  - image: $good"
}

# The objects of Calico with the digests of deploy/images.lock. Its tags could be other images tomorrow.
# The file is in the repository, because its server did not always answer.
calico() { # file
  local hash objects name row repository version
  hash=$(awk '$1 == "calico" { print $2 }' "$root/ci/tools.lock")
  if [[ $(sha256sum <"$1") != "$hash "* ]]; then
    echo "the file of Calico is not the one of ci/tools.lock" >&2
    return 1
  fi
  objects=$(<"$1")
  for name in calico calico-node calico-cni-plugins; do
    row=$(awk -v name="$name" '$1 == name { print $2, $3 }' "$root/deploy/images.lock")
    read -r version row <<<"$row"
    repository=${row%@*}
    objects=${objects//"image: $repository:v$version"/"image: $row"}
  done
  if images_without_digest <<<"$objects" >&2; then
    echo "an image of Calico has no digest, or deploy/images.lock has another version" >&2
    return 1
  fi
  echo "$objects"
}

refuses_changed_calico() {
  { cat "$root/ci/calico.yaml" && echo "# TEST"; } >"$work/changed.yaml"
  ! calico "$work/changed.yaml"
}

# Two computers: a rule never stops a pod on the way to its own node, and the API is on the other one.
start_cluster() {
  sudo swapoff --all
  echo "this machine: core pattern '$(core_pattern)'"
  "$root/ci/foreign-images.sh" kind-node
  "$kind" create cluster --name "$cluster" --image "$(image kind-node)" --config - <<'YAML'
kind: Cluster
apiVersion: kind.x-k8s.io/v1alpha4
nodes: [{ role: control-plane }, { role: worker }]
networking: { disableDefaultCNI: true, podSubnet: 192.168.0.0/16 }
# The file of the node has version 2, so this is the old name of the part. containerd reads the folder at each load.
containerdConfigPatches:
  - |-
    [plugins."io.containerd.grpc.v1.cri".registry]
      config_path = "/etc/containerd/certs.d"
YAML
  # The nodes load the other images themselves, so they need the second source too.
  local node first="s|registry-1.docker.io|127.0.0.1:1|" second="s|mirror.gcr.io|127.0.0.1:2|"
  must "planted fault: without an open source the worker loads nothing" \
    loads_nothing "$cluster-worker" "$first; $second"
  must "the worker loads from the second source when the first one is closed" \
    loads "$cluster-worker" "$first"
  for node in control-plane worker; do
    must "the $node knows both sources of images" name_sources "$cluster-$node" ""
  done
  must "planted fault: a changed file of Calico is refused" refuses_changed_calico
  must "planted fault: an image without a digest is found, also in a list" finds_images_without_digest
  calico "$root/ci/calico.yaml" >"$work/calico.yaml"
  must "the cluster takes Calico" "$kubectl" create --filename "$work/calico.yaml"
  must "Calico runs on each node" "$kubectl" --namespace kube-system rollout status daemonset/calico-node --timeout 300s
  must "the nodes are ready" "$kubectl" wait --for condition=Ready nodes --all --timeout 120s
  # Its pods start only when a node is ready. Before that, no place finds a name.
  must "the name server of the cluster runs" "$kubectl" --namespace kube-system rollout status deployment/coredns --timeout 120s
  # The nodes share the kernel of this machine, and their start sets this value to "core". So it comes last.
  echo "with the nodes: core pattern '$(core_pattern)'"
  sudo sysctl --quiet --write 'kernel.core_pattern=|/bin/false'
}

name_sources() { # name of a node, sed command that changes the rule for a test
  "$root/ci/foreign-images.sh" --node | sed "$2" |
    docker exec --interactive "$1" sh -c 'mkdir -p "$0" && cat >"$0/hosts.toml" && cat "$0/hosts.toml"' \
      /etc/containerd/certs.d/docker.io
}

# The way of the kubelet, with a small image that the node does not have yet.
loads() { # name of a node, sed command
  name_sources "$@" || return 1
  docker exec "$1" crictl pull "$(image alpine)"
}

loads_nothing() { # name of a node, sed command
  local answer code=0
  answer=$(loads "$@" 2>&1) || code=$?
  echo "$answer"
  [[ $code -ne 0 && $answer == *"connection refused"* ]]
}

core_pattern() { cat /proc/sys/kernel/core_pattern; }

# Prints the name with the digest. No registry has our image, so the worker gets this name for it.
load_image() { # name
  local ctr=(docker exec --interactive "$cluster-worker" ctr --namespace k8s.io images) name=docker.io/library/$1 digest
  docker save "$1:local" | "${ctr[@]}" import - >/dev/null
  digest=$("${ctr[@]}" ls "name==$name:local" | awk 'NR == 2 { print $3 }')
  [[ $digest =~ ^sha256:[0-9a-f]{64}$ ]] || return 1
  "${ctr[@]}" tag "$name:local" "$name@$digest" >/dev/null
  echo "$name@$digest"
}

make_values() {
  local name image images="$work/images"
  for name in vault-service web ops-tools; do
    image=$(load_image "$name")
    jq --null-input --arg name "$name" --arg image "$image" \
      '{name: $name, repository: ($image | split("@")[0]), digest: ($image | split("@")[1])}'
  done >"$images"
  jq --slurpfile images "$images" '{release: (.images = $images)}' "$root/ci/chart-release.json" >"$work/release.json"
  "$yq" eval-all 'select(fileIndex == 0) * select(fileIndex == 1)' "$chart/examples/test-cluster.yaml" "$work/release.json" \
    >"$work/values.yaml"
}

# --- The network rules, with small pods in the place of the services

places=(paths/web paths/vault-service paths/backup paths/log-clean paths/other paths-data/postgres paths-data/s3 paths-data/keycloak
  paths-data/db-init paths-data/other paths-sandbox/other ingress/other other/other)
ports=(5432 8333 8443 8444 9000)
declare -A addresses

listen='for port in "$@"; do
  while :; do openssl s_server -quiet -www -nocert -accept "$port" </dev/null >/dev/null 2>&1; sleep 0.2; done &
done
wait'
listens='for port in "$@"; do (exec 3<>"/dev/tcp/127.0.0.1/$port") || exit 1; done'

# Prints the name of each target that answers. A closed path gives no answer at all, so each try has a limit.
try='for target in "$@"; do
  address=${target#*=}
  { timeout 4 bash -c "exec 3<>/dev/tcp/${address%:*}/${address##*:}" 2>/dev/null && echo "${target%%=*}"; } &
done
{ timeout 4 getent hosts kubernetes.default.svc.cluster.local >/dev/null && echo kube-system/kube-dns:53; } &
wait'

# The name of the release is "paths", so the rules are those of the chart and the services are not there.
render_paths() { # kind of the objects
  "$helm" template paths "$chart" --namespace test-helm --values "$work/values.yaml" |
    "$yq" "select(.kind == \"$1\")"
}

make_place() { # namespace/component
  jq --null-input --arg namespace "${1%/*}" --arg name "${1#*/}" --arg image "$(image postgres)" \
    --arg listen "$listen" --arg listens "$listens" '{
    apiVersion: "v1", kind: "Pod",
    metadata: {name: $name, namespace: $namespace,
      labels: {"app.kubernetes.io/instance": "paths", "app.kubernetes.io/component": $name}},
    spec: {automountServiceAccountToken: false, enableServiceLinks: false, terminationGracePeriodSeconds: 0,
      securityContext: {runAsNonRoot: true, runAsUser: 999, seccompProfile: {type: "RuntimeDefault"}},
      containers: [{name: "test", image: $image, command: (["bash", "-c", $listen, "test"] + $ARGS.positional),
        securityContext: {allowPrivilegeEscalation: false, capabilities: {drop: ["ALL"]}},
        readinessProbe: {periodSeconds: 1, exec: {command: (["bash", "-c", $listens, "test"] + $ARGS.positional)}}}]}
  }' --args "${ports[@]}"
}

make_places() {
  local place
  render_paths Namespace | "$kubectl" apply --filename -
  "$kubectl" create namespace ingress
  "$kubectl" create namespace other
  for place in "${places[@]}"; do make_place "$place"; done |
    jq --slurp '{apiVersion: "v1", kind: "List", items: .}' | "$kubectl" apply --filename -
  for place in "${places[@]}"; do
    "$kubectl" --namespace "${place%/*}" wait --for condition=Ready "pod/${place#*/}" --timeout 180s || return 1
  done
}

find_addresses() {
  local place
  for place in "${places[@]}"; do
    addresses[$place]=$("$kubectl" --namespace "${place%/*}" get pod "${place#*/}" --output jsonpath='{.status.podIP}')
  done
  addresses["cluster/api"]=$("$kubectl" get node "$cluster-control-plane" \
    --output jsonpath='{.status.addresses[?(@.type=="InternalIP")].address}')
  addresses["internet/any"]=$(getent ahostsv4 github.com | awk 'NR == 1 { print $1 }')
}

targets_of() { # place. Each name of a target, but not the place itself
  local place port
  for place in "${places[@]}"; do
    for port in "${ports[@]}"; do
      if [[ $place != "$1" ]]; then echo "$place:$port"; fi
    done
  done
  printf '%s\n' cluster/api:6443 internet/any:443
}

open_from() { # place. One line for each target that answers
  local target targets=()
  while IFS= read -r target; do
    targets+=("$target=${addresses[${target%:*}]}:${target##*:}")
  done < <(targets_of "$1")
  "$kubectl" --namespace "${1%/*}" exec "${1#*/}" -- bash -c "$try" test "${targets[@]}" | sed "s|^|$1 > |"
}

# One place after the other: a crowd of new connections could be too much for the network plugin, and
# then it lets them pass.
open_paths() {
  local place
  for place in "${places[@]}"; do open_from "$place"; done | LC_ALL=C sort
}

all_paths() { # place...
  local place
  for place in "$@"; do { targets_of "$place" && echo kube-system/kube-dns:53; } | sed "s|^|$place > |"; done | LC_ALL=C sort
}

# The paths of the chart. The two namespaces outside have no rule for what goes out: they show that a
# target still answers, so a broken test does not look like a safe network.
permitted_paths() {
  {
    sed '/^#/d; s/test\//paths\//g; s/test-data\//paths-data\//g; s/^ingress\/\*/ingress\/other/' "$root/ci/chart-paths.txt"
    all_paths ingress/other other/other | grep -v ' > paths'
  } | LC_ALL=C sort
}

difference() { diff "$1" "$2" | grep '^[<>]' || true; } # file with the expected lines, file

count() { grep -cE "$1" "$2" || true; } # pattern, file

# A pod that cannot try anything shows no closed path, so then each of these is wrong.
is_closed() {
  local open
  open=$(open_from paths/other) && [[ -z $open ]]
}
reaches() { # place, target
  local open
  open=$(open_from "$1") && grep -qxF "$1 > $2" <<<"$open"
}
reaches_not() { # place, target
  local open
  open=$(open_from "$1") && ! grep -qxF "$1 > $2" <<<"$open"
}

answer() { if "$@"; then echo yes; else echo no; fi; }

test_paths() {
  must "the pods for the network rules start" make_places
  find_addresses
  all_paths "${places[@]}" >"$work/all"
  open_paths >"$work/open"
  same "without a rule, each place reaches each other place, the API and the internet" "" "$(difference "$work/all" "$work/open")"

  render_paths NetworkPolicy >"$work/rules.yaml"
  must "the cluster takes the network rules" "$kubectl" apply --filename "$work/rules.yaml"
  same "the network of the cluster enforces the rules" yes "$(answer wait_for 60 is_closed)"
  permitted_paths >"$work/permitted"
  open_paths >"$work/rest"
  same "with the rules, only the permitted paths are open" "" "$(difference "$work/permitted" "$work/rest")"
  same "vault-service reached the internet, and the rules stop it" "1 0" \
    "$(count '^paths/vault-service > internet' "$work/open") $(count '^paths/vault-service > internet' "$work/rest")"
  same "the ports 8444 and 9000 of vault-service were open, and the rules close them for all" "24 0" \
    "$(count ' > paths/vault-service:(8444|9000)$' "$work/open") $(count ' > paths/vault-service:(8444|9000)$' "$work/rest")"
}

# A changed rule must change what the test sees.
test_path_faults() {
  "$kubectl" --namespace paths delete networkpolicy web-to-vault-service-in >/dev/null
  same "planted fault: a missing rule closes its path" yes \
    "$(answer wait_for 60 reaches_not paths/web paths/vault-service:8443)"
  "$kubectl" apply --filename - >/dev/null <<'YAML'
apiVersion: networking.k8s.io/v1
kind: NetworkPolicy
metadata: { name: test-too-wide, namespace: paths }
spec:
  podSelector: { matchLabels: { app.kubernetes.io/component: vault-service } }
  policyTypes: [Egress]
  egress: [{}]
YAML
  same "planted fault: a rule that is too wide opens the internet" yes \
    "$(answer wait_for 60 reaches paths/vault-service internet/any:443)"
  "$kubectl" delete namespace paths paths-data paths-sandbox other --wait=false >/dev/null
}

# --- The whole chart

files=$work/bundled # the content of the Secret of the bundled services

certificate() { # name of the files, host, folder
  cat >"$work/service.cnf" <<CNF
[req]
distinguished_name = dn
x509_extensions = service
prompt = no
[dn]
CN = TEST-$1
[service]
basicConstraints = critical, CA:FALSE
keyUsage = critical, digitalSignature
extendedKeyUsage = serverAuth
subjectAltName = DNS:$2
CNF
  openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:P-256 -nodes -config "$work/service.cnf" -days 2 \
    -CA "$files/tls_ca" -CAkey "$work/ca.key" -keyout "$3/tls_$1_key" -out "$3/tls_$1_crt" 2>/dev/null
}

make_files() {
  local name
  mkdir "$files" "$work/app"
  for name in db_superuser db_migrate db_app db_worker db_logclean db_backup db_keycloak db_keycloak_backup \
    s3_admin s3_app s3_backup s3_backup_read s3_backup_status keycloak_admin oidc_web oidc_runner oidc_accounts; do
    printf 'TEST-%s' "$(openssl rand -hex 32)" >"$files/$name"
  done
  openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:P-256 -nodes -subj /CN=TEST-ca -days 2 \
    -keyout "$work/ca.key" -out "$files/tls_ca" 2>/dev/null
  for name in postgres s3 keycloak; do certificate "$name" "$name.test-data.svc.cluster.local" "$files"; done
  for name in vault-service web; do certificate "$name" "$name.test.svc.cluster.local" "$work/app"; done
  openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 -out "$work/app/key" 2>/dev/null
  { cat "$work/app/key" && openssl pkey -in "$work/app/key" -pubout; } >"$work/app/key.pem"
  # Nobody opens these dumps, so only the public half is kept.
  docker run --rm --network none ops-tools:local age-keygen 2>/dev/null | grep '^# public key: ' |
    grep -oE 'age1[0-9a-z]+' >"$work/app/recipient"
}

secret() { # namespace, name, key=file...
  local namespace=$1 name=$2 words=()
  shift 2
  while [[ $# -gt 0 ]]; do
    words+=("--from-file=$1")
    shift
  done
  "$kubectl" --namespace "$namespace" create secret generic "$name" "${words[@]}" >/dev/null
}

make_app_secrets() {
  local name
  for name in migrate app worker logclean backup; do secret test "docvault-db-$name" "password=$files/db_$name"; done
  secret test docvault-db-keycloak-backup "password=$files/db_keycloak_backup"
  for name in app backup backup_read backup_status; do secret test "docvault-s3-${name//_/-}" "secret=$files/s3_$name"; done
  secret test docvault-backup-recipient "recipient=$work/app/recipient"
  for name in db login service storage; do secret test "docvault-$name-ca" "ca.crt=$files/tls_ca"; done
  secret test docvault-login-client "secret=$files/oidc_web"
  secret test docvault-accounts-client "secret=$files/oidc_accounts"
  secret test docvault-corpus-signing-key "key.pem=$work/app/key.pem"
  for name in vault-service web; do
    secret test "docvault-$name-tls" "tls.crt=$work/app/tls_${name}_crt" "tls.key=$work/app/tls_${name}_key"
  done
}

becomes_ready() { # namespace, workload
  must "$2 becomes ready" "$kubectl" --namespace "$1" rollout status "$2" --timeout 300s
}

# The Secrets come after the namespaces, and the chart makes these. vault-service starts last, so it does
# not wait for the next try after a missing storage.
test_install() {
  make_files
  must "the chart installs" "$helm" install test "$chart" --namespace test-helm --create-namespace --values "$work/values.yaml"
  secret test-data docvault-bundled "$files"
  becomes_ready test-data statefulset/postgres
  # ci/exceptions/foreign-images.yaml counts on it: only as root the image starts its helper program gosu. This
  # gives the user 999 to process 1, so the user of a new process counts too: it is the one of the start.
  same "PostgreSQL never runs as root: process 1 and the start" "Uid: 999 999 999 999" \
    "$("$kubectl" --namespace test-data exec statefulset/postgres --container postgres -- \
      grep -h '^Uid:' /proc/1/status /proc/self/status | sort -u | tr '\t' ' ')"
  becomes_ready test-data statefulset/s3
  must "db-init makes the databases and buckets" \
    "$kubectl" --namespace test-data wait --for condition=Complete job/db-init-1 --timeout 300s
  becomes_ready test-data statefulset/keycloak
  make_app_secrets
  same "the node drops core dumps" '|/bin/false' "$(docker exec "$cluster-worker" cat /proc/sys/kernel/core_pattern)"
  "$kubectl" --namespace test delete pods --all >/dev/null
  becomes_ready test deployment/vault-service
  becomes_ready test deployment/web
}

# Prints "open" or "closed", and nothing if the pod could not try. The image has no bash.
service_path() { # host:port
  "$kubectl" --namespace test exec deployment/vault-service --container vault-service -- sh -c \
    'if timeout 4 openssl s_client -connect "$1" </dev/null 2>&1 | grep -q "^CONNECTED"; then echo open; else echo closed; fi' \
    sh "$1" || true
}
service_path_is() { [[ $(service_path "$1") == "$2" ]]; } # host:port, "open" or "closed"

page() { # path. The status, and where it leads without the question
  curl --silent --max-time 20 --retry 5 --retry-delay 2 --retry-all-errors --cacert "$files/tls_ca" --output "$work/page" \
    --connect-to "web.test.svc.cluster.local:8443:127.0.0.1:18443" --write-out '%{http_code} %{redirect_url}' \
    "https://web.test.svc.cluster.local:8443$1" | sed 's/?.*//'
}

test_app() {
  local database=postgres.test-data.svc.cluster.local:5432 internet=${addresses["internet/any"]}:443
  same "the running vault-service reaches its database and not the internet" "open closed" \
    "$(service_path "$database") $(service_path "$internet")"
  "$kubectl" --namespace test port-forward service/web 18443:8443 >"$work/forward" 2>&1 &
  forward=$!
  same "web shows the start page" "200 " "$(page /)"
  same "a login leads through web and vault-service to Keycloak" \
    "302 https://keycloak.test-data.svc.cluster.local:8444/realms/docvault/protocol/openid-connect/auth" \
    "$(page /api/auth/login)"

  must "the chart installs again" "$helm" upgrade test "$chart" --namespace test-helm --values "$work/values.yaml"
  must "db-init runs again" \
    "$kubectl" --namespace test-data wait --for condition=Complete job/db-init-2 --timeout 300s
  becomes_ready test deployment/vault-service

}

test_app_fault() {
  local database=postgres.test-data.svc.cluster.local:5432
  same "the running vault-service still reaches its database" open "$(service_path "$database")"
  "$kubectl" --namespace test-data delete networkpolicy vault-service-to-postgres-in >/dev/null
  same "planted fault: without its rule, the running vault-service does not reach its database" yes \
    "$(answer wait_for 60 service_path_is "$database" closed)"
}

# --- A new release (part 11, section 11.4)

version() { curl --silent --max-time 10 --cacert "$files/tls_ca" --connect-to "web.test.svc.cluster.local:8443:127.0.0.1:18443" \
  https://web.test.svc.cluster.local:8443/api/public-config | jq --raw-output .version; }
version_is() { [[ $(version) == "$1" ]]; } # version

app_pods() { # component...
  local component
  for component in "$@"; do
    "$kubectl" --namespace test get pods --selector "app.kubernetes.io/component=$component" --output json |
      jq --raw-output '.items[] | "\(.metadata.name) \([.status.containerStatuses[].restartCount] | add)"'
  done
}

# The chart has no runner yet, so an object of the test has its label.
render_next() {
  "$yq" '.release.version = "0.0.2" | .release.commit = (.release.commit | sub("^0123456789ab", "ba9876543210"))' \
    "$work/values.yaml" >"$work/next-values.yaml"
  "$helm" template test "$chart" --namespace test-helm --values "$work/next-values.yaml"
  cat <<'YAML'
---
apiVersion: v1
kind: ConfigMap
metadata:
  name: test-runner
  namespace: test-sandbox
  labels: { app.kubernetes.io/instance: test, app.kubernetes.io/component: sandbox-runner }
YAML
}

apply_stage() { # words for the choice of the component
  "$kubectl" apply --server-side --force-conflicts --filename "$work/next.yaml" --selector "app.kubernetes.io/component$1"
}
has_runner() { "$kubectl" --namespace test-sandbox get configmap test-runner >/dev/null 2>&1; }

# Objects of the chart without the new commit
old_objects() {
  "$kubectl" get namespaces,configmaps,services,deployments,statefulsets,cronjobs,networkpolicies --all-namespaces \
    --selector 'app.kubernetes.io/instance=test,app.kubernetes.io/component!=sandbox-runner' --output json |
    jq --raw-output '.items | if length == 0 then "nothing found" else .[] end
      | if type == "string" then . elif .metadata.labels["docvault/commit"] != "ba9876543210" then "\(.kind)/\(.metadata.name)" else empty end'
}

test_release() {
  local before start
  same "the app shows the version of release.json" 0.0.1 "$(version)"
  before=$(app_pods vault-service web)
  render_next >"$work/next.yaml"
  must "all without the runner is applied" apply_stage '!=sandbox-runner'
  start=$SECONDS
  same "this stage left the runner out" no "$(answer has_runner)"
  same "each object has the new commit" "" "$(old_objects)"
  same "a running pod shows the new version" yes "$(answer wait_for 300 version_is 0.0.2)"
  echo "time until a running pod showed the new version: $((SECONDS - start)) s"
  same "a new version alone restarted no pod of the app" "$before" "$(app_pods vault-service web)"
  must "the runner is applied last" apply_stage '=sandbox-runner'
  same "now the runner is there" yes "$(answer has_runner)"

  before=$(app_pods web)
  "$kubectl" --namespace test patch deployment web --patch \
    '{"spec": {"template": {"metadata": {"labels": {"docvault/commit": "ba9876543210"}}}}}' >/dev/null
  becomes_ready test deployment/web
  same "planted fault: the commit in the template of a pod starts a new pod" yes \
    "$([[ $(app_pods web) != "$before" ]] && echo yes || echo no)"
}

# --- The jobs. Their own time does not come during the test, or they wait like all others.

sql() { # SQL. As the superuser, over the network name
  "$kubectl" --namespace test-data exec statefulset/postgres --container postgres -- bash -c \
    'PGPASSWORD=$(cat /run/secrets/db_superuser) exec psql -X -q -w -At -c "$1" "host=postgres.test-data.svc.cluster.local \
      hostaddr=127.0.0.1 user=postgres dbname=docvault sslmode=verify-full sslrootcert=/run/secrets/tls_ca"' psql "$1"
}

start_job() { # name of the CronJob. The job gets "test-" before it
  "$kubectl" --namespace test create job "test-$1" --from="cronjob/$1"
}
job_ends() { # name of the job
  "$kubectl" --namespace test wait --for condition=Complete "job/$1" --timeout 300s
}
job_says() { "$kubectl" --namespace test logs "job/$1"; } # name of the job

# A dump reads each table. So a locked one holds the daily backup open until the test frees it, on a fast
# and on a slow machine.
hold_dump() {
  sql "CREATE SCHEMA test_hold CREATE TABLE held (id int)"
  sql "BEGIN; LOCK TABLE test_hold.held; SELECT pg_sleep(900) /* test_hold */" >/dev/null 2>&1 &
  holder=$!
  wait_for 30 locks 1 true
}
locks() { # number, "true" for a lock that somebody has or "false" for one that somebody waits for
  [[ $(sql "SELECT count(*) FROM pg_locks WHERE relation = 'test_hold.held'::regclass AND granted = $2") == "$1" ]]
}
free_dump() {
  sql "SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE query LIKE '%/* test_hold */' AND pid <> pg_backend_pid()" >/dev/null
  wait "$holder" || true
  sql "DROP SCHEMA test_hold CASCADE"
}

# When the only container of a job started and ended, in seconds
job_time() { # name of the job, startedAt or finishedAt
  "$kubectl" --namespace test get pods --selector "job-name=$1" --output json |
    jq --raw-output ".items[0].status.containerStatuses[0].state.terminated.$2 | fromdate"
}
overlap() { # name of the job that started first, name of the other one
  if [[ $(job_time "$2" startedAt) -lt $(job_time "$1" finishedAt) ]]; then echo together; else echo "one after the other"; fi
}

test_log_clean() {
  local lines="SELECT string_agg(action, ' ' ORDER BY action) FROM audit.access_log WHERE action LIKE 'TEST%'"
  sql "INSERT INTO audit.access_log (log_user_id, action, at) VALUES
    (gen_random_uuid(), 'TEST_OLD', now() - interval '12 months 1 day'), (gen_random_uuid(), 'TEST_YOUNG', now() - interval '11 months')"
  same "the access log has an old and a young line" "TEST_OLD TEST_YOUNG" "$(sql "$lines")"
  must "the job log-clean starts" start_job log-clean
  must "the job log-clean ends well" job_ends test-log-clean
  same "log-clean deleted only the old line" "log-clean.sh: deleted 1 TEST_YOUNG" "$(job_says test-log-clean) $(sql "$lines")"
}

job_runs() { # name of the job
  "$kubectl" --namespace test get pods --selector "job-name=$1" --output json |
    jq --exit-status '.items[0].status.containerStatuses[0].state | .running or .terminated' >/dev/null
}

# The rule of the chart, and no other reason, keeps the pod of the job from starting.
job_waits() { # name of the job
  "$kubectl" --namespace test get pods --selector "job-name=$1" --output json |
    jq --exit-status '.items[0].status.conditions[]? | select(.type == "PodScheduled" and .status == "False")
      | .message | test("anti-affinity")' >/dev/null
}

# The daily run cannot end before the other one waits for it.
test_backup() {
  must "a locked table holds each dump" hold_dump
  must "the daily backup is made" start_job backup
  must "the daily backup waits for the locked table" wait_for 120 locks 1 false
  must "the backup on request is made" start_job backup-request
  same "the backup on request waits while the daily one runs" yes "$(answer wait_for 60 job_waits test-backup-request)"
  must "the table is free again" free_dump
  must "the daily backup ends well" job_ends test-backup
  must "the backup on request ends well" job_ends test-backup-request
  same "the daily backup sent both dumps and read them back" "docvault keycloak deleted" \
    "$(job_says test-backup | awk '$2 == "dump" || $1 == "deleted" { print $1 }' | xargs)"
  same "nobody asked for an extra backup" "no request" "$(job_says test-backup-request)"
  same "they ran one after the other" "one after the other" "$(overlap test-backup test-backup-request)"
}

# The same two jobs without the rule that keeps them apart
start_free_jobs() {
  local name
  for name in backup backup-request; do
    "$kubectl" --namespace test create job "fault-$name" --from="cronjob/$name" --dry-run=client --output json |
      jq 'del(.spec.template.spec.affinity)'
  done | jq --slurp '{apiVersion: "v1", kind: "List", items: .}' | "$kubectl" --namespace test apply --filename -
}

test_backup_faults() {
  must "a locked table holds each dump again" hold_dump
  must "two backups without the rule start" start_free_jobs
  must "the free daily backup waits for the locked table" wait_for 120 locks 1 false
  same "planted fault: without the rule, two backups run together" yes "$(answer wait_for 120 job_runs fault-backup-request)"
  must "the table is free after the fault" free_dump
  must "the free daily backup ends well" job_ends fault-backup
  must "the free backup on request ends well" job_ends fault-backup-request
}

start_cluster
make_values
test_paths
test_path_faults
test_install
test_app
test_release
test_app_fault
test_log_clean
test_backup
test_backup_faults
finish
