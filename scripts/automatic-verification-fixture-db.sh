#!/usr/bin/env bash
# Run a fixture command with a fresh, test-owned PostgreSQL instance.
set -euo pipefail
bindir="$(pg_config --bindir)"
fixture_root="$(mktemp -d /private/tmp/careeros-195x.XXXXXXXX)"
cleanup() {
  "$bindir/pg_ctl" -D "$fixture_root/data" -m fast -w stop >/dev/null 2>&1 || true
  rm -rf -- "$fixture_root"
}
trap cleanup EXIT
port="$(python3 -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1",0)); print(s.getsockname()[1])')"
password="$(openssl rand -hex 24)"
printf '%s\n' "$password" > "$fixture_root/password"
"$bindir/initdb" -D "$fixture_root/data" -U fixture195x --auth=scram-sha-256 --pwfile="$fixture_root/password" >/dev/null
"$bindir/pg_ctl" -D "$fixture_root/data" -l "$fixture_root/postgres.log" -o "-h 127.0.0.1 -p $port -k $fixture_root" -w start
export PGHOST=127.0.0.1 PGPORT="$port" PGUSER=fixture195x PGPASSWORD="$password"
"$bindir/createdb" career_os_dry_run_195x
export PGDATABASE=career_os_dry_run_195x
identity="$("$bindir/psql" -XAt -v ON_ERROR_STOP=1 -c "select current_database(), current_user, current_setting('data_directory')")"
[[ "$identity" == "career_os_dry_run_195x|fixture195x|$fixture_root/data" ]]
export SPRING_DATASOURCE_URL="jdbc:postgresql://127.0.0.1:$port/$PGDATABASE"
export SPRING_DATASOURCE_USERNAME="$PGUSER" SPRING_DATASOURCE_PASSWORD="$PGPASSWORD"
export CAREEROS_MATERIALS_STORAGE_ROOT="$fixture_root/materials"
export CAREEROS_FORM_VERIFICATION_ENABLED=false
"$@"
