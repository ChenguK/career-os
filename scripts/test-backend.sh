#!/bin/zsh
set -euo pipefail

source "${NVM_DIR:-$HOME/.nvm}/nvm.sh"
nvm use 20 >/dev/null

node_major="$(node --version | sed -E 's/^v([0-9]+).*/\1/')"
if [[ "$node_major" != "20" ]]; then
  echo "Backend tests require Node 20; resolved $(node --version)." >&2
  exit 1
fi

export CAREEROS_WORKER_NODE="$(command -v node)"
export JAVA_HOME="${JAVA_HOME:-/Library/Java/JavaVirtualMachines/temurin-21.jdk/Contents/Home}"
exec backend/mvnw -f backend/pom.xml test "$@"
