# The image "web" (part 09, section 7.2). It only copies what ci/build.sh made. All files belong to
# root, so the process cannot change them. "base-web" comes from docker-bake.hcl.
#
# Without a server block nginx opens no port.

# hadolint ignore=DL3006
FROM base-web
COPY --link --chown=0:0 --chmod=u=rwX,go=rX LICENSE NOTICE /licenses/
COPY --link --chown=0:0 --chmod=u=rwX,go=rX build/licences/npm~*.txt /licenses/libraries/
COPY --link --chown=0:0 --chmod=u=rwX,go=rX ui/dist/ /srv/ui/
USER 101
