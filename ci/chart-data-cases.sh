#!/usr/bin/env bash
# Cases for the bundled data services and the network rules of the chart (part 09, sections 14.2 and 15).
# ci/test-chart.sh reads this file and has the functions that it uses.
# shellcheck disable=SC2016 # Variables of jq in single quotes.
# shellcheck disable=SC2034,SC2154 # Variables that both files use.
set -euo pipefail

compose() { # question for jq about deploy/local/compose.yml
  "$yq" --output-format json '.' "$root/deploy/local/compose.yml" | jq --raw-output "$1"
}

data_images() {
  local name
  for name in postgres seaweedfs keycloak; do
    awk -v name="$name" '$1 == name { print $3 }' "$root/deploy/images.lock"
  done
}

# The settings of the storages have a reason in the local stack, and the chart must not lose one.
test_same_as_local() {
  local container='.. | objects | select(.containers?) | .containers[]'
  same "the bundled images are those of deploy/images.lock" "$(data_images)" \
    "$("$yq" '.bundled.images | (.postgres, .s3, .keycloak)' "$chart/values.yaml")"
  same "PostgreSQL has the options of the local stack" \
    "$(compose '.services.postgres.command[]' | sed 's|=/run/postgresql/server.key$|=/run/secrets/tls_postgres_key|')" \
    "$(jq --raw-output "$container | select(.name == \"postgres\") | .args[]" "$work/bundled.json")"
  # "$$" is a "$" in a compose file. Two names of buckets are settings only there, for a restore.
  same "SeaweedFS starts as in the local stack" \
    "$(compose '.services.s3 | (.entrypoint + .command)[]' |
      sed -E '/^(vault|control)="\$\{DOCVAULT_BUCKET/d; s/\$\$(vault|control)/\1/g; s/\$\$/$/g')" \
    "$(jq --raw-output "$container | select(.name == \"s3\") | (.command + .args)[]" "$work/bundled.json")"
  same "SeaweedFS has the variables of the local stack" "$(compose '.services.s3.environment | to_entries[] | "\(.key)=\(.value)"')" \
    "$(jq --raw-output "$container | select(.name == \"s3\") | .env[] | \"\\(.name)=\\(.value)\"" "$work/bundled.json")"
}

test_bundled() {
  local objects=bundled fixed='token=false links=false root=true seccomp=RuntimeDefault grow=false read-only=true drop=["ALL"] tmp=Memory'
  local name expected=""
  # Both containers of Keycloak share its larger folder.
  for name in backup backup-request db-init files:128 files keycloak:128 log-clean migrate postgres s3 vault-service web; do
    expected+=" ${name%:128} $fixed/$([[ $name == *:128 ]] && echo 128Mi || echo 64Mi)"
  done
  same "bundled: the fixed settings of every container" "${expected# }" "$(settings)"
  same "bundled: no container has another security setting" \
    "allowPrivilegeEscalation capabilities drop readOnlyRootFilesystem" "$(security_names)"
  same "bundled: nothing of the node is in a pod" "" "$(node_parts)"
  same "bundled: each pod runs as the user of its image" \
    "backup=10012/10012/10012 backup=10012/10012/10012 db-init=10012/10012/10012 keycloak=1000/1000/1000 log-clean=10012/10012/10012 postgres=999/999/999 s3=1000/1000/1000 vault-service=10010/10010/10010 web=101/101/101" \
    "$(ask '[.[] | .spec.template? | select(. != null) | .spec.securityContext as $set
      | "\(.metadata.labels["app.kubernetes.io/component"])=\($set.runAsUser)/\($set.runAsGroup)/\($set.fsGroup)"] | sort[]')"
  same "bundled: memory: request = limit" \
    "backup-request=512Mi/512Mi backup=512Mi/512Mi db-init=128Mi/128Mi files=64Mi/64Mi files=64Mi/64Mi keycloak=1536Mi/1536Mi log-clean=128Mi/128Mi migrate=4Gi/4Gi postgres=1Gi/1Gi s3=1Gi/1Gi vault-service=4Gi/4Gi web=128Mi/128Mi" \
    "$(memory)"
  same "bundled: the data services are only in their namespace" "db-init-1 keycloak postgres s3" \
    "$(ask '[.[] | select(.metadata.namespace == "test-data" and (.kind | IN("StatefulSet", "Deployment", "Job"))) | .metadata.name] | sort[]')"
  same "bundled: the chart makes no Secret and no Ingress" "ConfigMap CronJob Deployment Job Namespace NetworkPolicy Service StatefulSet" \
    "$(ask '[.[].kind] | unique[]')"
  same "bundled: a Service has only the port of its program, inside the cluster" \
    "keycloak=8444 postgres=5432 s3=8333 vault-service=8443 web-proxy=8443 web=8443" "$(services)"
  same "bundled: each data service gets only its secrets" \
    "db-init=db_superuser,db_migrate,db_app,db_worker,db_logclean,db_backup,db_keycloak,db_keycloak_backup,s3_admin,tls_ca keycloak=db_keycloak,keycloak_admin,oidc_web,oidc_runner,oidc_accounts,tls_ca,tls_keycloak_crt,tls_keycloak_key postgres=db_superuser,tls_ca,tls_postgres_crt,tls_postgres_key s3=s3_admin,s3_app,s3_backup,s3_backup_read,s3_backup_status,tls_ca,tls_s3_crt,tls_s3_key" \
    "$(ask '[.[] | .spec.template? | select(. != null) | .metadata.labels["app.kubernetes.io/component"] as $name
      | .spec.volumes[] | select(.secret) | "\($name)=\([.secret.items[].path] | join(","))"] | sort[]')"
  same "bundled: only the services themselves mount the secrets, not their init containers" \
    "db-init keycloak postgres s3" \
    "$(ask '[.[] | .spec.template?.spec? | select(. != null) | . as $pod | ((.initContainers // []) + .containers)[]
      | .volumeMounts[].name as $mount | select($pod.volumes[] | select(.name == $mount and .secret)) | .name] | sort[]')"
}

# Each end of each path, "out" for the rule of the sender and "in" for the one of the receiver.
# A rule without a peer or without a port permits all of them, and that is a word here.
rules() { # name of the file with the objects
  jq --raw-output '
    def peer: if . == null then "ANYWHERE" elif .ipBlock then .ipBlock.cidr else
      "\(.namespaceSelector.matchLabels["kubernetes.io/metadata.name"] // "ANY-NAMESPACE")/\(
        .podSelector.matchLabels // {} | .["app.kubernetes.io/component"] // .["k8s-app"] // "*")" end;
    .[] | select(.kind == "NetworkPolicy" and .metadata.name != "default-deny")
    | "\(.metadata.namespace)/\(.spec.podSelector.matchLabels["app.kubernetes.io/component"] // "*")" as $own
    | (.spec.egress[]? | (.ports // [{port: "ANY"}])[].port as $port | (.to // [null])[] | "out \($own) > \(peer):\($port)"),
      (.spec.ingress[]? | (.ports // [{port: "ANY"}])[].port as $port | (.from // [null])[] | "in \(peer) > \($own):\($port)")' \
    "$work/$1.json" | LC_ALL=C sort -u
}

# The chart has no rule at the ends that are not its own.
both_ends() { # paths from standard input
  sed -E '/^#/d; /^ingress/!s/.*/out &\nin &/; s/^ingress/in &/' | sed '/^in .*kube-dns/d' | LC_ALL=C sort
}

test_network() {
  local range name
  same "the network rules are the permitted paths" \
    "$(both_ends <"$root/ci/chart-paths.txt")" "$(rules bundled)"
  same "with services outside the cluster, only their addresses are open" "$(both_ends <<<'ingress/* > test/web:8443
test/backup > kube-system/kube-dns:53
test/log-clean > kube-system/kube-dns:53
test/vault-service > kube-system/kube-dns:53
test/web > kube-system/kube-dns:53
test/web > test/vault-service:8443' | cat - <(printf 'out test/%s\n' 'vault-service > 192.0.2.10/32:5432' \
    'vault-service > 192.0.2.20/32:443' 'vault-service > 192.0.2.30/32:443' 'backup > 192.0.2.10/32:5432' 'backup > 192.0.2.30/32:443' 'backup > 192.0.2.40/32:443' \
    'log-clean > 192.0.2.10/32:5432') | LC_ALL=C sort)" \
    "$(rules production)"
  "$yq" '.login.url = "https://id.invalid:8444/realms/docvault"' "$work/values.yaml" >"$work/login-values.yaml"
  render_objects "$work/login-values.yaml" login
  same "the rule for a Keycloak outside has the port of its address" "out test/vault-service > 192.0.2.20/32:8444" \
    "$(rules login | grep ' > 192.0.2.20/')"
  "$yq" '.storage.endpoint = "https://s3.invalid:8444"' "$work/values.yaml" >"$work/storage-values.yaml"
  render_objects "$work/storage-values.yaml" storage
  same "the rules for a storage outside have the port of its address" \
    "out test/backup > 192.0.2.30/32:8444 out test/vault-service > 192.0.2.30/32:8444" \
    "$(rules storage | grep ' > 192.0.2.30/' | paste -sd ' ' -)"
  for name in database login storage backup; do
    for range in 0.0.0.0/0 0.0.0.0/1 ::/0 192.0.2.10; do
      same "$name: '$range' is no small range" refused "$(refused "/$name/addressRanges/0" ".$name.addressRanges = [\"$range\"]")"
    done
    same "$name: without its addresses" refused "$(refused "'addressRanges'" "del(.$name.addressRanges)")"
  done
  same "nobody forgets who may reach web" refused "$(refused /ingress '.ingress = {}')"
  same "the bundled services need their Secret" refused \
    "$(refused "'bundled'" '.bundled.enabled = true')"
  "$yq" '.ingress = {"addressRanges": ["0.0.0.0/0", "::/0"]}' "$work/values.yaml" >"$work/public-values.yaml"
  render_objects "$work/public-values.yaml" public
  same "a load balancer can keep the address of the browser" "in 0.0.0.0/0 > test/web:8443 in ::/0 > test/web:8443" \
    "$(rules public | grep '^in .*/web:' | paste -sd ' ' -)"
}

plant_data_faults() {
  local network=templates/network.yaml title
  plant "helm lint finds nothing with the bundled services" templates/bundled-s3.yaml 's/"s3" "s3"/"s3" "s_3"/'
  plant "the bundled images are those of deploy/images.lock" values.yaml '/^    postgres:/s/[0-9a-f]$/0/'
  plant "PostgreSQL has the options of the local stack" templates/bundled-postgres.yaml '/log_min_error_statement/d'
  plant "SeaweedFS starts as in the local stack" templates/bundled-s3.yaml 's/ip.bind=127.0.0.1/ip.bind=0.0.0.0/'
  plant "SeaweedFS has the variables of the local stack" templates/bundled-s3.yaml '/WEED_GRPC_CA/,+1d'
  plant "bundled: the fixed settings of every container" templates/bundled-keycloak.yaml 's/sizeLimit: 128Mi/sizeLimit: 1Gi/'
  plant "bundled: each pod runs as the user of its image" templates/bundled-postgres.yaml 's/(list . 999)/(list . 1000)/'
  plant "bundled: the data services are only in their namespace" templates/bundled-keycloak.yaml 's/"keycloak" "-data"/"keycloak"/'
  plant "bundled: a Service has only the port of its program, inside the cluster" templates/bundled-s3.yaml 's/^    - port: 8333/&\n  type: NodePort/'
  plant "bundled: each data service gets only its secrets" templates/bundled-keycloak.yaml 's/"db_keycloak"/"db_superuser"/'
  title="the network rules are the permitted paths"
  plant "$title" "$network" '/"web" $first "vault-service"/s/8443/9000/'
  plant "$title" "$network" '/"log-clean" $data "postgres"/s/"postgres" 5432/"s3" 8333/'
  plant "$title" "$network" '/"db-init" $data "s3"/s/"db-init"/"web"/'
  plant "$title" "$network" '0,/^          protocol: TCP$/s//&\n    - {}/'
  plant "with services outside the cluster, only their addresses are open" "$network" 's/cidr: {{ . | quote }}/cidr: 0.0.0.0\/0/'
  plant "with services outside the cluster, only their addresses are open" "$network" 's/(list "vault-service" "storage"/(list "web" "storage"/'
  plant "the rule for a Keycloak outside has the port of its address" "$network" 's/(include "docvault.loginPort" .)/443/'
  title="the rules for a storage outside have the port of its address"
  plant "$title" "$network" '/(list "vault-service" "storage"/s/(include "docvault.urlPort" .Values.storage.endpoint)/443/'
  plant "$title" "$network" '/(list "backup" "storage"/s/(include "docvault.urlPort" .Values.storage.endpoint)/443/'
  plant "database: '0.0.0.0/1' is no small range" values.schema.json 's/(\[89\]|/([0-9]|/'
  plant "nobody forgets who may reach web" values.schema.json '/"minProperties": 1/d'
  plant "the bundled services need their Secret" values.schema.json 's/"required": \["bundled"\]/"required": []/'
}
