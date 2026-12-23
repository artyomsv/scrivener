# Trial image of spike 2. Throwaway: never merged, never pushed to a registry.
# python 3.13-slim-trixie
FROM python@sha256:8ecf205d1da0963036b80808e1d91b2a92c6eb305ecf9e663b5b4934e33d0f1f AS base

FROM base AS venv
COPY requirements.lock /build/
RUN python -m venv --without-pip /opt/venv \
 && python -m pip --python /opt/venv/bin/python install --no-cache-dir --no-deps \
      --only-binary :all: --require-hashes --disable-pip-version-check --progress-bar off \
      -r /build/requirements.lock \
 && cd /opt/venv/lib/python3.13/site-packages \
 && rm -r onnxruntime/datasets torch/bin/test_interpreter_async.pt
# The last line removes sample models of the packages. Only files of models.lock stay.

FROM venv AS models
COPY models.lock models.py /build/
RUN python /build/models.py fetch /build/models.lock /models /opt/venv/lib/python3.13/site-packages

# The package "clamav" needs freshclam or signatures. Only the program clamscan is taken out of it.
FROM base AS clamscan
RUN apt-get update && cd /tmp \
 && apt-get download clamav=1.4.6+dfsg-1~deb13u1 \
 && dpkg-deb -x clamav_*.deb /tmp/clamav

FROM base AS runtime
RUN apt-get update \
 && apt-get install -y --no-install-recommends \
      libclamav12=1.4.6+dfsg-1~deb13u1 \
      locales=2.41-12+deb13u6 \
      tesseract-ocr=5.5.0-1+b1 \
 && echo "de_DE.UTF-8 UTF-8" > /etc/locale.gen && locale-gen \
 && rm -f /usr/share/tesseract-ocr/5/tessdata/*.traineddata \
 && apt-get clean && rm -rf /var/lib/apt/lists/* /var/cache/debconf/*-old /var/log/apt /var/log/dpkg.log \
 && groupadd --gid 10001 docproc \
 && useradd --uid 10001 --gid 10001 --no-create-home --home-dir /work/home --shell /usr/sbin/nologin docproc
COPY --from=clamscan /tmp/clamav/usr/bin/clamscan /usr/bin/clamscan
COPY --from=models /opt/venv /opt/venv
COPY --from=models /models /models
# Tesseract looks for its output settings (tsv) next to the language files.
RUN ln -s /usr/share/tesseract-ocr/5/tessdata/configs /models/tessdata/configs
ENV PATH=/opt/venv/bin:/usr/local/bin:/usr/bin:/bin \
    LANG=de_DE.UTF-8 \
    DOCLING_ARTIFACTS_PATH=/models \
    HF_HUB_OFFLINE=1 \
    ORT_DISABLE_TELEMETRY=1 \
    TESSDATA_PREFIX=/models/tessdata \
    OMP_NUM_THREADS=4 \
    HOME=/work/home \
    TMPDIR=/work/tmp \
    PYTHONDONTWRITEBYTECODE=1
USER 10001:10001
WORKDIR /work

# Only for the test: draws the TEST- pages. Not a part of the trial image.
FROM runtime AS pages
USER 0:0
RUN apt-get update && apt-get install -y --no-install-recommends fonts-dejavu-core=2.37-8
COPY make_pages.py /pages/
ENV TMPDIR=/tmp HOME=/tmp
CMD ["python", "/pages/make_pages.py"]
