#!/usr/bin/env bash
# Looks for secrets and private data with gitleaks: its standard rules and our rules in
# .gitleaks.toml. Scans the repository of the current folder.
#
#   ci/secret-scan.sh            every commit that HEAD can reach
#   ci/secret-scan.sh --staged   only the staged changes, for ci/hooks/pre-commit
#
# Exit code 0: nothing found. 1: a finding. 2: the scan did not run or is not complete.
# A finding is printed with its rule, file, line and commit, never with its value.
# Not read: binary files, file names and the text of commit messages.
set -euo pipefail

version=8.30.1
# The rules file that is built into this version. The script reads it out of the checked program.
rules_size=97731
rules_sha256=e163e53b9e7e8a8511e77271e2b323ed057759542a6d988258afe3a1fa329caf
# Values without TEST- or CANARY- that .gitleaks.toml may name (part 01, section 7.1).
published="000G-40R4-0M30-E209-185G-R38E-1W81-24GK"
published+=" 000G-40R4-0M30-E209-185G-R38E-1W81-24GK-FVAM"
published+=" 000G-40R4-0M30-E209-185G-R38E-1W81-24GK-PKBN"
published+=" 000G40R40M30E209185GR38E1W8124GKPKBN"

config=$(cd "$(dirname "$0")/.." && pwd)/.gitleaks.toml
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

fail() {
  echo "secret-scan: $1" >&2
  exit 2
}

sha256() {
  if command -v sha256sum >/dev/null; then sha256sum; else shasum -a 256; fi | cut -d ' ' -f 1
}

# Each line must have one of the known forms.
check_config() {
  awk -v published="$published" '
    function bad(why) {
      printf "secret-scan: .gitleaks.toml, line %d: %s\n", NR, why
      wrong = 1
    }
    function end_of_part() {
      if (part == "[[allowlists]]" && (reasons != 1 || rules != 1 || values != 1))
        bad("the exception above needs one reason, one targetRules and one value")
    }
    BEGIN {
      count = split(published, list, " ")
      for (i = 1; i <= count; i++) known[list[i]] = 1
    }
    { sub(/\r$/, "") }
    /^(#.*)?$/ { next }
    /^\[/ {
      end_of_part()
      part = $0
      reasons = rules = values = 0
      if (part != "[extend]" && part != "[[rules]]" && part != "[[allowlists]]") bad("unknown part")
      next
    }
    part == "" && /^(title|minVersion) = "[^"]*"$/ { next }
    part == "[extend]" && $0 == "path = \"standard-rules.toml\"" { extended = 1; next }
    # Another ID could replace a standard rule.
    part == "[[rules]]" && /^id = "docvault-[a-z-]+"$/ { next }
    part == "[[rules]]" && /^description = "[^"]+"$/ { next }
    part == "[[rules]]" && /^regex = \047\047\047.+\047\047\047$/ { next }
    part == "[[rules]]" && /^keywords = \["[^"]+"\]$/ { next }
    part == "[[rules]]" && /^entropy = [0-9.]+$/ { next }
    part == "[[allowlists]]" && /^description = "[^"]+"$/ { reasons++; next }
    part == "[[allowlists]]" && /^targetRules = \["[a-z0-9-]+"\]$/ { rules++; next }
    part == "[[allowlists]]" && /^regexes = \[\047\047\047\^.+\$\047\047\047\]$/ {
      values++
      value = substr($0, 16, length($0) - 20)
      plain = value
      gsub(/\\\./, "", plain)
      if (plain !~ /^[0-9A-Za-z: _-]+$/) bad("an exception is one exact value, not a pattern")
      else if (value !~ /^(TEST|CANARY)-/ && !(value in known))
        bad("the value of an exception starts with TEST- or CANARY-")
      next
    }
    { bad("this line is not permitted here") }
    END {
      end_of_part()
      if (!extended) bad("the standard rules are missing")
      exit wrong
    }
  ' "$config" >&2 || fail "the exceptions or rules are not valid"
}

# SHA-256 from gitleaks_8.30.1_checksums.txt of the release on GitHub.
get_gitleaks() {
  local file sum cache archive
  case "$(uname -s)-$(uname -m)" in
    Linux-x86_64)
      file=linux_x64.tar.gz
      sum=551f6fc83ea457d62a0d98237cbad105af8d557003051f41f3e7ca7b3f2470eb
      ;;
    Linux-aarch64)
      file=linux_arm64.tar.gz
      sum=e4a487ee7ccd7d3a7f7ec08657610aa3606637dab924210b3aee62570fb4b080
      ;;
    Darwin-x86_64)
      file=darwin_x64.tar.gz
      sum=dfe101a4db2255fc85120ac7f3d25e4342c3c20cf749f2c20a18081af1952709
      ;;
    Darwin-arm64)
      file=darwin_arm64.tar.gz
      sum=b40ab0ae55c505963e365f271a8d3846efbc170aa17f2607f13df610a9aeb6a5
      ;;
    MINGW*-x86_64 | MSYS*-x86_64)
      file=windows_x64.zip
      sum=d29144deff3a68aa93ced33dddf84b7fdc26070add4aa0f4513094c8332afc4e
      ;;
    *) fail "no gitleaks for this system" ;;
  esac
  file=gitleaks_${version}_$file
  cache=${XDG_CACHE_HOME:-$HOME/.cache}/docvault
  archive=$cache/$file
  if [[ ! -f $archive || $(sha256 <"$archive") != "$sum" ]]; then
    mkdir -p "$cache"
    curl -fsSL --retry 3 --retry-delay 5 --retry-all-errors -o "$work/archive" \
      "https://github.com/gitleaks/gitleaks/releases/download/v$version/$file" ||
      fail "cannot download $file"
    [[ $(sha256 <"$work/archive") == "$sum" ]] || fail "$file has a wrong SHA-256"
    mv "$work/archive" "$archive"
  fi
  mkdir "$work/bin"
  case $file in
    *.zip)
      unzip -q "$archive" -d "$work/bin"
      gitleaks=$work/bin/gitleaks.exe
      ;;
    *)
      tar -xzf "$archive" -C "$work/bin"
      gitleaks=$work/bin/gitleaks
      ;;
  esac
}

# The standard rules skip many paths, for example *.svg and package-lock.json. We skip none, and a
# setting cannot switch these lists off. So each list that looks only at the path is cut out of a
# copy of the rules.
write_standard_rules() {
  local start
  start=$(LC_ALL=C grep -abo '# This file has been auto-generated. Do not edit manually.' "$gitleaks" |
    head -n 1 | cut -d : -f 1) || true
  [[ -n $start ]] || fail "gitleaks holds no rules file"
  # "head" ends first, so "tail" may stop with an error. The SHA-256 decides.
  { tail -c "+$((start + 1))" "$gitleaks" 2>/dev/null || true; } | head -c "$rules_size" >"$work/original.toml"
  [[ $(sha256 <"$work/original.toml") == "$rules_sha256" ]] || fail "the rules of gitleaks have a wrong SHA-256"
  awk '
    $0 == "[[rules.allowlists]]" { held = 1; next }
    /^\[/ { global = ($0 == "[allowlist]") }
    (global || held) && /^paths = \[$/ { skip = 1; held = 0 }
    held { print "[[rules.allowlists]]"; held = 0 }
    !skip
    skip && /^\]$/ { skip = 0 }
  ' "$work/original.toml" >"$work/standard-rules.toml"
}

scan() { # arguments of gitleaks
  local code=0 no_attributes
  # shellcheck disable=SC2016 # a template of gitleaks, not of the shell
  echo '{{range .}}FOUND {{.RuleID}} {{printf "%q" .File}} line {{.StartLine}}{{if .Commit}} commit {{.Commit}}{{end}}
{{end}}' >"$work/report.template"
  # Settings of the user must not change what "git log" prints. "./" keeps gitleaks from skipping a
  # file of the repository that has the name of the configuration.
  : >"$work/no-git-config"
  # A line like "*.txt -diff" in .gitattributes hides the text of a file. So Git reads the attributes
  # from an empty tree. Git before 2.41 does not know this setting; CI has a newer one.
  no_attributes=$(git -C "$root" hash-object -t tree --stdin </dev/null)
  cp "$config" "$work/rules.toml"
  (
    cd "$work"
    GIT_CONFIG_NOSYSTEM=1 GIT_CONFIG_GLOBAL="$work/no-git-config" GIT_ATTR_SOURCE="$no_attributes" \
      "$gitleaks" git --no-banner --no-color --config ./rules.toml --ignore-gitleaks-allow --redact --exit-code 3 \
      --report-format template --report-template report.template --report-path report.txt \
      "$@" "$root"
  ) >"$work/out" 2>&1 || code=$?
  [[ ! -s $work/report.txt ]] || sort -u "$work/report.txt"
  # gitleaks also ends with 0 when Git stopped in the middle.
  if [[ $code -ne 0 && $code -ne 3 ]] || grep -qE ' (ERR|FTL) ' "$work/out"; then
    cat "$work/out" >&2
    fail "gitleaks ended with exit code $code, the scan is not complete"
  fi
  found=$code
}

[[ $# -eq 0 || $* == --staged ]] || fail "usage: $0 [--staged]"
root=$(git rev-parse --show-toplevel) || fail "this folder is not a Git repository"
[[ ! -e $root/.gitleaksignore ]] || fail ".gitleaksignore is not permitted, use .gitleaks.toml"
check_config
if [[ $# -eq 0 ]]; then
  [[ $(git rev-parse --is-shallow-repository) == false ]] || fail "the history is not complete"
fi
get_gitleaks
write_standard_rules

if [[ $# -eq 1 ]]; then
  scan --staged
  what="the staged changes"
else
  # Without --diff-merges, Git shows nothing for a merge commit, also when the merge adds a value.
  scan --log-opts "--full-history --diff-merges=first-parent HEAD"
  commits=$(sed -nE 's/.* ([0-9]+) commits scanned\..*/\1/p' "$work/out")
  [[ ${commits:-0} -gt 0 ]] || fail "0 commits were scanned"
  what="$commits commits"
fi

if [[ $found -ne 0 ]]; then
  echo "secret-scan: found a value in $what. The value is not printed; look at the place"
  exit 1
fi
echo "secret-scan: $what scanned, nothing found"
