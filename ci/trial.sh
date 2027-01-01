#!/usr/bin/env bash
# Only for the trial: one run of the tests of the key change for each planted fault.
set -uo pipefail
case "$PART" in
1) faults="0 $(seq -s ' ' 1 12)" ;;
2) faults="0 $(seq -s ' ' 13 24)" ;;
*) faults="0 $(seq -s ' ' 25 37)" ;;
esac
results=vault-service/build/test-results/testServices
if [ "$PART" = 1 ]; then
  echo 0 >/var/tmp/trial-fault
  ./gradlew :vault-service:testServices --console=plain --tests 'docvault.service.vault.MeasureKeyChangeTest' 2>&1 | cut -c1-400
fi
for fault in $faults; do
  echo "=== FAULT $fault"
  echo "$fault" >/var/tmp/trial-fault
  find "$results" -name '*.xml' -delete 2>/dev/null
  timeout 600 ./gradlew :vault-service:testServices --console=plain \
    --tests 'docvault.service.vault.KeyChange*' --tests 'docvault.service.vault.dao.KeyChange*' \
    --tests 'docvault.service.vault.dao.DataKeyDaoTest' --tests 'docvault.service.session.BackgroundUseTest' \
    --tests 'docvault.service.session.OldKeyInMemoryTest' --tests 'docvault.service.deletion.BusyVaultTest' \
    >/var/tmp/trial.log 2>&1
  echo "exit $?"
  grep -A1 'FAILED$' /var/tmp/trial.log | cut -c1-260
  grep -hE 'error:|BUILD|tests completed' /var/tmp/trial.log | head -5
  echo "tests $(cat "$results"/*.xml 2>/dev/null | grep -c '<testcase')"
done
exit 1
