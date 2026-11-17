#!/usr/bin/env bash
set -euo pipefail
if [[ "${1:-}" == --version ]]; then
  exec "$FIXTURE_NODE" --version
fi
[[ "$#" == 1 && "$1" == dist/index.js ]]
exec "$FIXTURE_NODE" ../scripts/automatic-verification-fixture-worker.mjs
