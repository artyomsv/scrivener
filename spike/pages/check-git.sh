#!/usr/bin/env bash
# No made or hostile file is in Git. Use: check-git.sh <folder with made files>
set -euo pipefail
made=${1:?}
tracked=$(git ls-files .)
[[ -n $tracked ]] || { echo "git lists no file" >&2; exit 1; }
if grep -E '\.(pdf|png|jpe?g)$|eicar' <<< "$tracked"; then
  echo "a made file is in Git" >&2; exit 1
fi
# The full test text must be in the made file (the search works) and in no tracked file.
needle=$(tail -c 37 "$made/hostile/eicar.txt")
grep -qF -- "$needle" "$made/hostile/eicar.txt"
if git grep -qF -e "$needle" -- :/; then
  echo "the full virus test text is in Git" >&2; exit 1
fi
echo "$(wc -l <<< "$tracked") tracked files, none of them is a made file"
