#!/usr/bin/env bash
# E02-14. Builds, saves and opens the index in all forms, then looks for the smallest heap that opens it.
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p classes out
javac -proc:none -cp 'lib/*' -d classes java/*.java

words=lib/words
broad=1.0     # many different words, the hard case
like_book=1.3 # as many different words as a real book
run() { timeout "${limit:-600}" java "${heap:--Xmx4g}" "${gc:--XX:+UseG1GC}" -cp 'classes:lib/*' Main "$@"; }

{
  echo "MACHINE $(nproc) CPU, $(free -m | awk '/^Mem:/ {print $2}') MiB, $(lscpu | sed -n 's/^Model name: *//p'), $(. /etc/os-release && echo "$PRETTY_NAME")"
  java -version 2>&1 | sed 's/^/MACHINE /'
  for s in "$broad" "$like_book"; do run curve "$words" "$s"; done

  run build "$words" 2500 FULL "$broad" out/2500-full
  run build "$words" 25000 FULL "$broad" out/25000-full
  run build "$words" 2500 WORDS "$broad" out/2500-words
  run build "$words" 25000 WORDS "$broad" out/25000-words
  run build "$words" 25000 NONE "$broad" out/25000-none
  run build "$words" 25000 FULL "$like_book" out/25000-full-book

  for row in 2500-full:FULL 25000-full:FULL 2500-words:WORDS 25000-words:WORDS 25000-none:NONE 25000-full-book:FULL; do
    run open "out/${row%:*}" "${row#*:}" default
  done
  run open out/25000-full FULL small-blocks
  gc=-XX:+UseSerialGC run open out/25000-full FULL default

  # The heap of the whole process, so about 10 MiB more than the index alone.
  for row in 25000-full:FULL 25000-full-book:FULL 25000-words:WORDS 25000-none:NONE; do
    for collector in G1 Serial; do
      for blocks in default small-blocks; do
        smallest=none
        for size in 768 640 512 448 384 320 288 256 224 192 160 128 96; do
          code=0
          limit=90 heap="-Xmx${size}m" gc="-XX:+Use${collector}GC" \
            run fits "out/${row%:*}" "${row#*:}" "$blocks" >out/fits.log 2>&1 || code=$?
          if grep -q 'marker found: 1' out/fits.log; then
            smallest=$size
          else
            # No other reason counts. A run over 90 s only collects garbage, so it does not fit either.
            grep -q OutOfMemoryError out/fits.log || [ "$code" = 124 ] || { cat out/fits.log; exit 1; }
            break
          fi
        done
        echo "RESULT smallest-heap folder=${row%:*} gc=$collector blocks=$blocks mib=$smallest"
      done
    done
  done
} | tee out/result.txt

{
  echo '### E02-14 Index'
  echo '```text'
  cat out/result.txt
  echo '```'
} >>"${GITHUB_STEP_SUMMARY:-/dev/null}"
