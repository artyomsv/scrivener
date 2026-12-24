#!/usr/bin/env bash
# E02-15. 50,000,000 bytes through nginx and Quarkus in both directions. Needs the built service and Docker.
set -euo pipefail
cd "$(dirname "$0")"
rm -rf out && mkdir -p out/tls out/store

nginx_image=nginxinc/nginx-unprivileged@sha256:f5116ed4606f3eb015dd4a8e28cb9b351476dc0ad4bc6e9f93b19cec130cdf03 # 1.30-alpine
java_image=eclipse-temurin@sha256:69c2a26e9894016e274c880fa542956d005b3755f84db765145185e87405bd89 # 25-jre-alpine
size=50000000
marker=CANARY-STREAM-BODY
site=https://docvault.localhost:8443
direct=https://vault-service:9443
report=$PWD/out/result.txt

say() { echo "$*" | tee -a "$report"; }
fail() { say "FAIL: $*"; docker logs web 2>&1 | tail -20; docker logs vault-service 2>&1 | tail -40; exit 1; }
web() { curl -sS --cacert out/tls/ca.crt --resolve docvault.localhost:8443:127.0.0.1 "$@"; }
probe() { curl -sS --fail --cacert out/tls/ca.crt --resolve vault-service:9443:127.0.0.1 "$@"; }

make_files() {
  python3 - "$size" "$marker" <<'PY'
import random, sys
size, marker = int(sys.argv[1]), sys.argv[2].encode()
random.seed(1970)
with open("out/body", "wb") as file:
    for place in range(0, size, 4096):
        part = marker + random.randbytes(4096 - len(marker))
        file.write(part[:size - place])
PY
  [ "$(stat -c %s out/body)" = "$size" ] || fail "wrong body size"
  hash=$(sha256sum out/body | cut -d' ' -f1)
  openssl req -x509 -newkey ec -pkeyopt ec_paramgen_curve:P-256 -nodes -days 2 -subj /CN=TEST-ca \
    -addext basicConstraints=critical,CA:TRUE -keyout out/tls/ca.key -out out/tls/ca.crt 2>/dev/null
  openssl req -newkey ec -pkeyopt ec_paramgen_curve:P-256 -nodes -subj /CN=TEST-server \
    -keyout out/tls/tls.key -out out/tls/tls.csr 2>/dev/null
  openssl x509 -req -in out/tls/tls.csr -CA out/tls/ca.crt -CAkey out/tls/ca.key -days 2 -out out/tls/tls.crt \
    -extfile <(echo 'subjectAltName=DNS:docvault.localhost,DNS:vault-service') 2>/dev/null
  chmod 755 out out/tls && chmod 644 out/tls/*
  javac -d out/store store/Store.java
}

locked() { # the settings of part 09 for each container: read-only root, no rights, /tmp in memory
  docker run -d --network spike --read-only --cap-drop ALL --security-opt no-new-privileges "$@" >/dev/null
}

lost=0
way=content # the path of a download: content or content-waiting

start_service() { # $1: Java options
  docker rm -f vault-service >/dev/null 2>&1 || true
  locked --name vault-service --user 10010 --memory 2g --cpus 2 --tmpfs /tmp:size=128m -p 127.0.0.1:9443:8443 \
    -v "$PWD/service/build/quarkus-app:/app:ro" -v "$PWD/out/tls:/run/tls:ro" \
    "$java_image" java $1 -jar /app/quarkus-run.jar
  for _ in $(seq 60); do
    if probe "$direct/test/memory" >/dev/null 2>&1; then return; fi
    sleep 0.5
  done
  fail "the service did not start"
}

start_web() { # $1: off or on, for the buffering
  docker rm -f web >/dev/null 2>&1 || true
  bash nginx/make-conf.sh "$1" >"out/web-$1.conf"
  locked --name web --user 101 --tmpfs /tmp:size=256m,uid=101 -p 127.0.0.1:8443:8443 \
    -v "$PWD/out/web-$1.conf:/etc/nginx/conf.d/default.conf:ro" -v "$PWD/out/tls:/run/tls:ro" "$nginx_image"
  for _ in $(seq 40); do
    if [ "$(web -o /dev/null -w '%{http_code}' "$site/api/uploads/none/content" 2>/dev/null)" = 500 ]; then return; fi
    sleep 0.5
  done
  fail "nginx did not start"
}

upload() { # $1: id, rest: options of curl
  local id=$1 answer
  shift
  answer=$(web --fail-with-body -T out/body -H 'Content-Type: application/octet-stream' "$@" "$site/api/uploads/$id/content")
  [ "$answer" = "$hash" ] || fail "upload $id: $answer"
}

download() {
  local id=$1 answer
  shift
  answer=$(web --fail "$@" "$site/api/uploads/$id/$way" | sha256sum | cut -d' ' -f1)
  [ "$answer" = "$hash" ] || fail "download $id: other hash"
}

watched() { # $1: name of the run, rest: command. Sets $code to the exit code of the search
  local name=$1
  shift
  rm -f out/stop
  sudo python3 find_files.py watch "$marker" out/stop web vault-service >"out/watch-$name.txt" &
  local search=$!
  sleep 1
  "$@"
  touch out/stop
  code=0
  wait "$search" || code=$?
  sed "s/^/[$name] /" "out/watch-$name.txt" | tee -a "$report"
}

trace_start() { # writes down every file that both containers open from now on
  local pids=()
  for pid in $(docker top web -o pid | tail -n +2) $(docker top vault-service -o pid | tail -n +2); do
    pids+=(-p "$pid")
  done
  sudo strace -f -qq -yy -s 200 -e trace=open,openat,openat2,creat,memfd_create -o "out/trace-$1.txt" "${pids[@]}" &
  sleep 3
}

trace_stop() { # prints the files that were opened for writing
  sudo pkill -INT -x strace
  sleep 1
  say "[$1] opens_seen=$(wc -l <"out/trace-$1.txt")"
  grep -E 'O_WRONLY|O_RDWR|O_CREAT|O_TMPFILE|creat\(|memfd_create' "out/trace-$1.txt" | grep -v '"/dev/null"' \
    | sed -E 's/^[0-9]+ +//' | sort | uniq -c >"out/writes-$1.txt" || true
  sed "s/^/[$1] opened for writing: /" "out/writes-$1.txt" | tee -a "$report"
}

scan_clean() {
  sudo python3 find_files.py scan "$marker" web vault-service | sed "s/^/[$1] /" | tee -a "$report" \
    || fail "[$1] a file holds the marker"
}

plant_files() {
  docker exec web sh -c "exec 3>/tmp/planted-without-name; printf %s $marker >&3; rm /tmp/planted-without-name
    printf %s $marker >/tmp/planted-with-name; sleep 3; rm /tmp/planted-with-name" &
  probe "$direct/test/plant?marker=$marker"
  wait $!
}

both() { upload "$1" "${@:2}"; download "$1" "${@:2}"; }

measure() { # $1: label, rest: command. Memory of the service around one command
  local label=$1 before after search
  shift
  before=$(probe -m 20 "$direct/test/memory" 2>&1) || true
  rm -f out/stop
  sudo python3 find_files.py memory out/stop vault-service >out/memory.txt &
  search=$!
  sleep 0.3
  "$@"
  touch out/stop
  wait "$search"
  after=$(probe -m 20 "$direct/test/memory" 2>&1) || true # a service without memory gives no answer
  say "MEMORY $label before: $before"
  say "MEMORY $label during: $(cat out/memory.txt)"
  say "MEMORY $label after: $after"
}

parallel() { # $1: how many at the same time, $2: upload or download, rest: options of curl
  local jobs=() one count=$1 command=$2 complete=0 dump begin=$SECONDS
  shift 2
  # A normal run ends within a few seconds. After 25 s, Java writes down what each thread does.
  (sleep 25; docker kill -s QUIT vault-service >/dev/null) &
  dump=$!
  for one in $(seq "$count"); do "$command" "many-$one" -m 80 "$@" >>out/parallel.log 2>&1 & jobs+=($!); done
  for one in "${jobs[@]}"; do if wait "$one"; then complete=$((complete + 1)); fi; done
  kill "$dump" 2>/dev/null || true
  lost=$((count - complete))
  say "RESULT $count x $command $* way=$way: complete with equal hash=$complete seconds=$((SECONDS - begin))"
}

say "MACHINE $(nproc) CPU, $(free -m | awk '/^Mem:/ {print $2}') MiB, $(lscpu | sed -n 's/^Model name: *//p'), $(. /etc/os-release && echo "$PRETTY_NAME"), kernel $(uname -r), Docker $(docker version -f '{{.Server.Version}}'), $(curl --version | head -1 | cut -d' ' -f1-2)"
make_files
docker network create spike >/dev/null
locked --name store --user 10010 --tmpfs /tmp -v "$PWD/out/store:/store:ro" "$java_image" java -Xmx2g -cp /store Store
start_service -Xmx512m

say '== 0. Does nginx accept the block of the specification as it is written?'
for kind in spec off; do
  bash nginx/make-conf.sh "$kind" >"out/web-$kind.conf"
  code=0
  docker run --rm --network spike --read-only --user 101 --tmpfs /tmp:uid=101 --entrypoint nginx \
    -v "$PWD/out/web-$kind.conf:/etc/nginx/conf.d/default.conf:ro" -v "$PWD/out/tls:/run/tls:ro" \
    "$nginx_image" -t >out/nginx-t.txt 2>&1 || code=$?
  say "RESULT nginx -t kind=$kind exit=$code: $(grep -E 'emerg|successful' out/nginx-t.txt | tail -1)"
done
start_web off
say "VERSION $(docker exec web nginx -v 2>&1), $(docker exec vault-service java -version 2>&1 | sed -n 2p), $(docker logs vault-service 2>&1 | grep -o 'powered by Quarkus [0-9.]*')"
docker exec web nginx -T 2>/dev/null | grep -E '^ *(proxy_request_buffering|proxy_buffering|proxy_buffers|proxy_buffer_size|proxy_max_temp_file_size|client_max_body_size|client_body_buffer_size|client_body_temp_path|proxy_temp_path|listen)' \
  | sed 's/^ */SETTING /' | tee -a "$report"

say '== 1. The search finds planted files, with and without a name'
scan_clean before
trace_start planted
watched planted plant_files
trace_stop planted
grep -q '/tmp/planted-by-java' out/writes-planted.txt || fail "the trace did not see the file of Java"
[ "$code" = 3 ] || fail "no planted file was found"
for file in 'web: /tmp/planted-with-name' 'web: /tmp/planted-without-name (deleted)' 'vault-service: /tmp/planted-by-java'; do
  grep -qF "FOUND watch $file" out/watch-planted.txt || fail "not found: $file"
done
scan_clean after-planted

say '== 2. The specified settings: a slow client (10 MB/s), with a trace of all opened files'
trace_start specified
watched specified both first --limit-rate 10M
trace_stop specified
[ "$code" = 0 ] || fail "a file holds the marker"
[ "$(wc -l <out/trace-specified.txt)" -gt 0 ] || say "NOTE no file at all was opened during the transfer"
scan_clean after-specified

say '== 3. The specified settings: a fast client, and a slow store'
watched fast both second
[ "$code" = 0 ] || fail "a file holds the marker"
watched slow-store both slow-first
[ "$code" = 0 ] || fail "a file holds the marker"
scan_clean after-fast
say "OK: hash after both directions is equal: $hash, $size bytes"

say '== 4. One byte more'
head -c $((size + 1)) /dev/zero >out/large
say "RESULT status for $((size + 1)) bytes: $(web -o /dev/null -w '%{http_code}' -T out/large "$site/api/uploads/large/content" || true)"

say '== 5. Control: buffering on. The search and the trace must find a file for each direction'
start_web on
trace_start control
watched control-upload upload third --limit-rate 10M
[ "$code" = 3 ] && grep -q 'FOUND watch web: /tmp/client_temp' out/watch-control-upload.txt || fail "the upload file was not found"
watched control-download download third --limit-rate 10M
[ "$code" = 3 ] && grep -q 'FOUND watch web: /tmp/proxy_temp' out/watch-control-download.txt || fail "the download file was not found"
trace_stop control
grep -q client_temp out/writes-control.txt && grep -q proxy_temp out/writes-control.txt || fail "the trace did not see both files"
docker logs web 2>&1 | grep -o 'a client request body is buffered.*[0-9]\|an upstream response is buffered.*[0-9]' | cut -c1-110 | sed 's/^/[control] nginx log: /' | head -4 | tee -a "$report"

say '== 6. Memory of the service, without a trace. One warm-up, then 5 runs per case'
start_web off
start_service -Xmx512m
both warm
for run in 1 2 3 4 5; do
  measure "upload $run" upload memory
  measure "download $run" download memory
done
for run in 1 2 3; do
  measure "upload to a slow store $run" upload slow-memory
  measure "download with a slow client $run" download memory --limit-rate 10M
done

say '== 7. Several transfers at the same time'
start_service '-Xmx40m'
both warm
for count in 1 4 8; do
  measure "$count uploads at once, heap 40 MiB" parallel "$count" upload
done
for way in content content-waiting; do
  for options in '-Xmx512m -XX:MaxDirectMemorySize=1g' '-Xmx40m'; do
    start_service "$options"
    parallel 1 download
    for step in '1' '4' '8' '8 --limit-rate 10M'; do
      # After a lost transfer the service is damaged, so the next steps would say nothing.
      if [ "$lost" -gt 0 ]; then break; fi
      set -- $step
      measure "$1 downloads at once, $way, $options ${*:2}" parallel "$1" download "${@:2}"
    done
    say "RESULT $way, $options: lines with OutOfMemoryError in the log: $(docker logs vault-service 2>&1 | grep -c 'java.lang.OutOfMemoryError' || true)"
    docker logs vault-service >"out/service-$way-${options%% *}.log" 2>&1
  done
done
scan_clean end
[ "$lost" = 0 ] || fail 'a download with content-waiting and a heap of 40 MiB was lost'
say 'OK: all steps passed'
for log in out/service-content*.log; do
  if grep -q 'Full thread dump' "$log"; then
    echo "THREADS $log"
    grep -A12 -E '^"(vert.x|executor)' "$log" | head -150
  fi
done
