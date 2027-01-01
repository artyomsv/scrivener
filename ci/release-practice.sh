#!/usr/bin/env bash
# The dry run of a release (docs/runbooks/release.md, section 1) for a person who does not want to type
# commands. On Windows, a double click on ci/release-practice.cmd starts it. It gets the newest master,
# shows what ci/release-pr.sh would do, waits for Enter and then starts the dry run on GitHub.
# It makes no branch, no pull request, no tag and no release, and it takes no words. So nobody can turn it
# into a real release.
# Exit code 0: the dry run on GitHub is started. 2: a word or a wrong tool. Else: stopped before that.
set -eEuo pipefail

# shellcheck disable=SC2329 # The trap calls it.
stopped() {
  echo
  echo "STOPPED. No release was made. The lines above say why. See docs/runbooks/release.md, section 3."
}

# A function, so Bash knows all of it before "git pull" changes this file.
main() {
  local version
  if [[ $# -gt 0 ]]; then
    echo "release-practice: it takes no words. A real release is section 2 of docs/runbooks/release.md" >&2
    exit 2
  fi
  trap stopped ERR
  cd "$(dirname "${BASH_SOURCE[0]}")/.."
  echo "1 of 3: get the newest files"
  # Not quiet: Git names the commits that are on no branch and stay behind.
  git switch master
  git pull --quiet --ff-only origin master
  echo "2 of 3: practice the release on this computer. This can need 2 minutes"
  version=$(node tools/changelog/changelog.mjs next)
  ci/release-pr.sh "$version" --dry-run
  echo
  echo "The version would be $version."
  echo "3 of 3: start the practice on GitHub"
  read -r -p "Press Enter to start it. Close the window to stop. "
  gh workflow run release.yml --repo artyomsv/scrivener --ref master
  echo
  echo "PRACTICE STARTED. Nothing is released. Look here after some minutes:"
  echo "https://github.com/artyomsv/scrivener/actions/workflows/release.yml"
}

main "$@"; exit # One line, because Bash reads on after "git pull" changed this file.
