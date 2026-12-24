# The image "web" (part 09, section 7.2). It only copies the files of web/ and what ci/build.sh made.
# All files belong to root, so the process cannot change them. "base-web" comes from docker-bake.hcl.

# hadolint ignore=DL3006
FROM base-web
COPY --link --chown=0:0 LICENSE NOTICE /licenses/
COPY --link --chown=0:0 build/licences/npm~*.txt /licenses/libraries/
COPY --link --chown=0:0 web/nginx.conf web/start.sh /app/
COPY --link --chown=0:0 ui/dist/ /srv/ui/
USER 101
ENTRYPOINT ["/app/start.sh"]
