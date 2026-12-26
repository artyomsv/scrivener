#!/usr/bin/env bash
# T-OPS-09: plants at least one fault for each rule of ci/image-rules.sh in a small test image, and
# looks for it. Needs vault-service:local of the commit HEAD (ci/build.sh), Docker with buildx, jq
# and openssl. A test image has no network while it is built.
set -euo pipefail
cd "$(dirname "$0")/.."

export BUILDX_NO_DEFAULT_ATTESTATIONS=1
work=$(mktemp -d)
built=()
clean_up() {
  if [[ ${#built[@]} -gt 0 ]]; then docker image rm --force "${built[@]}" >/dev/null 2>&1 || true; fi
  rm -rf "$work"
}
trap clean_up EXIT

fail() {
  cat "$work/log"
  echo "FAIL $1"
  exit 1
}

make() { # name of the image, Dockerfile
  if ! docker buildx build --load --network none --tag "test-rules:$1" --file - "$work/context" <<<"$2" >"$work/log" 2>&1; then
    fail "the test image $1 does not build"
  fi
  built+=("test-rules:$1")
}

rules() { # exit code, name with the rules, image
  local code=0
  ci/image-rules.sh "$2" "$3" >"$work/log" 2>&1 || code=$?
  [[ $code -eq $1 ]] || fail "$2 $3: exit code $code and not $1"
}

good() { # title, name with the rules, image
  rules 0 "$2" "$3"
  echo "ok   $1"
}

# Only this one rule may be red, so the fault and nothing else is the reason.
finds() { # title, name with the rules, name of the image, rule, text of a finding...
  local title=$1 name=$2 image=$3 rule=$4 text
  shift 4
  rules 1 "$name" "test-rules:$image"
  if grep -v "^RED  $name: $rule: " "$work/log" | grep '^RED' >"$work/other"; then fail "$title: another rule is red"; fi
  for text in "$@"; do
    grep -qF -- "RED  $name: $rule: $text" "$work/log" || fail "$title: no finding '$text'"
  done
  echo "ok   $title"
}

service=vault-service:local

mkdir "$work/context"
openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:P-256 -out "$work/context/TEST-settings.txt" 2>/dev/null
chmod 644 "$work/context/TEST-settings.txt"
cat >"$work/context/java-with-warning" <<'SH'
#!/bin/sh
echo "OpenJDK 64-Bit Server VM warning: Ignoring option TEST; support was removed in 0.0" >&2
SH
cat >"$work/context/java-that-stops" <<'SH'
#!/bin/sh
echo "Unrecognized VM option 'TEST'" >&2
exit 1
SH
chmod 755 "$work/context/"java-*

# The real image is the good case. Without its programs it is a gateway without a shell.
make gateway "FROM scratch
COPY --from=$service /lib/ /lib/
COPY --from=$service /usr/lib/ /usr/lib/
COPY --from=$service /opt/java/ /opt/java/
COPY --from=$service /app/ /app/
COPY --from=$service /licenses/ /licenses/
ENV PATH=/opt/java/openjdk/bin
LABEL org.opencontainers.image.title=gateway
LABEL org.opencontainers.image.revision=$(git rev-parse HEAD)
LABEL org.opencontainers.image.licenses=\"All rights reserved\"
LABEL org.opencontainers.image.source=https://github.com/artyomsv/scrivener
USER 10002:10002
ENTRYPOINT [\"java\", \"@/app/java.options\", \"-jar\", \"/app/quarkus-run.jar\"]"
make docproc "FROM test-rules:gateway
LABEL org.opencontainers.image.title=docproc
USER 10001:10001"
good "vault-service keeps its rules" vault-service "$service"
good "a gateway without a shell keeps its rules" gateway test-rules:gateway
good "a docproc without a shell keeps its rules" docproc test-rules:docproc

make root "FROM $service
USER 0"
finds "the user root" vault-service root user "it is '0' and not 10010"
make root-group "FROM $service
USER 10010:0"
finds "the group root" vault-service root-group user "it is '10010:0' and not 10010"
make root-name "FROM $service
USER root"
finds "root by its name" vault-service root-name user "it is 'root' and not 10010"

make labels "FROM $service
LABEL org.opencontainers.image.revision=$(git rev-parse HEAD | cut -c 1-12)
LABEL org.opencontainers.image.title=TEST
LABEL org.opencontainers.image.licenses=TEST
LABEL org.opencontainers.image.version=0.0.0
LABEL org.opencontainers.image.source=https://test.example/"
finds "wrong and forbidden labels" vault-service labels labels \
  "org.opencontainers.image.revision is" "org.opencontainers.image.title is" \
  "org.opencontainers.image.licenses is" "org.opencontainers.image.version is not permitted" \
  "org.opencontainers.image.source is"

make licences "FROM $service
USER 0
RUN rm /licenses/NOTICE
USER 10010:10010"
finds "a missing licence file" vault-service licences licences "there is no /licenses/NOTICE"

make rights "FROM $service
USER 0
RUN for one in owner group all; do echo TEST >/app/TEST-\$one; done \
  && chmod 4755 /app/TEST-owner && chmod 2755 /app/TEST-group && chmod 666 /app/TEST-all
USER 10010:10010"
finds "files with too many rights" vault-service rights rights "/app/TEST-owner has the rights -rwsr-xr-x" \
  "/app/TEST-group has the rights -rwxr-sr-x" "/app/TEST-all has the rights -rw-rw-rw-"

make key "FROM $service
COPY TEST-settings.txt /app/TEST-settings.txt
USER 0
RUN rm /app/TEST-settings.txt
USER 10010:10010"
finds "a private key that a later layer deletes" vault-service key secrets "layer "
grep -qE '^RED .* has a private key in /app/TEST-settings\.txt$' "$work/log" || fail "the place of the key is missing"
make secret-file "FROM $service
COPY <<TEXT /app/.env
TEST=TEST
TEXT
ENV TEST_PASSWORD=TEST TEST_PASSWORD_FILE=/run/TEST"
finds "a file and a variable with a secret" vault-service secret-file secrets \
  "a value in the variable TEST_PASSWORD" "layer "
grep -qE '^RED .* has a file for secrets, /app/\.env$' "$work/log" || fail "the place of the file is missing"
if grep -qF TEST_PASSWORD_FILE "$work/log"; then fail "the name of a file is no secret"; fi

make shell "FROM test-rules:gateway
COPY --from=$service /bin/busybox /usr/local/bin/dash"
finds "a shell in the gateway" gateway shell no_shell "there is /usr/local/bin/dash"
make all-shells "FROM test-rules:gateway
COPY --from=$service /bin/ /bin/"
finds "the shells of the base" gateway all-shells no_shell "there is /bin/sh" "there is /bin/busybox"

make network "FROM test-rules:docproc
COPY java-with-warning /usr/bin/curl
COPY java-with-warning /usr/local/bin/x86_64-linux-gnu-gcc-14"
finds "a network tool and a compiler in docproc" docproc network no_network_tools \
  "there is /usr/bin/curl" "there is /usr/local/bin/x86_64-linux-gnu-gcc-14"

make docproc-shell "FROM test-rules:docproc
COPY java-with-warning /usr/bin/dash"
finds "a shell in docproc" docproc docproc-shell no_shell "there is /usr/bin/dash"
make installer "FROM test-rules:docproc
COPY java-with-warning /usr/bin/apt-get
COPY java-with-warning /usr/bin/dpkg
COPY java-with-warning /opt/venv/bin/pip3.13"
finds "the package managers in docproc" docproc installer no_package_manager \
  "there is /usr/bin/apt-get" "there is /usr/bin/dpkg" "there is /opt/venv/bin/pip3.13"

options() { # name of the image, command that changes /app/java.options
  make "$1" "FROM $service
USER 0
RUN cd /app && $2
USER 10010:10010"
}
for option in -agentlib:jdwp=transport=dt_socket,server=y,suspend=n -javaagent:TEST.jar -XX:StartFlightRecording \
  -XX:+HeapDumpOnOutOfMemoryError -Dcom.sun.management.jmxremote -XX:+IgnoreUnrecognizedVMOptions; do
  options debug "echo '$option' >>java.options"
  finds "the option $option" vault-service debug options "the file must not have $option"
done
options missing "sed -i '/DisableAttachMechanism/d; s/=65/=100/' java.options"
finds "a missing option and too much memory" vault-service missing options \
  "the file does not have -XX:+DisableAttachMechanism" "the file must not have -XX:MaxRAMPercentage=100"
options no-file "rm java.options"
finds "no file with options" vault-service no-file options "there is no file /app/java.options"

options wrong-name "sed -i 's/UsePerfData/UseTestData/' java.options"
finds "a wrong name of an option" vault-service wrong-name options \
  "the file must not have -XX:-UseTestData"
code=0
docker run --rm --network none test-rules:wrong-name >"$work/log" 2>&1 || code=$?
if [[ $code -eq 0 ]] || ! grep -qF "Unrecognized VM option 'UseTestData'" "$work/log"; then
  fail "a wrong name does not stop the start"
fi
echo "ok   a wrong name of an option stops the start"

make warning "FROM $service
COPY java-with-warning /opt/java/openjdk/bin/java"
finds "an old option, for which Java only warns" vault-service warning options "Java warns: OpenJDK"
make unknown "FROM $service
COPY java-that-stops /opt/java/openjdk/bin/java"
finds "an option of the list that a new Java does not know" vault-service unknown options \
  "Java does not start: Unrecognized VM option 'TEST'"
make variable "FROM $service
ENV JAVA_TOOL_OPTIONS=-Dtest=TEST"
finds "options from a variable" vault-service variable options "options can come from the variable JAVA_TOOL_OPTIONS"
make start "FROM $service
ENTRYPOINT [\"java\", \"-jar\", \"/app/quarkus-run.jar\"]"
finds "a start without the options" vault-service start options "the image starts with 'java -jar /app/quarkus-run.jar'"

rules 2 vault-service test-rules:not-there
rules 2 TEST-name "$service"
echo "ok   a missing image and a name without rules are no good result"
echo "All planted faults were found"
