#!/usr/bin/env bash
# Tests ci/push-check.sh with a real image that holds one planted fault of each kind. All values are made
# here at run time. tools/push-check/test has the cases that need no image. Needs web:local,
# ops-tools:local and vault-service:local (ci/build.sh), Docker with buildx, Node and openssl.
set -euo pipefail
cd "$(dirname "$0")/.."

export BUILDX_NO_DEFAULT_ATTESTATIONS=1
work=$(mktemp -d)
clean_up() {
  docker image rm --force test-push-check:{faults,history,package,changed,java,java-changed,shells,small} >/dev/null 2>&1 || true
  rm -rf "$work"
}
trap clean_up EXIT
cases=0
red=0

same() { # title, expected, actual
  cases=$((cases + 1))
  if [[ $2 == "$3" ]]; then
    echo "ok   $1"
  else
    red=$((red + 1))
    printf 'FAIL %s\n  expected: %s\n  actual:   %s\n' "$1" "$2" "$3"
  fi
}

check() { # exit code, image, name of the rows. Sets "out"
  local code=0
  out=$(ci/push-check.sh "${3:-web}" "$2" 2>&1) || code=$?
  same "$2 ends with $1" "exit $1" "exit $code"
}

finds() { # title, rule, place
  same "planted fault: $1" yes "$(grep -qE "^RED  web: $2 in \"$3\"(, layer [0-9]+)?\$" <<<"$out" && echo yes || echo "$out")"
}

# A seed gives another value for each place, so a finding belongs to one place.
# No vault code has the letter U, so only the rule for this kind of token finds it.
token() { printf 'ghp_U%s' "$(printf 'TEST-%s' "$1" | sha256sum | cut -c 1-35)"; }

files=$work/context
mkdir -p "$files/app" "$files/jar"
openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 -out "$files/app/key.txt" 2>/dev/null
token file >"$files/app/deleted.txt"
token name >"$work/name"
echo TEST >"$files/app/$(<"$work/name").txt"
echo "TEST=TEST" >"$files/app/.env"
echo "TEST /home/""TEST-person/work" >"$files/app/start.sh"
git cat-file blob "$(git ls-tree -r --format='%(objectname)' HEAD testdata/made/ | head -n 1)" >"$files/app/paper.bin"
token jar >"$files/jar/inside.txt"
(cd "$files/jar" && zip -q ../app/part.jar inside.txt)
rm -r "$files/jar"
chmod -R u=rwX,go=rX "$files"

docker buildx build --quiet --load --network none --tag test-push-check:faults --file - "$files" >/dev/null <<EOF
FROM web:local
USER 0
COPY app/ /app/
RUN rm /app/deleted.txt /app/key.txt
ENV TEST_VALUE=$(token variable) TEST_PASSWORD=TEST
LABEL test.note=$(token label)
USER 101
EOF
# The history also names each variable and label, so its own value is in an image without them.
docker buildx build --quiet --load --network none --tag test-push-check:history --file - "$files" >/dev/null <<EOF
FROM web:local
RUN : $(token history)
EOF
# "age" has a known text and a row without a version. Only the file of the package may have it.
for change in package changed; do
  if [[ $change == changed ]]; then added=$(token package); else added=""; fi
  docker buildx build --quiet --load --network none --tag "test-push-check:$change" --file - "$files" >/dev/null <<EOF
FROM ops-tools:local AS files
USER 0
RUN cp /usr/bin/age /age && printf '%s' '$added' >>/age
FROM scratch
COPY --from=files /lib/apk/db/installed /lib/apk/db/installed
COPY --from=files /age /usr/bin/age
EOF
done
# No package has the hash of this file, so its row has it. A password that comes later is of the same rule.
java=opt/java/openjdk/conf/security/java.security
version=$(docker image inspect --format '{{range .Config.Env}}{{println .}}{{end}}' vault-service:local | sed -n 's/^JAVA_VERSION=//p')
password=$(printf TEST-java | openssl dgst -sha256 -binary | base64 | tr -d '+/=')
for change in java java-changed; do
  if [[ $change == java-changed ]]; then added="keystore.password=$password"; else added=""; fi
  docker buildx build --quiet --load --network none --tag "test-push-check:$change" --file - "$files" >/dev/null <<EOF
FROM vault-service:local AS files
USER 0
RUN cp /$java /java.security && printf '%s' '$added' >>/java.security
FROM scratch
ENV JAVA_VERSION=$version
COPY --from=files /java.security /$java
EOF
done
# The row of this file permits only that it is there, not each content.
printf '/bin/sh\n/bin/bash\n%s\n' "$(token shells)" >"$files/shells"
docker buildx build --quiet --load --network none --tag test-push-check:shells --file - "$files" >/dev/null <<EOF
FROM scratch
COPY shells /etc/shells
EOF
docker buildx build --quiet --load --network none --tag test-push-check:small --file - "$files" >/dev/null <<EOF
FROM scratch
COPY app/start.sh /other/start.txt
EOF

check 0 web:local
same "web keeps its rules" yes "$(grep -qxF "push-check: 1 images, 0 findings" <<<"$out" && echo yes || echo "$out")"
same "it read the layers" yes "$(grep -qE '^web: read [1-9][0-9]* layers with [1-9][0-9]+ files$' <<<"$out" && echo yes || echo "$out")"

check 1 test-push-check:faults
finds "a secret in a file that a later layer deletes" github-pat /app/deleted.txt
finds "a private key" docvault-private-key /app/key.txt
finds "a secret in a JAR" github-pat '/app/part.jar!inside.txt'
finds "a file for secrets" secret-file /app/.env
finds "the home of a person" developer-path /app/start.sh
finds "a file of testdata/ with another name" test-document /app/paper.bin
finds "a file that no row permits" not-permitted /app/part.jar
finds "a variable with the name of a secret" secret-name '\(variables\) TEST_PASSWORD'
finds "a secret in a variable" github-pat '\(variables\)'
finds "a secret in a label" github-pat '\(labels\)'
finds "a secret in the name of a file" github-pat '\(names\)'

leaks=0
for place in file name jar variable label; do
  # A part of it is a leak too.
  if grep -qF "$(token "$place" | cut -c 10-30)" <<<"$out"; then leaks=$((leaks + 1)); fi
done
if grep -qF "$(sed -n 2p "$files/app/key.txt" | cut -c 10-30)" <<<"$out"; then leaks=$((leaks + 1)); fi
same "the log shows no value" 0 "$leaks"

check 1 test-push-check:history
same "planted fault: a secret in a command of the history" 'RED  web: github-pat in "(history)"' "$(grep '^RED' <<<"$out")"
same "the log does not show it" 0 "$(grep -cF "$(token history | cut -c 10-30)" <<<"$out")"

check 0 test-push-check:package ops-tools
check 1 test-push-check:changed ops-tools
same "planted fault: a secret in a file with a known text" \
  "generic-api-key github-pat not-permitted" \
  "$(sed -nE 's|^RED  ops-tools: ([a-z-]+) in "/usr/bin/age".*|\1|p' <<<"$out" | sort -u | paste -sd ' ')"
check 0 test-push-check:java vault-service
check 1 test-push-check:java-changed vault-service
same "planted fault: a password in a file with a known text of the same rule" \
  "RED  vault-service: generic-api-key in \"/$java\", layer 1" "$(grep '^RED' <<<"$out")"
same "the log does not show the password" 0 "$(grep -cF "${password:9:20}" <<<"$out")"
check 1 test-push-check:shells ops-tools
same "planted fault: a secret in a file that a row permits" 'RED  ops-tools: github-pat in "/etc/shells", layer 1' \
  "$(grep '^RED' <<<"$out")"
check 1 test-push-check:small
same "one file at a wrong place" yes "$(grep -qF 'RED  web: not-permitted in "/other/start.txt"' <<<"$out" && echo yes || echo "$out")"
check 2 test-push-check:not-there

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]
