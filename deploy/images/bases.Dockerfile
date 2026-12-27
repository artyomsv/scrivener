# The base images (part 11, section 9.2). Only here the packages of the system are updated.
# docker-bake.hcl gives the foreign images with their digest.
ARG FOREIGN_JRE
ARG FOREIGN_NGINX
ARG FOREIGN_ALPINE
ARG FOREIGN_PYTHON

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

# The packages of Python have their hashes, so they come from pypi.org as they were checked.
# hadolint ignore=DL3006
FROM ${FOREIGN_PYTHON} AS docproc-packages
# No compiled files: they hold a time, so each build would be different. This costs about 0.3 s at the start of
# each job. Measure again when the OCR packages come (artyomsv/scrivener#400).
COPY docproc/requirements.txt /build/
RUN python -m venv --without-pip /opt/venv \
  && python -m pip --python /opt/venv/bin/python install --quiet --disable-pip-version-check --no-cache-dir \
    --no-compile --no-deps --only-binary :all: --require-hashes --requirement /build/requirements.txt \
  && rm /opt/venv/bin/[Aa]ctivate*

# apt checks the signature of each package, and Debian deletes old versions like Alpine. This is only the
# source of the files: docproc-root.py takes what docproc needs.
# hadolint ignore=DL3006
FROM ${FOREIGN_PYTHON} AS docproc-system
# hadolint ignore=DL3005,DL3008,DL3009
RUN apt-get update \
  && apt-get upgrade --yes \
  && apt-get install --yes --no-install-recommends clamav locales \
  && echo "de_DE.UTF-8 UTF-8" >/etc/locale.gen \
  && locale-gen \
  && groupadd --gid 10001 docproc \
  && useradd --uid 10001 --gid 10001 --no-create-home --home-dir /work/home --shell /usr/sbin/nologin docproc
COPY --from=docproc-packages /opt/venv /opt/venv
COPY deploy/images/docproc-root.py /build/
RUN mkdir /system /packages && python /build/docproc-root.py /system /packages

# Without a shell and without apt. A new version of a Python package changes only the second layer.
FROM scratch AS docproc-base
COPY --from=docproc-system /system/ /
COPY --from=docproc-system /packages/ /
ENV PATH=/opt/venv/bin:/usr/local/bin LANG=de_DE.UTF-8
