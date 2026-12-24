#!/bin/sh
# Starts the web server with the names of this installation (part 09, section 9).
set -eu
: "${DOCVAULT_PUBLIC_HOST:=}" "${DOCVAULT_PUBLIC_HOST_PORT:=}" "${DOCVAULT_UPSTREAM:=}"

fail() {
  echo "web: $1" >&2
  exit 1
}

is_host() { # text
  case "$1" in
    '' | *[!a-z0-9.-]* | [.-]*) return 1 ;;
  esac
}

is_port() { # text
  case "$1" in
    '' | *[!0-9]* | 0*) return 1 ;;
  esac
}

is_host "$DOCVAULT_PUBLIC_HOST" ||
  fail "DOCVAULT_PUBLIC_HOST must be a host name in small letters, without a port"
if [ "$DOCVAULT_PUBLIC_HOST_PORT" != "$DOCVAULT_PUBLIC_HOST" ]; then
  port=${DOCVAULT_PUBLIC_HOST_PORT##*:}
  if ! is_port "$port" || [ "$DOCVAULT_PUBLIC_HOST_PORT" != "$DOCVAULT_PUBLIC_HOST:$port" ]; then
    fail "DOCVAULT_PUBLIC_HOST_PORT must be DOCVAULT_PUBLIC_HOST, with a port if it is not 443"
  fi
fi
if ! is_host "${DOCVAULT_UPSTREAM%:*}" || ! is_port "${DOCVAULT_UPSTREAM##*:}"; then
  fail "DOCVAULT_UPSTREAM must be the host name of the service and a port"
fi

# nginx does not read this file itself. It wants an IPv6 address in brackets.
DOCVAULT_RESOLVER=$(awk '$1 == "nameserver" && $2 !~ /%/ {
  printf "%s%s", space, ($2 ~ /:/ ? "[" $2 "]" : $2)
  space = " "
}' /etc/resolv.conf)
[ -n "$DOCVAULT_RESOLVER" ] || fail "/etc/resolv.conf has no name server"
export DOCVAULT_RESOLVER

# shellcheck disable=SC2016 # Only these names. A variable of nginx has the same form.
envsubst '${DOCVAULT_PUBLIC_HOST} ${DOCVAULT_PUBLIC_HOST_PORT} ${DOCVAULT_UPSTREAM} ${DOCVAULT_RESOLVER}' \
  </app/nginx.conf >/tmp/nginx.conf
exec nginx -e stderr -c /tmp/nginx.conf
