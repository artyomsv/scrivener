#!/usr/bin/env bash
# An independent program reads the QR code of the sheet, from each screenshot and from the A4 page.
set -euo pipefail
cd "$(dirname "$0")/out/shots"
v10=DV1:000G40R40M30E209185GR38E1W8124GKPKBN:1

reads() { # <picture> <text>
  [ "$(zbarimg --quiet --raw "$1")" = "$2" ]
}

pdftoppm -r 150 -png -singlefile sheet.pdf sheet-paper
count=0
for picture in sheet-paper.png page-sheet-*.png; do
  reads "$picture" "$v10" || { echo "FAILED: $picture does not give V10"; exit 1; }
  # Planted fault: another text must not pass.
  if reads "$picture" "${v10/PKBN/PKBM}"; then echo "FAILED: a wrong text passed"; exit 1; fi
  count=$((count + 1))
done
[ "$count" -eq 7 ] || { echo "FAILED: $count pictures and not 7"; exit 1; }
echo "V10 read from $count pictures"
