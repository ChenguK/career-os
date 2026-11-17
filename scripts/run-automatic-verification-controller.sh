#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
export FIXTURE_NODE="${FIXTURE_NODE:-$(command -v node)}"
fixture="$(mktemp -d)"
trap 'rm -rf -- "$fixture"' EXIT
export FIXTURE_FORM_HTML="$fixture/form.html" FIXTURE_FORM_LOG="$fixture/requests"
export FIXTURE_WAIT_FOR_CONTROLLER=true
export CAREEROS_WORKER_NODE="$PWD/scripts/automatic-verification-fixture-node.sh"
bash scripts/automatic-verification-fixture-db.sh bash -c '
  cd backend
  ./mvnw -o -q -Dspring.task.scheduling.enabled=false -Dcareeros.writing.continuation.enabled=false \
    -Dtest=ApplicantFactResolutionPostgresTest#committedVerificationFixturePreflight test
'
