# Trial image of spike 2: probe, dummy gateway and stand-ins. Never published.
# python:3.14.11-alpine3.25, digest from Docker Hub
FROM python@sha256:9d944bbbe74e157fd2489f44c5217fdf29c5edde90a11f1a99626570ae0ce193
COPY probe.py server.py /app/
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1
USER 10002:10002
ENTRYPOINT ["python3"]
