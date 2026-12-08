#!/usr/bin/env bash
set -euo pipefail

: "${DB_USER:=sn_app}"
: "${DB_PASSWORD:?DB_PASSWORD must be set}"
: "${FLYWAY_USER:=sn_migrate}"
: "${FLYWAY_PASSWORD:?FLYWAY_PASSWORD must be set}"
: "${MYSQL_ROOT_PASSWORD:?MYSQL_ROOT_PASSWORD must be set}"

# Validate identifier characters before SQL interpolation.
for ident in "${DB_USER}" "${FLYWAY_USER}"; do
  if [[ ! "${ident}" =~ ^[a-zA-Z0-9_.-]+$ ]]; then
    echo "Invalid MySQL user identifier: ${ident}" >&2
    exit 1
  fi
done

esc() {
  printf '%s' "$1" | sed "s/'/''/g"
}

APP_PASS_SQL="$(esc "${DB_PASSWORD}")"
MIG_PASS_SQL="$(esc "${FLYWAY_PASSWORD}")"

MYSQL_PWD="${MYSQL_ROOT_PASSWORD}" mysql --protocol=socket -uroot <<SQL
CREATE USER IF NOT EXISTS '${DB_USER}'@'%'     IDENTIFIED BY '${APP_PASS_SQL}';
CREATE USER IF NOT EXISTS '${FLYWAY_USER}'@'%' IDENTIFIED BY '${MIG_PASS_SQL}';

-- Strip any default ALL ON MYSQL_DATABASE.* grant added by the container entrypoint when MYSQL_USER/MYSQL_DATABASE are set.
REVOKE ALL PRIVILEGES, GRANT OPTION FROM '${DB_USER}'@'%';

-- owner-approved T-07 Option A (2026-12-07): sn_migrate needs GRANT OPTION so AppGrantsFlywayCallback can grant per table
GRANT ALL PRIVILEGES ON sn_core.*     TO '${FLYWAY_USER}'@'%' WITH GRANT OPTION; -- owner-approved T-07
GRANT ALL PRIVILEGES ON sn_business.* TO '${FLYWAY_USER}'@'%' WITH GRANT OPTION; -- owner-approved T-07
GRANT ALL PRIVILEGES ON sn_group.*    TO '${FLYWAY_USER}'@'%' WITH GRANT OPTION; -- owner-approved T-07

-- Runtime user starts with SELECT only (no schema-wide INSERT so sn_core.flyway_schema_history stays read-only).
-- AppGrantsFlywayCallback grants explicit per-table INSERT / UPDATE / DELETE on allowlisted tables.
GRANT SELECT ON sn_core.*     TO '${DB_USER}'@'%';
GRANT SELECT ON sn_business.* TO '${DB_USER}'@'%';
GRANT SELECT ON sn_group.*    TO '${DB_USER}'@'%';

FLUSH PRIVILEGES;
SQL
