#!/usr/bin/env bash
# Cases for what the chart takes from release.json (part 11, sections 11.3 and 11.4): the digests, the
# version and the commit. Also the copies of the images in another registry. The sample is
# ci/chart-release.json. ci/test-chart.sh reads this file and has the functions that it uses.
# shellcheck disable=SC2016 # Variables of jq in single quotes.
# shellcheck disable=SC2154 # Variables that both files use.
set -euo pipefail

release=$root/ci/chart-release.json

# The command that examples/production.yaml shows
render_two_files() {
  jq '{release: .}' "$release" >"$work/release-values.json"
  "$helm" template test "$chart" --namespace test-other --values "$chart/examples/production.yaml" \
    --values "$work/release-values.json"
}

# Objects of which something other than the commit is new, when only the version and the commit are new.
changed_by_version() { # name of the file with the values
  local objects
  "$yq" '.release.version = "0.0.2" | .release.commit = (.release.commit | sub("^0123456789ab", "ba9876543210"))' \
    "$work/$1.yaml" >"$work/next-values.yaml"
  render_objects "$work/next-values.yaml" next
  for objects in "$2" next; do
    jq --compact-output 'map(del(.metadata.labels["docvault/commit"], .metadata.annotations["docvault/commit"]))[]
      | "\(.kind)/\(.metadata.name) \(tojson)"' "$work/$objects.json" | LC_ALL=C sort >"$work/$objects.lines"
  done
  LC_ALL=C comm -13 "$work/$2.lines" "$work/next.lines" | jq --raw-output 'split(" ")[0]' | paste -sd ' ' -
}

test_release_images() {
  local name value
  same "the images are those of release.json" \
    "$(jq --raw-output '.images[] | "\(.repository)@\(.digest)"' "$release" | LC_ALL=C sort | paste -sd ' ' -)" \
    "$(ask '[.. | objects | .image? // empty] | unique[]')"
  for value in a test.example/a:1.0 "test.example/a@$digest" ""; do
    same "release: no repository '$value'" refused \
      "$(refused /release/images/0/repository ".release.images[0].repository = \"$value\"")"
  done
  for value in latest 1.0 "${digest%0}" ""; do
    same "release: no digest '$value'" refused "$(refused /release/images/0/digest ".release.images[0].digest = \"$value\"")"
  done
  for name in vault-service web ops-tools; do
    same "release: without $name" refused "$(refused "has no $name with" "del(.release.images[] | select(.name == \"$name\"))")"
    same "release: $name without a digest" refused \
      "$(refused "has no $name with" "del(.release.images[] | select(.name == \"$name\") | .digest)")"
  done
  same "release: another form of the file" refused "$(refused /release/manifestVersion '.release.manifestVersion = 2')"
  same "release: a short commit" refused "$(refused /release/commit '.release.commit = "0123456789ab"')"
}

test_registry() {
  local secrets='[.[] | .spec.template?.spec? | select(. != null) | .imagePullSecrets // "none" | tojson] | unique[]'
  local digests='[.. | objects | .image? // empty | sub("^[^@]*/"; "")] | unique[]'
  "$yq" '.registry = {"address": "registry.invalid/copies", "pullSecret": "docvault-pull"}' "$work/bundled.yaml" \
    >"$work/copies-values.yaml"
  render_objects "$work/copies-values.yaml" copies
  same "each pod has the pull secret, and without one none" '"none" | "none" | [{"name":"docvault-pull"}]' \
    "$(both "$secrets") | $(objects=copies ask "$secrets")"
  same "with a registry for the copies, each image comes from there" "$(objects=bundled ask "$digests"), others:" \
    "$(objects=copies ask "$digests"), others:$(objects=copies ask \
      '.. | objects | .image? // empty | select(startswith("registry.invalid/copies/") | not)')"
}

test_release() {
  local without='[.[] | select((.metadata.labels["app.kubernetes.io/component"] // "") == ""
    or .metadata.labels["docvault/commit"] != "0123456789ab"
    or .metadata.annotations["docvault/commit"] != "0123456789ab" + "0" * 52) | "\(.kind)/\(.metadata.name)"] | unique[]'
  same "release.json as it came is a file with values" "$(<"$work/production-rendered.yaml")" "$(render_two_files 2>&1)"
  test_release_images
  test_registry
  same "each object has its component and the commit" " | " "$(both "$without")"
  same "a new version alone changes no pod" "ConfigMap/release | ConfigMap/release" \
    "$(changed_by_version values production) | $(changed_by_version bundled bundled)"
  same "vault-service reads the version from a folder, so it can change" \
    'release false {"version":"0.0.1"} /run/release/version /run/release whole release' \
    "$(ask '(.[] | select(.kind == "ConfigMap") | "\(.metadata.name) \(.immutable // false) \(.data | tojson)"),
      (.[] | select(.kind == "Deployment" and .metadata.name == "vault-service") | .spec.template.spec
        | (.containers[0] | (.env[] | select(.name == "DOCVAULT_RELEASE_VERSION_FILE") | .value),
            (.volumeMounts[] | select(.name == "release") | "\(.mountPath) \(.subPath // "whole")")),
          (.volumes[] | select(.name == "release") | .configMap.name))')"
  same "no object is a hook of Helm" " | " \
    "$(both '[.. | objects | keys[] | select(startswith("helm.sh/hook"))] | unique[]')"
}

plant_release_faults() {
  local helpers=templates/_helpers.tpl service=templates/vault-service.yaml schema=values.schema.json
  local version="a new version alone changes no pod"
  plant "the images are those of release.json" templates/web.yaml 's/"docvault.image" (list . "web")/"docvault.image" (list . "ops-tools")/'
  plant "release: no repository 'test.example/a:1.0'" "$schema" 's/\[a-z0-9._-\]\*)+\$"/[a-z0-9._:-]*)+$"/'
  plant "release: no digest 'latest'" "$schema" 's/"^sha256:\[0-9a-f\]{64}\$"/"^[a-z0-9:]*$"/'
  plant "release: web without a digest" "$helpers" 's/(and $image.repository $image.digest)/$image.repository/'
  plant "each pod has the pull secret, and without one none" "$helpers" '/^imagePullSecrets:/,+1d'
  plant "with a registry for the copies, each image comes from there" templates/bundled-s3.yaml \
    's/include "docvault.fromRegistry" (list . \(.Values.bundled.images.s3\))/\1/'
  plant "each object has its component and the commit" "$helpers" '/^docvault\/commit: .* trunc 12 /d'
  plant "each object has its component and the commit" templates/namespaces.yaml '/"docvault.commit"/d'
  plant "$version" "$service" 's/^        {{- include "docvault.selector" .*/&\n        docvault\/commit: {{ .Values.release.commit | trunc 12 | quote }}/'
  plant "$version" "$service" 's|value: /run/release/version|value: {{ .Values.release.version \| quote }}|'
  plant "vault-service reads the version from a folder, so it can change" "$service" \
    's|mountPath: /run/release|&/version\n              subPath: version|'
  plant "no object is a hook of Helm" templates/bundled-db-init.yaml 's/^  {{- include "docvault.metadata" .*/&\n    helm.sh\/hook: post-install/'
}
