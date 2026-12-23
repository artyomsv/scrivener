#!/usr/bin/env bash
# Takes the nginx block out of part 09, section 9, and fills the placeholders. So the settings cannot differ.
# "off" gives the specified settings, "on" is the control run with buffering.
set -euo pipefail
cd "$(dirname "$0")"
spec=../../../../docs/spec/09-build-deploy-operate.md

block=$(awk '/^## 9\. /{part=1} /^## 10\. /{part=0} part && /^```$/{code=0} part && code {print} part && /^```nginx/{code=1}' "$spec")
for setting in 'proxy_request_buffering   off;' 'proxy_buffering           off;' 'proxy_max_temp_file_size  0;' \
  'client_max_body_size      50000000;' 'client_body_buffer_size   64k;'; do
  grep -qF "$setting" <<<"$block" || { echo "FAIL: not in the specification: $setting" >&2; exit 1; }
done

# The short form leaves out the certificate, the name server and the server for wrong hosts.
extra='  ssl_certificate     /run/tls/tls.crt;\n  ssl_certificate_key /run/tls/tls.key;\n  resolver 127.0.0.11;\n  set $docvault_upstream vault-service:8443;'
block=$(sed -e 's/${DOCVAULT_PUBLIC_HOST_PORT}/docvault.localhost:8443/' -e 's/${DOCVAULT_PUBLIC_HOST}/docvault.localhost/' \
  -e "s#^  listen 8443 ssl;#&\n$extra#" <<<"$block")

if [ "$1" = on ]; then
  # Defaults of nginx. The higher log level lets nginx name its temporary files.
  block=$(sed -E -e 's/(proxy_request_buffering +)off/\1on/' -e 's/(proxy_buffering +)off/\1on/' \
    -e '/proxy_max_temp_file_size/d' -e 's/(error_log .*)crit;/\1warn;/' <<<"$block")
fi
printf '%s\n' "$block"
printf 'server {\n  listen 8443 ssl default_server;\n  ssl_certificate /run/tls/tls.crt;\n  ssl_certificate_key /run/tls/tls.key;\n  return 421;\n}\n'
