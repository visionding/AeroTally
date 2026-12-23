#!/usr/bin/env bash
# Creates one database per service on first PostgreSQL container start.
set -euo pipefail

for db in at_navdata at_aero at_flightplan; do
  exists="$(psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres \\
    -tAc "SELECT 1 FROM pg_database WHERE datname = '$db'")"
  if [ "$exists" != "1" ]; then
    psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres \\
      -c "CREATE DATABASE $db OWNER $POSTGRES_USER"
  fi
done
