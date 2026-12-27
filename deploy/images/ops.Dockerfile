# The image "ops-tools" (part 09, section 7.1) for short jobs: the scripts of deploy/ops and the tools
# that they need. All files belong to root, so a job cannot change them. "base-ops" comes from
# docker-bake.hcl. There is no default job: the compose file or the chart names the script.

# hadolint ignore=DL3006
FROM base-ops
COPY --link --chown=0:0 LICENSE NOTICE /licenses/
COPY --link --chown=0:0 deploy/postgres/01-roles.sh deploy/postgres/passwords.sh \
  deploy/keycloak/realm-docvault.json deploy/ops/ /ops/
# The chart copies them into the bundled PostgreSQL and Keycloak of a test cluster.
COPY --link --chown=0:0 deploy/postgres/pg_hba.conf /ops/
COPY --link --chown=0:0 deploy/keycloak/start.sh deploy/keycloak/refused-passwords.txt /ops/keycloak/
COPY --link --chown=0:0 deploy/keycloak/theme/ /ops/keycloak/theme/
# The root is read-only and the user can have any ID, so /tmp in memory is the only place for a file.
ENV HOME=/tmp
USER 10012:10012
