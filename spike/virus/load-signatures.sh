#!/usr/bin/env bash
# Loads the official signatures with freshclam, checks them and puts them into a Docker volume, as part 09,
# section 14.4 says: new folder, check, then the link "current".
#   load-signatures.sh <folder that the workflow caches> <volume>
set -euo pipefail

cache=$(realpath "$1") volume=$2
here=$(cd "$(dirname "$0")" && pwd)
tool=spike2-signature-tool
walls=(--rm --read-only --cap-drop ALL --security-opt no-new-privileges)
files=(main.cvd daily.cvd bytecode.cvd)

docker build --quiet --tag "$tool" "$here"

echo "before:"
ls -l "$cache"
# freshclam asks the DNS for the newest version first. A file from the cache that is still new is not loaded again.
docker run "${walls[@]}" --user "$(id -u):$(id -g)" --tmpfs /tmp:rw,mode=1777,size=512m \
  --mount "type=bind,source=$cache,target=/mirror" "$tool" \
  freshclam --config-file=/etc/spike-freshclam.conf --datadir=/mirror --stdout
echo "after:"
ls -l "$cache"

# "sigtool --info" compares the MD5 of the content and the signature of the makers over it.
verify() { # folder, file
  docker run "${walls[@]}" --network none --user "$(id -u):$(id -g)" --tmpfs /tmp:rw,mode=1777,size=512m \
    --mount "type=bind,source=$1,target=/mirror,readonly" "$tool" sigtool --info "/mirror/$2"
}
for file in "${files[@]}"; do
  text=$(verify "$cache" "$file")
  grep -v "^Digital signature" <<<"$text"
  grep -qx "Verification OK." <<<"$text"
  sha256sum "$cache/$file" | sed "s|$cache/||"
done

faults=$(mktemp -d)
python3 "$here/plant_faults.py" "$cache" "$faults"
for fault in damaged forged redated; do
  file=$(basename "$faults/$fault"/*.cvd)
  if text=$(verify "$faults/$fault" "$file" 2>&1); then
    echo "sigtool did not see the planted fault: $fault"
    exit 1
  fi
  echo "planted fault was found: $fault: $(tail -1 <<<"$text")"
done

docker volume create "$volume" >/dev/null
# shellcheck disable=SC2016  # the inner shell reads the variables
docker run --rm --network none --user 0:0 \
  --mount "type=bind,source=$cache,target=/mirror,readonly" --mount "type=bind,source=$faults,target=/faults,readonly" \
  --mount "type=volume,source=$volume,target=/signatures" "$tool" sh -euc '
    version=$(head -c 512 /mirror/daily.cvd | cut -d: -f3)
    mkdir "/signatures/$version" /signatures/empty
    cp /mirror/main.cvd /mirror/daily.cvd /mirror/bytecode.cvd "/signatures/$version/"
    cp -r /faults/* /signatures/
    chmod -R a+rX /signatures
    ln -s "$version" /signatures/new
    mv -T /signatures/new /signatures/current
    ls -lR /signatures'
rm -rf "$faults"
