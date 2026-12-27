#!/usr/bin/env bash
# For the self-tests in this folder that make a repository and delete it at the end. "git commit", "git merge"
# and "git fetch" can start a clean-up that goes on in the background. From Git 2.54 on it packs a repository
# with 100 new objects. If it still writes then, "rm" stops with "Directory not empty".
# ci/self-tests.mjs checks that each such self-test reads this file.
set -euo pipefail

export GIT_CONFIG_COUNT=2
export GIT_CONFIG_KEY_0=maintenance.auto GIT_CONFIG_VALUE_0=false
export GIT_CONFIG_KEY_1=gc.auto GIT_CONFIG_VALUE_1=0 # the same for an old Git
