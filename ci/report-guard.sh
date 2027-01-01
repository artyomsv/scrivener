#!/usr/bin/env bash
# Checks a folder with reports of browser tests before its upload (part 11, section 7.8). Everybody
# with an account can load the artifacts of this repository, and a trace holds pages and typed text.
#
#   ci/report-guard.sh <report folder> <secrets folder of the stack>
#
# It also looks inside each ZIP file, whatever its name is. It prints the name of a file and the rule,
# never the value that it found. The text inside a picture is not read.
# Exit code 0: the folder can be uploaded. 1: a finding. 2: the check did not run. So a workflow
# uploads only after 0. ci/report-upload.sh asks this script and says the answer in the summary of the job.
set -euo pipefail
export LC_ALL=C # Files can hold any bytes.

max_bytes=80000000
max_unpacked=200000000

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
findings=0
checked=0
unpacked=0

fail() {
  echo "report-guard: $1" >&2
  exit 2
}

found() { # name, rule
  local name
  name=$(printf '%q' "$1")
  if has_secret <<<"$1"; then name="(a name with a secret)"; fi
  echo "FOUND $name: $2"
  findings=$((findings + 1))
}

# One value per line. A key file has many lines, and each of them is a value.
read_secrets() { # folder
  local file
  : >"$work/codes"
  find -L "$1" -type f -print0 >"$work/secret-files" || fail "cannot read the secrets folder"
  while IFS= read -r -d '' file; do
    # "-----BEGIN" is no value, and a very short text is found everywhere.
    tr -d '\r' <"$file" | grep -aE '.{8}' | grep -avE '^-----' >>"$work/secrets" ||
      fail "a file of the secrets folder has no value with 8 characters or more"
    { tr -d '\r' <"$file" | grep -axE '[0-9]{6}' || [[ $? -eq 1 ]]; } >>"$work/codes"
  done <"$work/secret-files"
  [[ -s $work/secrets ]] || fail "the secrets folder is empty"
}

has_secret() { # reads standard input
  local code=0
  grep -aqF -f "$work/secrets" || code=$?
  [[ $code -le 1 ]] || fail "cannot search for the secrets"
  return "$code"
}

# A one-time code is short, and the numbers of a trace can hold the same digits. So only the text of a
# page is searched, and only for the whole word. Tests with a login have no trace.
has_code() { # reads standard input
  local code=0
  grep -aqwF -f "$work/codes" || code=$?
  [[ $code -le 1 ]] || fail "cannot search for the one-time codes"
  return "$code"
}

# A vault code or a recovery key is new in each run and stands in no file, so only its form is known
# (part 01, section 7.1).
has_unlock_code() { # reads standard input
  local count group='[0-9A-HJKMNP-TV-Z]{4}' space='(?:\s|\\[nrt])' sheet
  # The first 8 groups are the whole secret, and on a sheet they stand without "-". On the sheet of a
  # recovery key, other words stand before the last group. The same kind of sign stands between all
  # groups: "-", white space or nothing. Else an ID beside a word looks like a sheet. The row of all
  # characters, which is in our script, and a long number are no code.
  sheet='(?<![0-9A-Za-z-])(?!0123456789ABCDEFGHJKMNPQRSTVWXYZ)'
  sheet+="(?!(?:(?:-|$space)*+[0-9]){32})$group(?:(?:-$group){7}|(?:$space++$group){7}|(?:$group){7})"
  # A trace writes a colour as "\u001b[7m", and one of them can stand inside a code. A
  # sheet can have two lines, so "-z" reads all lines as one text.
  # The packed bytes of a picture with one colour can be "DDDD..." or "VJVJ...". A code is made by
  # chance, and only one of about 10^14 has less than 8 different signs. Each find is one line for "awk".
  count=$(sed -E 's/(\x1b|\\u001b)\[[0-9;]*m//gI' |
    { grep -zaoP "$group(-$group){8}|$sheet" || [[ $? -eq 1 ]]; } | tr '\n\0' ' \n' |
    awk '{ gsub(/[^0-9A-Z]/, ""); split("", seen); different = 0
        for (i = 1; i <= length($0); i++) if (!seen[substr($0, i, 1)]++) different++
        if (different >= 8) count++ }
      END { print count + 0 }') || fail "cannot search for the vault codes"
  [[ $count -gt 0 ]]
}

# Prints the addresses that are not permitted. An address can be written in JSON or inside the query
# of another address, so ":\/\/" and "%3A%2F%2F" count too.
foreign_addresses() { # reads standard input
  sed -E 's/%25/%/g; s/%3a/:/gI; s/%2f/\//gI; s/\\u002f/\//gI; s/\\\//\//g' |
    { grep -aoiE '[a-z][a-z0-9+.-]+://([^]/?#"<>\\@[:space:]]*@)?(\[[0-9a-f:.]+|[a-z0-9._-]{3,})' || [[ $? -eq 1 ]]; } |
    { grep -aviE "$permitted" || [[ $? -eq 1 ]]; }
}

# The page of Chromium for a failed request, the names of XML languages, and the texts of React.
# Nothing loads the last two.
permitted='^[a-z][a-z0-9+.-]+://([^@]*@)?([a-z0-9-]+\.)*localhost$'
permitted+='|^chrome-error://chromewebdata$|^http://www\.w3\.org$|^https://react\.dev$'

is_known_type() { # place, path in the folder or in the ZIP file
  case "$1 $2" in
    "report "*.zip | "report "*.png | "report "*.md) ;;
    "report .last-run.json" | "report "*/.last-run.json) ;;
    "zip "*.trace | "zip "*.network | "zip "*.stacks | "zip src/"*.ts | "zip screencast/"*.jpeg) ;;
    "zip resources/"*.html | "zip resources/"*.css | "zip resources/"*.js | "zip resources/"*.json) ;;
    "zip resources/"*.txt | "zip resources/"*.bin | "zip resources/"*.dat) ;;
    "zip resources/"*.png | "zip resources/"*.jpg | "zip resources/"*.jpeg | "zip resources/"*.webp) ;;
    "zip resources/"*.svg | "zip resources/"*.ico | "zip resources/"*.woff2) ;;
    # Playwright names an attachment only by its SHA-1.
    "zip attachments/"*) [[ $2 =~ ^attachments/[0-9a-f]{40}$ ]] ;;
    *) return 1 ;;
  esac
}

check_zip() { # file, name for the log
  local size folder
  size=$(unzip -Zt "$1" 2>/dev/null | sed -nE 's/.* ([0-9]+) bytes uncompressed.*/\1/p') || true
  if [[ ! $size =~ ^[0-9]{1,15}$ ]]; then
    found "$2" "this ZIP file cannot be read"
    return
  fi
  unpacked=$((unpacked + size))
  if [[ $unpacked -gt $max_unpacked ]]; then
    found "$2" "the unpacked files are over the limit of $max_unpacked bytes"
    return
  fi
  folder=$(mktemp -d "$work/zip.XXXXXX")
  # With a password "unzip" does not ask for one. Two files with one name would hide the first.
  if ! unzip -q -o -P TEST "$1" -d "$folder" >/dev/null 2>&1 </dev/null ||
    [[ $(unzip -Z1 "$1" | grep -vc '/$') -ne $(find "$folder" ! -type d -printf x | wc -c) ]]; then
    found "$2" "this ZIP file cannot be read"
    return
  fi
  check_folder "$folder" zip "$2:"
}

check_file() { # folder, place, path, name for the log
  local file=$1/$3
  checked=$((checked + 1))
  if [[ -L $file || ! -f $file ]]; then
    found "$4" "no normal file"
    return
  fi
  if has_secret <<<"$3"; then found "$4" "a secret of the stack in the name"; fi
  is_known_type "$2" "$3" || found "$4" "file type is not permitted"
  if has_secret <"$file"; then found "$4" "a secret of the stack"; fi
  if [[ $3 == *.md ]] && has_code <"$file"; then found "$4" "a one-time code"; fi
  if has_unlock_code <"$file"; then found "$4" "a vault code or a recovery key"; fi
  foreign_addresses <"$file" >"$work/addresses" || fail "cannot search for addresses"
  if [[ -s $work/addresses ]]; then
    found "$4" "an address that is not *.localhost"
  fi
  if [[ $(head -c 4 "$file" | od -An -tx1 | tr -d ' \n') == 504b0304 ]]; then
    check_zip "$file" "$4"
  elif [[ $3 == *.zip ]]; then
    found "$4" "this ZIP file cannot be read"
  fi
}

check_folder() { # folder, place, start of the names in the log
  local path list
  list=$(mktemp "$work/list.XXXXXX")
  find "$1" ! -type d -printf '%P\0' >"$list" || fail "cannot list the files"
  while IFS= read -r -d '' path; do
    check_file "$1" "$2" "$path" "$3$path"
  done <"$list"
}

[[ $# -eq 2 ]] || fail "usage: $0 <report folder> <secrets folder>"
[[ -d $1 ]] || fail "there is no report folder"
[[ -d $2 ]] || fail "there is no secrets folder"
read_secrets "$2"

# A search that finds nothing must first find a planted text.
head -n 1 "$work/secrets" | sed 's/.*/TEST&TEST/' | has_secret || fail "the search finds no secret"
[[ -n $(foreign_addresses <<<'"https:\/\/TEST.invalid"') ]] || fail "the search finds no address"

size=$(find "$1" -type f -printf '%s\n' | awk '{ sum += $1 } END { printf "%d", sum }')
echo "report-guard: the folder has $size bytes of $max_bytes"
if [[ $size -gt $max_bytes ]]; then
  found "the folder" "$size bytes, the limit is $max_bytes"
fi
check_folder "$1" report ""
[[ $checked -gt 0 ]] || fail "the report folder is empty"

echo "report-guard: $checked files checked, $findings findings"
[[ $findings -eq 0 ]]
