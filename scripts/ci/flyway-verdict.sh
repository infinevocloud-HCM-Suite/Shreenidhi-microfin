#!/usr/bin/env bash
set -euo pipefail

# Evaluates a Flyway Container Apps job log per T-30 rule 10.5.
# Usage: flyway-verdict.sh <logfile> [job_status]
#   job_status can also be provided via JOB_STATUS env var or a "Status: <val>" line in the log.

if [ "$#" -lt 1 ]; then
  echo "Usage: $0 <logfile> [job_status]" >&2
  exit 2
fi

LOG_FILE="$1"
if [ ! -f "$LOG_FILE" ]; then
  echo "::error::Flyway log file not found: $LOG_FILE" >&2
  exit 1
fi

JOB_STATUS="${2:-${JOB_STATUS:-}}"
if [ -z "$JOB_STATUS" ]; then
  JOB_STATUS=$(grep -E -m1 '^(Execution )?[Ss]tatus:' "$LOG_FILE" | sed -E 's/^[^:]+:[[:space:]]*//' | tr -d '\r' || true)
fi

if [ "$JOB_STATUS" != "Succeeded" ]; then
  echo "::error::Flyway job failed verdict (job-status-not-succeeded: '${JOB_STATUS:-unknown}')" >&2
  exit 1
fi

# Verdict A: Flyway applied at least 1 migration
if grep -Eq 'Successfully applied [1-9][0-9]* migration' "$LOG_FILE"; then
  echo "Flyway verdict A: migrations applied."
  exit 0
fi

# Verdict B: Schema already up to date at a numeric version (with >= 1 validated migration)
missing=()

if ! grep -Eq 'Successfully applied [1-9][0-9]* migration' "$LOG_FILE"; then
  missing+=("no-migrations-found")
fi

has_validated=false
if grep -Eq 'Successfully validated [1-9][0-9]*' "$LOG_FILE"; then
  has_validated=true
else
  missing+=("no-validation-count")
fi

has_up_to_date=false
if grep -Eq '(is up to date|No migration necessary)' "$LOG_FILE"; then
  has_up_to_date=true
else
  missing+=("no-up-to-date-line")
fi

has_numeric_version=false
if grep -Eq 'Current version of schema.*:[[:space:]]*[0-9]+([.][0-9]+)*' "$LOG_FILE"; then
  has_numeric_version=true
elif grep -Eq 'Current version of schema.*<<[[:space:]]*Empty Schema[[:space:]]*>>' "$LOG_FILE"; then
  missing+=("empty-schema")
else
  missing+=("no-current-version-line")
fi

if [ "$has_validated" = true ] && [ "$has_up_to_date" = true ] && [ "$has_numeric_version" = true ]; then
  echo "::warning::Flyway APPLIED NOTHING (schema is already up to date)"
  exit 0
fi

echo "::error::Flyway verdict failed. Missing evidence: ${missing[*]}" >&2
exit 1
