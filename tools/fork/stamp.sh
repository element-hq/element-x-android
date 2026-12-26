#!/usr/bin/env bash
# A revert must produce an update too. Include the commit in a visible, non-inline getter.
set -euo pipefail
[[ $GITHUB_SHA =~ ^[0-9a-f]{40}$ ]]
sed -i "s/\"local\"/\"${GITHUB_SHA:0:8}\"/" fork/src/androidMain/kotlin/at/quickme/element/Revision.kt
grep -Fq "\"${GITHUB_SHA:0:8}\"" fork/src/androidMain/kotlin/at/quickme/element/Revision.kt
