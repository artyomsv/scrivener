cd /test/docproc
case $1 in
tests)
  python -B -m pytest -p no:cacheprovider tests/test_lost_parts.py tests/test_load_sheet.py tests/test_lost_notes.py tests/test_lost_words.py tests/test_fax.py tests/test_pdf_shapes.py tests/test_pdf_data.py tests/test_colours.py tests/test_page_image.py tests/test_ocr.py tests/test_pdf_page.py tests/test_hostile_page.py -q -rA --tb=short 2>&1 | grep -vE '^PASSED' | tail -900
  python -B -m mypy --cache-dir /tmp/mypy 2>&1 | tail -30
  python -B -m ruff check --no-cache . | tail -80; python -B -m ruff format --no-cache --diff . 2>&1 | tail -300;;
sweep) python -B -m pytest -p no:cacheprovider tests/test_good_shapes.py tests/test_pdf_shapes.py -q -vv --tb=short --durations=60 2>&1 | grep -v '^E   *[?+-]' | tail -2500;;
sizes)
  cd /test/docproc && PYTHONPATH=/test/docproc python -B /test/trial/faxes.py
  for one in "fax 299" "jbig2 299" "jpegrgb 299" "jpegcmyk 299" "jpeg 299" "flate 299" "flatergb 299" "mask 299" "deep 299" "jpx 74" "jpxrgb 74" "jpxrgba 74"; do timeout 400 python -B /test/trial/sizes.py $one; done;;
plant*) cd /tmp && python -B /test/trial/plant.py ${1#plant};;
public)
  for file in /corpus/*.pdf; do
    p=1
    while ((p <= 3)); do
      said=$(timeout 200 python -B /test/trial/all.py "$file" $p 2>/dev/null); code=$?
      grep -v '^TRY' <<<"$said"
      ((code == 0)) && break
      last=$(grep '^TRY' <<<"$said" | tail -1); [[ -z $last ]] && { echo "NOFILE $file"; break; }
      echo "CRASH $code $last"; p=$((${last##* } + 1))
    done
  done;;
esac
