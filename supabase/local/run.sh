#!/usr/bin/env bash
# A disposable Supabase on this machine, without Docker: real PostgreSQL, GoTrue and PostgREST.
# It applies every migration, runs every script in supabase/tests, and then serves
# http://127.0.0.1:55420 until stopped, for SupabaseStackTest. Nothing here is a real credential.
#
#   supabase/local/run.sh          start, test the SQL and keep serving
#   supabase/local/run.sh --check  start, test the SQL and stop
#
# Needs PostgreSQL 15 or later (PG_BIN), node, and SB_BIN pointing at a folder holding the
# `postgrest` and `auth` binaries from their GitHub releases (docs/supabase.md).
set -euo pipefail
here="$(cd "$(dirname "$0")/.." && pwd)"
PG_BIN="${PG_BIN:-$(dirname "$(ls /usr/lib/postgresql/*/bin/initdb | tail -1)")}"
SB_BIN="${SB_BIN:?folder with the postgrest and auth binaries}"
work="$(mktemp -d)"
as_pg() { if [ "$(id -u)" = 0 ]; then setpriv --reuid=postgres --regid=postgres --clear-groups "$@"; else "$@"; fi; }
[ "$(id -u)" = 0 ] && chown postgres "$work"
chmod 755 "$work"
stop() {
    trap - EXIT INT TERM
    # shellcheck disable=SC2046
    kill $(jobs -p) 2>/dev/null || true
    as_pg "$PG_BIN/pg_ctl" -D "$work/data" -m immediate stop >/dev/null 2>&1 || true
    rm -rf "$work"
}
trap stop EXIT INT TERM

as_pg "$PG_BIN/initdb" -D "$work/data" -U postgres -A trust >/dev/null
as_pg "$PG_BIN/pg_ctl" -D "$work/data" -o "-p 55432 -c listen_addresses=127.0.0.1 -k $work -c fsync=off" -l "$work/pg.log" -w start >/dev/null
db="postgres://postgres@127.0.0.1:55432/postgres"
sql() { "$PG_BIN/psql" "$db" -v ON_ERROR_STOP=1 -q "$@"; }

# What a hosted project already has: the API's roles, their default grants, and the auth schema.
sql <<'SQL'
create role anon nologin; create role authenticated nologin; create role service_role nologin bypassrls;
create role authenticator login noinherit; grant anon, authenticated, service_role to authenticator;
create role supabase_auth_admin login createrole; create schema auth authorization supabase_auth_admin;
alter role supabase_auth_admin set search_path = auth;
grant usage on schema public, auth to anon, authenticated, service_role;
alter default privileges in schema public grant execute on functions to anon, authenticated, service_role;
create extension if not exists pgcrypto;
SQL

secret="local-development-only-local-development-only"
export GOTRUE_DB_DRIVER=postgres DATABASE_URL="postgres://supabase_auth_admin@127.0.0.1:55432/postgres" \
    GOTRUE_DB_DATABASE_URL="postgres://supabase_auth_admin@127.0.0.1:55432/postgres" \
    GOTRUE_JWT_SECRET="$secret" GOTRUE_JWT_AUD=authenticated GOTRUE_JWT_DEFAULT_GROUP_NAME=authenticated GOTRUE_JWT_EXP=3600 \
    GOTRUE_SITE_URL=http://127.0.0.1:55420 API_EXTERNAL_URL=http://127.0.0.1:55420 GOTRUE_API_HOST=127.0.0.1 PORT=55422 \
    GOTRUE_EXTERNAL_ANONYMOUS_USERS_ENABLED=true GOTRUE_RATE_LIMIT_ANONYMOUS_USERS=100000 GOTRUE_LOG_LEVEL=error
(cd "$SB_BIN" && ./auth migrate) >"$work/auth.log" 2>&1 || { cat "$work/auth.log"; exit 1; }

for file in "$here"/migrations/*.sql; do sql -f "$file"; done
for file in "$here"/tests/*.sql; do sql -f "$file"; echo "passed $(basename "$file")"; done
[ "${1:-}" = "--check" ] && exit 0

(cd "$SB_BIN" && exec ./auth serve) >>"$work/auth.log" 2>&1 &
PGRST_DB_URI="postgres://authenticator@127.0.0.1:55432/postgres" PGRST_DB_SCHEMAS=public PGRST_DB_ANON_ROLE=anon \
    PGRST_JWT_SECRET="$secret" PGRST_SERVER_HOST=127.0.0.1 PGRST_SERVER_PORT=55421 "$SB_BIN/postgrest" >"$work/rest.log" 2>&1 &
node "$here/local/gateway.mjs" &
echo "serving on http://127.0.0.1:55420"
wait
