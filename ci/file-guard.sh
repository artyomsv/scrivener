#!/usr/bin/env bash
# Refuses documents, pictures and XML files outside their permitted places, and each file over
# 5 MB (part 09, sections 2 and 6). Checks the repository of the current folder.
#
#   ci/file-guard.sh            all files of the commit HEAD
#   ci/file-guard.sh --staged   only the staged files, for ci/hooks/pre-commit
#
# Exit code 0: nothing refused. 1: a file is refused, one line per file. 2: the check did not run.
set -euo pipefail

max_bytes=5000000
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

fail() {
  echo "file-guard: $1" >&2
  exit 2
}

# The permitted places. A new row needs a reason.
is_permitted() { # kind, path
  case "$1 $2" in
    *" testdata/"*) ;;                         # made, formats and official samples
    "picture design/"*) ;;                     # brand and reference pictures of the design
    "xml gradle/verification-metadata.xml") ;; # hashes of the dependencies, no tax content
    *) return 1 ;;
  esac
}

# The first bytes decide before the name, so a renamed document is found too.
kind_of() { # path, first 12 bytes as hex
  case $2 in
    255044462d* | d0cf11e0*) echo document ;;                               # PDF, old Office
    ffd8ff* | 89504e47* | 47494638*) echo picture ;;                        # JPEG, PNG, GIF
    49492a00* | 4d4d002a* | 52494646????????57454250) echo picture ;;       # TIFF, WebP
    ????????667479706865* | ????????667479706d* | ????????6674797061766966) # HEIC, HEIF, AVIF
      # MP4 also starts with "m". It is no document, but nobody needs a film here.
      echo picture
      ;;
    *)
      shopt -s nocasematch
      case $1 in
        *.pdf | *.doc | *.docx | *.xls | *.xlsx | *.odt | *.ods) echo document ;;
        *.jpg | *.jpeg | *.png | *.heic | *.heif | *.gif | *.tif | *.tiff | *.webp) echo picture ;;
        *.xml) echo xml ;;
      esac
      ;;
  esac
}

checked=0
refused=0
refuse() { # path, reason
  refused=$((refused + 1))
  printf 'REFUSED %q: %s\n' "$1" "$2"
}

check() { # object ID, path
  local size first kind
  checked=$((checked + 1))
  size=$(git cat-file -s "$1") || fail "cannot read a file"
  # "head" ends first, so Git may stop with an error. The line above proved that the file exists.
  first=$({ git cat-file blob "$1" 2>/dev/null || true; } | head -c 12 | od -An -v -tx1 | tr -d ' \n')
  kind=$(kind_of "$2" "$first")
  if [[ -n $kind ]] && ! is_permitted "$kind" "$2"; then
    refuse "$2" "$kind outside its permitted places, see ci/file-guard.sh"
  fi
  if [[ $size -gt $max_bytes ]]; then refuse "$2" "$size bytes, the limit is $max_bytes"; fi
}

[[ $# -eq 0 || $* == --staged ]] || fail "usage: $0 [--staged]"
root=$(git rev-parse --show-toplevel) || fail "this folder is not a Git repository"
cd "$root"

# A submodule (mode 160000) has no content here.
if [[ $# -eq 1 ]]; then
  git diff --cached --raw -z --no-renames --no-abbrev --diff-filter=d >"$work/files" || fail "cannot list the files"
  while IFS=' ' read -r -d '' _ mode _ id _ && IFS= read -r -d '' path; do
    [[ $mode == 160000 ]] || check "$id" "$path"
  done <"$work/files"
else
  git ls-tree -r -z --full-tree HEAD >"$work/files" || fail "cannot list the files"
  while IFS= read -r -d '' entry; do
    IFS=' ' read -r mode _ id <<<"${entry%%$'\t'*}"
    [[ $mode == 160000 ]] || check "$id" "${entry#*$'\t'}"
  done <"$work/files"
  [[ $checked -gt 0 ]] || fail "0 files were checked"
fi

echo "file-guard: $checked files checked, $refused findings"
[[ $refused -eq 0 ]]
