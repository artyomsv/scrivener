#!/usr/bin/env bash
# Tests ci/semgrep.sh in a small repository with an old finding, new findings and exceptions. Each
# form that our own rules know is planted once. Needs Docker, because the real image runs.
set -euo pipefail
# shellcheck source=ci/quiet-git.sh
. "$(dirname "$0")/quiet-git.sh"
cd "$(dirname "$0")/.."

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
tree=$work/tree
cases=0
red=0
export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_NOSYSTEM=1
export GIT_AUTHOR_NAME=TEST GIT_AUTHOR_EMAIL=TEST@invalid GIT_COMMITTER_NAME=TEST GIT_COMMITTER_EMAIL=TEST@invalid

same() { # title, expected, actual
  cases=$((cases + 1))
  if [[ $2 == "$3" ]]; then
    echo "ok   $1"
  else
    red=$((red + 1))
    printf 'FAIL %s\n  expected: %s\n  actual:   %s\n' "$1" "$2" "$3"
  fi
}

save() { # all files of the tree as one commit
  git -C "$tree" add --all
  git -C "$tree" commit -q -m TEST
}

scan() { # title, exit code, arguments of the script
  local title=$1 wanted=$2 code=0
  shift 2
  (cd "$tree" && ci/semgrep.sh "$@") >"$work/out" 2>&1 || code=$?
  same "$title" "exit $wanted" "exit $code"
  [[ $code -eq $wanted ]] || cat "$work/out"
}

found() { # text: "yes" when a line of the output starts with it
  if grep -qE "^$1" "$work/out"; then echo yes; else echo no; fi
}

# Each line is one form. The words are cut in two, so that a scan of this file finds none of them.
plant() { # file, language of the rule, lines...
  local file=$1 language=$2 line number=0
  shift 2
  mkdir -p "$(dirname "$tree/$file")"
  for line in "$@"; do
    number=$((number + 1))
    printf '%s\n' "${line//%/}" >>"$tree/$file"
    printf '%s:%s: rules\\.docvault-skipped-certificate-%s \n' "$file" "$number" "$language" >>"$work/planted"
  done
}

plant_all() {
  # The folder "test" is on the list that Semgrep leaves out if nobody says no.
  plant a/src/test/java/TEST-Bad.java java \
    'public void check%ServerTrusted(X509Certificate[] a, String b) {}' \
    'public void check%ServerTrusted(X509Certificate[] a, String b) throws CertificateException { return; }' \
    'client.setHostname%Verifier((name, session) -> true);' \
    'Hostname%Verifier a = (name, session) -> { return true; };' \
    'public boolean ver%ify(String name, SSLSession session) { return true; }' \
    'b.setSSLHostname%Verifier(Noop%HostnameVerifier.INSTANCE);' \
    'options.setTrust%All(true).setVerify%Host(true);' \
    'options.setVerify%Host(false);' \
    'p.setEndpointIdentification%Algorithm("");' \
    'System.setProperty("jdk.internal.httpclient.disable%HostnameVerification", "true");'
  plant TEST-bad.ts typescript \
    'const a = { reject%Unauthorized: false };' \
    'process.env["NODE_TLS_REJECT_%UNAUTHORIZED"] = "0";' \
    'const b = { ignoreHTTPS%Errors: true };' \
    'const c = { checkServer%Identity: () => undefined };' \
    'const d = ["--ignore-certificate-%errors"];' \
    'const e = { strict%SSL: false };' \
    'const f = { target: "https://test.invalid", sec%ure: false };'
  plant TEST-bad.py python \
    'requests.get("https://test.invalid", ver%ify=False)' \
    'session.get("https://test.invalid", ss%l=False)' \
    'context = ssl._create_unverified_%context()' \
    'context.check_%hostname = False' \
    'pool = Pool(assert_%hostname=False)' \
    'context.verify_mode = ssl.CERT_%NONE'
  plant TEST-bad.sh shell \
    'cu%rl -sk https://test.invalid' \
    'cu%rl --silent --ins%ecure https://test.invalid' \
    'wg%et --no-check-%certificate https://test.invalid' \
    'export GIT_SSL_NO_%VERIFY=1' \
    'git -c http.ssl%Verify=false fetch' \
    'NODE_TLS_REJECT_%UNAUTHORIZED=0 node a.js' \
    'npm config set strict-%ssl false' \
    'kubectl --insecure-skip-tls-%verify get pods'
  plant ci/hooks/TEST-hook shell 'cu%rl -k https://test.invalid'
  plant TEST-bad.yml shell '- run: cu%rl -k "https://test.invalid"'
  plant TEST-bad.properties settings 'quarkus.tls.trust-%all=true' 'quarkus.tls.a.hostname-verification-%algorithm=NONE'
}

good() {
  printf '%s\n' '# cu%rl -k is not permitted' 'cu%rl --silent --retry 2 https://test.invalid' \
    'cu%rl https://test.invalid | grep -k' >"$tree/TEST-good.sh"
  printf '%s\n' 'public void check%ServerTrusted(X509Certificate[] a, String b) { inner.check(a, b); }' \
    'options.setTrust%All(false).setVerify%Host(true);' >"$tree/TEST-Good.java"
  printf '%s\n' 'const a = { reject%Unauthorized: true };' >"$tree/TEST-good.ts"
  printf '%s\n' 'requests.get("https://test.invalid", ver%ify="/TEST/ca.pem")' >"$tree/TEST-good.py"
  printf '%s\n' 'quarkus.tls.trust-%all=false' >"$tree/TEST-good.properties"
  sed -i 's/%//g' "$tree"/TEST-[gG]ood.*
}

rule=docvault-skipped-certificate-python
fault() { printf 'requests.get("https://test.invalid", ver%s=False)' ify; }
# Only our own rule knows this one, so an exception for one rule is enough.
own_fault() { printf 'pool = Pool(assert_%s=False)' hostname; }
comment() { printf '  # no%s' semgrep; }

mkdir -p "$tree/ci" "$tree/deploy"
git init -q --object-format=sha256 -b TEST "$tree"
cp -R ci/semgrep.sh ci/foreign-images.sh ci/semgrep "$tree/ci"
cp deploy/images.lock "$tree/deploy"
fault >"$tree/TEST-old.py"
save
base=$(git -C "$tree" rev-parse HEAD)
# As in a workflow: only the real folder has this name. Here master repaired the old finding after the
# branch began, so a scan that compares with the newest commit of master would name it.
master=refs/remotes/origin/master
rm "$tree/TEST-old.py"
save
git -C "$tree" update-ref "$master" HEAD
git -C "$tree" reset -q --hard "$base"

good
printf '%s%s: %s only a test server\n' "$(own_fault)" "$(comment)" "$rule" >"$tree/TEST-exception.py"
printf '#%s: %s only a test server\n%s\n' "$(comment | tr -d ' #' | sed 's/^/ /')" "$rule" "$(own_fault)" >"$tree/TEST-exception-above.py"
save
scan "an old finding, good code and exceptions with a reason" 0 pull_request "$master"
same "no finding is named" no "$(found 'FOUND ')"

plant_all
printf 'import subprocess\nsubprocess.call(input(), shell=%s)\n' True >"$tree/TEST-standard.py"
save
scan "new findings" 1 pull_request "$master"
while IFS= read -r place; do
  same "found: $place" yes "$(found "FOUND $place")"
done <"$work/planted"
same "the standard rules run too" yes "$(found 'FOUND TEST-standard\.py:2: python\.')"
same "the old finding is not named" no "$(found 'FOUND TEST-old\.py')"
same "good code is not named" no "$(found 'FOUND [^ ]*TEST-[gG]ood')"
same "a line with an exception is not named" no "$(found 'FOUND TEST-exception')"
same "the text of a line is not printed" 0 "$(grep -c 'test\.invalid' "$work/out" || true)"

scan "the weekly run is green" 0 schedule ""
same "the weekly run shows the old finding" yes "$(found 'FOUND TEST-old\.py:1:')"
same "the weekly run shows the new ones" yes "$(found 'FOUND TEST-bad\.py:1:')"

printf '%s%s\n' "$(fault)" "$(comment)" >"$tree/TEST-no-rule.py"
printf '%s%s: %s\n' "$(fault)" "$(comment)" "$rule" >"$tree/TEST-no-reason.py"
save
scan "exceptions without a rule or a reason, and a base that does not exist" 1 push "$(printf '0%.0s' {1..64})"
same "an exception without a rule" yes "$(found 'HEAD:TEST-no-rule\.py:1:')"
same "an exception without a reason" yes "$(found 'HEAD:TEST-no-reason\.py:1:')"
same "a good exception is not named" no "$(found 'HEAD:TEST-exception')"
same "without a base the old finding counts" yes "$(found 'FOUND TEST-old\.py:1:')"

scan "a wrong call" 2 pull_request

echo "$cases cases, $red red"
[[ $cases -gt 0 && $red -eq 0 ]]
