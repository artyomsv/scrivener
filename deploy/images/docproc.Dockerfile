# The image "docproc" (part 04, section 20). It only copies our program and the schemas of the job contract.
# All files belong to root, so the process cannot change them. "docproc-base" comes from docker-bake.hcl.

# hadolint ignore=DL3006
FROM docproc-base
COPY --link --chown=0:0 LICENSE NOTICE /licenses/
# The installed packages bring their licence texts. This one does not.
COPY --link --chown=0:0 ci/licences/texts/Apache-2.0.txt /licenses/libraries/PyPI~bazel-runfiles.txt
COPY --link --chown=0:0 job-contract/src/main/resources/contract/v1/ /app/contract/v1/
COPY --link --chown=0:0 docproc/docproc/ /app/docproc/
# /work is empty at the start. The program makes the two folders itself.
ENV HOME=/work/home TMPDIR=/work/tmp PYTHONDONTWRITEBYTECODE=1
WORKDIR /app
USER 10001:10001
ENTRYPOINT ["python", "-m", "docproc"]
