#!/bin/sh
# Daily pg_dump loop (custom format, restorable with pg_restore). Connection comes from the PG* environment.
# Dumps PGDATABASE plus every database named in BACKUP_EXTRA_DATABASES (space-separated, e.g. "account").
# A dump is written to a temp name first so a failed run never leaves a truncated file that looks valid.
set -u
# One JSON object per line for the log pipeline: log_json LEVEL ACTION MESSAGE (values are file paths and database
# names, which never contain quotes or backslashes).
log_json() {
  printf '{"@timestamp":"%s","log.level":"%s","event.action":"%s","message":"%s"}\n' \
    "$(date -u +%Y-%m-%dT%H:%M:%SZ)" "$1" "$2" "$3"
}
KEEP="${BACKUP_KEEP_DAYS:-14}"
while true; do
  stamp="$(date -u +%Y%m%d-%H%M%S)"
  for db in ${PGDATABASE} ${BACKUP_EXTRA_DATABASES:-}; do
    out="/backups/${db}-${stamp}.dump"
    if pg_dump -Fc -d "$db" -f "${out}.tmp" && mv "${out}.tmp" "$out"; then
      log_json INFO backup_ok "backup_ok $out"
    else
      log_json ERROR backup_failed "backup_failed ${db}" >&2
      rm -f "${out}.tmp"
    fi
  done
  find /backups -name '*.dump' -mtime "+${KEEP}" -delete
  sleep 86400
done
