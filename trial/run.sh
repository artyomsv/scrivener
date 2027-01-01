set -uo pipefail
mkdir "$RUNNER_TEMP/corpus"
curl -sSL https://codeload.github.com/mozilla/pdf.js/tar.gz/refs/tags/v5.4.149 | tar -xz -C "$RUNNER_TEMP/corpus" --strip-components=3 --wildcards '*/test/pdfs/*.pdf'
python3 -m pip install -q --target "$RUNNER_TEMP/tools" --no-deps --require-hashes --only-binary :all: --python-version 3.13 -r docproc/requirements.txt -r docproc/dev/requirements.txt
docker run --rm --network none --memory 12g --tmpfs /tmp:mode=1777 -v "$PWD:/test:ro" -v "$RUNNER_TEMP/corpus:/corpus:ro" -v "$RUNNER_TEMP/tools:/usr/local/lib/python3.13/site-packages:ro" -e PYTHONPATH=/test/docproc --user 1001 python:3.13-slim bash /test/trial/inside.sh $1
