# The Java images (part 09, section 7.2). They only copy what ci/build.sh made. All files belong to
# root, so the process cannot change them. The layers go from seldom to often changed.
# "base-jre" comes from docker-bake.hcl.

# hadolint ignore=DL3006
FROM base-jre AS vault-service
COPY --link --chown=0:0 --chmod=u=rwX,go=rX vault-service/build/quarkus-app/lib/ /app/lib/
COPY --link --chown=0:0 --chmod=u=rwX,go=rX LICENSE NOTICE /licenses/
COPY --link --chown=0:0 --chmod=u=rwX,go=rX build/licences/Maven~*.txt /licenses/libraries/
COPY --link --chown=0:0 --chmod=u=rwX,go=rX vault-service/build/quarkus-app/quarkus-run.jar /app/
COPY --link --chown=0:0 --chmod=u=rwX,go=rX vault-service/build/quarkus-app/quarkus/ /app/quarkus/
COPY --link --chown=0:0 --chmod=u=rwX,go=rX vault-service/build/quarkus-app/app/ /app/app/
ARG COMMIT
ENV DOCVAULT_BUILD_COMMIT=${COMMIT}
USER 10010:10010
ENTRYPOINT ["java", "-jar", "/app/quarkus-run.jar"]
