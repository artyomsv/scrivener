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

  run build "$words" 2500 FULL "$broad" out/2500-full default
  run build "$words" 25000 FULL "$broad" out/25000-full default
  run build "$words" 2500 WORDS "$broad" out/2500-words default
  run build "$words" 25000 WORDS "$broad" out/25000-words default
  run build "$words" 25000 NONE "$broad" out/25000-none default
  run build "$words" 25000 FULL "$like_book" out/25000-full-book default

  for row in 2500-full:FULL 25000-full:FULL 2500-words:WORDS 25000-words:WORDS 25000-none:NONE 25000-full-book:FULL; do
    run open "out/${row%:*}" "${row#*:}" default
  done
  run open out/25000-full FULL small-blocks
  gc=-XX:+UseSerialGC run open out/25000-full FULL default

  # The files were written a moment ago, so the runs above read them from the memory of Linux. Here from the disk.
  for _ in 1 2 3; do
    sync
    echo 3 | sudo tee /proc/sys/vm/drop_caches >/dev/null
    run open out/25000-full FULL default | grep 'RESULT open-first' | sed 's/^RESULT/RESULT cold-disk/'
  done

  # Normal use: a full index in which one document of five gets new pages.
  run change "$words" out/25000-full default
  run change "$words" out/25000-full small-blocks
  gc=-XX:+UseSerialGC run change "$words" out/25000-full default
  for row in G1:default G1:small-blocks Serial:default; do
    smallest=none
    for size in 768 640 512 448 384 352 320 288 256 224; do
      code=0
      limit=240 heap="-Xmx${size}m" gc="-XX:+Use${row%:*}GC" \
        run change "$words" out/25000-full "${row#*:}" >out/fits.log 2>&1 || code=$?
      if [ "$code" = 0 ] && grep -q 'RESULT check' out/fits.log; then
        smallest=$size
      else
        grep -q OutOfMemoryError out/fits.log || [ "$code" = 124 ] || { cat out/fits.log; exit 1; }
        break
      fi
    done
    echo "RESULT smallest-heap-change gc=${row%:*} blocks=${row#*:} mib=$smallest (with the page maker)"
  done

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

  # The same for a complete rebuild. This heap also holds the word lists of the page maker.
  for row in G1:default G1:small-blocks Serial:default; do
    smallest=none
    for size in 768 640 512 448 384 352 320 288 256 224; do
      code=0
      limit=240 heap="-Xmx${size}m" gc="-XX:+Use${row%:*}GC" \
        run build "$words" 25000 FULL "$broad" out/rebuild "${row#*:}" >out/fits.log 2>&1 || code=$?
      if [ "$code" = 0 ] && grep -q 'RESULT saved' out/fits.log; then
        smallest=$size
        maker=$(sed -n 's/.*heap_of_the_page_maker_mib=//p' out/fits.log)
        seconds=$(sed -n 's/.* seconds=\([0-9.]*\).*/\1/p' out/fits.log)
      else
        grep -q OutOfMemoryError out/fits.log || [ "$code" = 124 ] || { cat out/fits.log; exit 1; }
        break
      fi
    done
    echo "RESULT smallest-heap-rebuild gc=${row%:*} blocks=${row#*:} mib=$smallest page_maker_mib=$maker seconds=$seconds"
  done
} | tee out/result.txt

{
  echo '### E02-14 Index'
  echo '```text'
  cat out/result.txt
  echo '```'
} >>"${GITHUB_STEP_SUMMARY:-/dev/null}"
