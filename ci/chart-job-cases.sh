#!/usr/bin/env bash
# Cases for the jobs of the chart: the two backup jobs and the clean-up of the access log (part 09, sections
# 14.2 and 20). ci/test-chart.sh reads this file and has the functions that it uses.
# shellcheck disable=SC2016 # Variables of jq in single quotes.
# shellcheck disable=SC2154 # Variables that both files use.
set -euo pipefail

job_of() { # service of deploy/local/compose.yml
  compose ".services[\"$1\"].command | join(\" \")"
}

# "alone" is true if the rule fits the pod itself, so it fits each other backup pod too.
backup_places() {
  ask '.[] | select(.kind == "CronJob" and .metadata.labels["app.kubernetes.io/component"] == "backup") | .spec.template as $pod
    | $pod.spec.affinity.podAntiAffinity.requiredDuringSchedulingIgnoredDuringExecution[0]
    | "\($pod.metadata.labels["app.kubernetes.io/component"]) \(.topologyKey) \($pod.spec.nodeSelector | tojson)"
      + " alone=\(.labelSelector == {matchLabels: $pod.metadata.labels})"'
}

test_jobs() {
  local place='backup kubernetes.io/os {"kubernetes.io/os":"linux"} alone=true' name
  same "each job has its time in UTC and never runs beside itself" \
    "backup=30 1 * * */Etc/UTC/Forbid backup-request=15,45 * * * */Etc/UTC/Forbid log-clean=30 2 * * */Etc/UTC/Forbid" \
    "$(ask '.[] | select(.kind == "CronJob") | "\(.metadata.name)=\(.spec.schedule)/\(.spec.timeZone)/\(.spec.concurrencyPolicy)"')"
  same "all nodes together take one backup pod at a time" "$place $place" "$(backup_places)"
  same "each job has an end, and a failed one stays to be seen" "43200/Never/3 21600/Never/3 3600/Never/3" \
    "$(ask '.[] | select(.kind == "CronJob")
      | "\(.spec.jobTemplate.spec.activeDeadlineSeconds)/\(.spec.template.spec.restartPolicy)/\(.spec.failedJobsHistoryLimit)"')"
  same "the jobs have the commands of the local stack" "$(job_of backup) | $(job_of backup) request | $(job_of log-clean)" \
    "$(ask '[.[] | select(.kind == "CronJob") | .spec.template.spec.containers[].command | join(" ")] | join(" | ")')"
  same "the backup has each variable of the local stack" "" \
    "$(LC_ALL=C comm -23 <(compose '.services.backup.environment | keys[]' | LC_ALL=C sort) \
      <(jq --raw-output '.[] | select(.kind == "CronJob" and .metadata.name == "backup") | .spec.template.spec.containers[].env[].name' \
        "$work/bundled.json" | LC_ALL=C sort) | paste -sd ' ' -)"
  same "each job gets the files of the local stack" \
    "$(for name in backup log-clean; do compose "[.services[\"$name\"].secrets[]] | sort | join(\",\")"; done | paste -sd ' ' -)" \
    "$(ask '.[] | select(.kind == "CronJob" and .metadata.name != "backup-request")
      | [.spec.template.spec.volumes[].projected.sources[]?.secret.items[].path] | sort | join(",")')"
  for name in docvault-db-backup docvault-db-keycloak-backup docvault-s3-backup-read docvault-s3-backup-status docvault-s3-backup \
    docvault-backup-recipient; do
    same "the Secret $name is only in the two backup jobs" "backup backup-request, named 2 times" "$(who "$name"), named $(named "$name") times"
  done
  same "the password of docvault_logclean is only in its job" "log-clean, named 1 times" \
    "$(who docvault-db-logclean), named $(named docvault-db-logclean) times"
  same "no CA for a storage with a public certificate" "" "$(ask '.. | objects | select(.name? == "RCLONE_CA_CERT") | .value')"
  same "a CA for the storage that has an own one" "/run/secrets/storage_ca /run/secrets/storage_ca" \
    "$(objects=bundled ask '.. | objects | select(.name? == "RCLONE_CA_CERT") | .value')"
  same "no backup place without TLS" refused "$(refused /backup/endpoint '.backup.endpoint = "http://backup.invalid"')"
  same "no storage without TLS" refused "$(refused /storage/endpoint '.storage.endpoint = "http://s3.invalid"')"
}

plant_job_faults() {
  local jobs=templates/jobs.yaml
  plant "each job has its time in UTC and never runs beside itself" "$jobs" 's/concurrencyPolicy: Forbid/concurrencyPolicy: Allow/'
  plant "each job has its time in UTC and never runs beside itself" "$jobs" '/timeZone:/d'
  plant "all nodes together take one backup pod at a time" "$jobs" 's|topologyKey: kubernetes.io/os|topologyKey: kubernetes.io/hostname|'
  plant "all nodes together take one backup pod at a time" "$jobs" 's/{{- include "docvault.selector" (list $ "backup") | nindent 22 }}/app: test/'
  plant "each job has an end, and a failed one stays to be seen" "$jobs" '/activeDeadlineSeconds:/d'
  plant "the jobs have the commands of the local stack" "$jobs" 's/ "request")/)/'
  plant "the backup has each variable of the local stack" "$jobs" '/DOCVAULT_BACKUP_S3_BUCKET_CONTROL/,+1d'
  plant "each job gets the files of the local stack" "$jobs" 's/"db_logclean"/"TEST"/'
  plant "the Secret docvault-s3-backup is only in the two backup jobs" "$jobs" 's/.Values.secrets.databaseLogClean/.Values.secrets.backupPlace/'
  plant "the password of docvault_logclean is only in its job" "$jobs" 's/.databaseKeycloakBackup/.databaseLogClean/'
  plant "no backup place without TLS" values.schema.json 's|"^https://\[a-z0-9\]+(\[.-\]+\[a-z0-9\]+)\*(:\[0-9\]{1,5})?\$"|"^https?://"|'
}
