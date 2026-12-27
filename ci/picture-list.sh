#!/usr/bin/env bash
# Keeps the pictures of the browser tests small on a pull request: only the pages that differ from master are
# uploaded (part 11, section 7.8).
#
#   ci/picture-list.sh write <folder with pictures> <file>   at the end of a green job on master: name and SHA-256
#                                                            of each picture, and the run that has them
#   ci/picture-list.sh drop <folder with pictures> <file>    on a pull request: deletes each page whose pictures
#                                                            are all equal to the list. Prints one line for the
#                                                            summary, with each other picture
#
# A page is all pictures with the same number, like "p02". Without a number it is the name without language,
# colours and size. When one picture of a page is new, missing or different, all of this page stay. In each
# doubt about the list all pictures stay. The list only helps to see less: no gate reads it.
# Exit code 0: done, also with no picture. 2: wrong call, or a picture cannot be read or deleted.
set -euo pipefail

# GitHub deletes the pictures of master after 7 days (retention-days in images.yml). A pull request can be read
# two days after its run.
max_days=5

fail() {
  echo "picture-list: $1" >&2
  exit 2
}

hashes() { # folder. "<hash> <name>" of each picture. A file with another name is not in the list, so it stays
  local file name hash
  for file in "$1"/*.png; do
    name=${file##*/}
    if [[ -L $file || ! -f $file || ! $name =~ ^[a-z0-9-]+\.png$ ]]; then continue; fi
    hash=$(sha256sum <"$file") || return 1
    echo "${hash%% *} $name"
  done
}

keep_all() {
  echo "No picture is left out: $1."
  exit 0
}

[[ $# -eq 3 ]] || fail "usage: $0 write|drop <folder with pictures> <file>"
export LC_ALL=C
folder=$2
list=$3
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
hashes "$folder" >"$work/ours" || fail "cannot read a picture"
count=$(wc -l <"$work/ours")

case $1 in
  write)
    [[ ${GITHUB_RUN_ID:-} =~ ^[0-9]+$ ]] || fail "no number of this run"
    if [[ $count -eq 0 ]]; then
      echo "picture-list: there is no picture, so there is no list"
      exit 0
    fi
    mkdir -p "$(dirname "$list")"
    {
      echo "pictures 1 $GITHUB_RUN_ID $(date -u +%s)"
      cat "$work/ours"
      echo "end $count"
    } >"$list"
    echo "picture-list: wrote $count pictures"
    ;;
  drop)
    [[ -f $list && ! -L $list ]] || keep_all "there is no list of master"
    # The last line shows that the list is whole.
    awk '
      NR == 1 { if ($0 !~ /^pictures 1 [0-9]+ [0-9]+$/) bad = 1; next }
      ended || NF > 2 { bad = 1 }
      $1 == "end" { ended = 1; if ($2 != NR - 2) bad = 1; next }
      $0 !~ /^[0-9a-f]+ [a-z0-9-]+\.png$/ || length($1) != 64 || seen[$2]++ { bad = 1 }
      END { exit (bad || !ended || NR < 3) }' "$list" || keep_all "the list of master is broken"
    read -r _ _ run written <"$list"
    age=$(($(date -u +%s) - 10#$written))
    [[ $age -ge 0 && $age -le $((max_days * 86400)) ]] || keep_all "the list of master is too old"
    sed '1d;$d' "$list" >"$work/theirs"
    awk '
      function page(name) {
        if (match(name, /(^|-)p[0-9][0-9]-/)) {
          name = substr(name, RSTART, RLENGTH)
          gsub(/-/, "", name)
          return name
        }
        sub(/\.png$/, "", name)
        while (sub(/-(de|en|dark|light|phone|desktop|[0-9]+)$/, "", name)) {}
        return name
      }
      NR == FNR { theirs[$2] = $1; next }
      { ours[$2] = $1; if (!($2 in theirs) || theirs[$2] != $1) differs[page($2)] = 1 }
      END {
        for (name in theirs) if (!(name in ours)) { differs[page(name)] = 1; print "missing", name }
        for (name in ours) {
          if (!(name in theirs)) print "new", name
          else if (theirs[name] != ours[name]) print "different", name
          if (!(page(name) in differs)) print "equal", name
        }
      }' "$work/theirs" "$work/ours" | sort >"$work/result"
    sed -n 's/^equal //p' "$work/result" >"$work/equal"
    equal=$(wc -l <"$work/equal")
    while read -r name; do rm "$folder/$name" || fail "cannot delete a picture"; done <"$work/equal"
    text="$equal of $count pictures belong to pages that are equal on master, so they are left out."
    text+=" They are in [this run](https://github.com/artyomsv/scrivener/actions/runs/$run)."
    # A page that no test compares any more must be seen too.
    for word in different new missing; do
      names=$(awk -v word="$word" '$1 == word { sub(/\.png$/, "", $2); printf "%s%s", mark, $2; mark = ", " }' "$work/result")
      if [[ -n $names ]]; then text+=" ${word^}: $names."; fi
    done
    echo "$text"
    ;;
  *) fail "usage: $0 write|drop <folder with pictures> <file>" ;;
esac
