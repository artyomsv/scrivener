# The base images (part 11, section 9.2). Only here the packages of the system are updated.
# docker-bake.hcl gives the foreign images with their digest.
ARG FOREIGN_JRE
ARG FOREIGN_NGINX
ARG FOREIGN_ALPINE

# hadolint ignore=DL3006
FROM ${FOREIGN_JRE} AS base-jre
# hadolint ignore=DL3017
RUN apk --no-cache upgrade

# hadolint ignore=DL3006
FROM ${FOREIGN_NGINX} AS nginx-system
# The update does not change nginx itself: its package has a fixed number and is not from Alpine. The
# start page and the port without TLS of the foreign image go away.
# hadolint ignore=DL3017
RUN apk --no-cache upgrade && rm -r /etc/nginx/conf.d/default.conf /usr/share/nginx/html

# A new start, because the foreign image has labels with its own version, source and licence, and
# nobody can remove a label. The settings below are those of the foreign image, but with the user 101.
FROM scratch AS base-web
# hadolint ignore=DL3067
COPY --from=nginx-system / /
ENV PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
STOPSIGNAL SIGQUIT
USER 101
ENTRYPOINT ["/docker-entrypoint.sh"]
CMD ["nginx", "-g", "daemon off;"]

# apk checks the signature of each package. Alpine deletes old versions, so a fixed number would stop
# the build one day. The name fixes the main version of the PostgreSQL client.
# hadolint ignore=DL3006
FROM ${FOREIGN_ALPINE} AS base-ops
# hadolint ignore=DL3017,DL3018
RUN apk --no-cache upgrade && apk --no-cache add age bash postgresql18-client rclone \
  && rm -f /var/cache/apk/*
