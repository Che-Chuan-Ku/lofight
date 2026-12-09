#!/bin/sh
# Daily pg_dump loop (custom format, restorable with pg_restore). Connection comes from the PG* environment.
# A dump is written to a temp name first so a failed run never leaves a truncated file that looks valid.
set -u
KEEP="${BACKUP_KEEP_DAYS:-14}"
while true; do
  stamp="$(date -u +%Y%m%d-%H%M%S)"
  out="/backups/${PGDATABASE}-${stamp}.dump"
  if pg_dump -Fc -f "${out}.tmp" && mv "${out}.tmp" "$out"; then
    echo "backup: wrote $out ($(wc -c < "$out") bytes)"
    find /backups -name '*.dump' -mtime "+${KEEP}" -delete
  else
    echo "backup: FAILED at ${stamp}" >&2
    rm -f "${out}.tmp"
  fi
  sleep 86400
done
