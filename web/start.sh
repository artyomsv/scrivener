#!/bin/sh
# Starts the web server with the public host of this installation (part 09, section 9).
set -eu

case "${DOCVAULT_PUBLIC_HOST:-}" in
  '' | *[!a-z0-9.-]* | [.-]*)
    echo "web: DOCVAULT_PUBLIC_HOST must be a host name in small letters, without a port" >&2
    exit 1
    ;;
esac
# shellcheck disable=SC2016 # Only this name. A variable of nginx has the same form.
envsubst '${DOCVAULT_PUBLIC_HOST}' </app/nginx.conf >/tmp/nginx.conf
exec nginx -e stderr -c /tmp/nginx.conf
