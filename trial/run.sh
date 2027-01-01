set -uo pipefail
python3 -m pip install -q --target "$RUNNER_TEMP/tools" --no-deps --require-hashes --only-binary :all: --python-version 3.13 -r docproc/requirements.txt -r docproc/dev/requirements.txt
docker run --rm --network none --memory 12g --tmpfs /tmp:mode=1777 -v "$PWD:/test:ro" -v "$RUNNER_TEMP/tools:/usr/local/lib/python3.13/site-packages:ro" -e PYTHONPATH=/test/docproc --user 1001 python:3.13-slim sh -c "cd /tmp && python -B /test/trial/plant.py"
