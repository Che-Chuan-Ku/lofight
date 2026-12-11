#!/bin/sh
# Daily pg_dump loop (custom format, restorable with pg_restore). Connection comes from the PG* environment.
# Dumps PGDATABASE plus every database named in BACKUP_EXTRA_DATABASES (space-separated, e.g. "account").
# A dump is written to a temp name first so a failed run never leaves a truncated file that looks valid.
set -u
KEEP="${BACKUP_KEEP_DAYS:-14}"
while true; do
  stamp="$(date -u +%Y%m%d-%H%M%S)"
  for db in ${PGDATABASE} ${BACKUP_EXTRA_DATABASES:-}; do
    out="/backups/${db}-${stamp}.dump"
    if pg_dump -Fc -d "$db" -f "${out}.tmp" && mv "${out}.tmp" "$out"; then
      echo "backup: wrote $out ($(wc -c < "$out") bytes)"
    else
      echo "backup: FAILED for ${db} at ${stamp}" >&2
      rm -f "${out}.tmp"
    fi
  done
  find /backups -name '*.dump' -mtime "+${KEEP}" -delete
  sleep 86400
done
