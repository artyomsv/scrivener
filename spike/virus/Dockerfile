# Spike 2, throwaway: loads and checks the official ClamAV signatures, outside of the sandbox. Never pushed.
# The same base and the same version of ClamAV as spike/ocr-image/Dockerfile.
FROM python@sha256:8ecf205d1da0963036b80808e1d91b2a92c6eb305ecf9e663b5b4934e33d0f1f
RUN apt-get update \
 && apt-get install -y --no-install-recommends \
      clamav=1.4.6+dfsg-1~deb13u1 \
      clamav-freshclam=1.4.6+dfsg-1~deb13u1 \
      libclamav12=1.4.6+dfsg-1~deb13u1 \
 && rm -rf /var/lib/apt/lists/* /var/lib/clamav/*
COPY freshclam.conf /etc/spike-freshclam.conf
USER 10001:10001
