#!/bin/sh
# Daily pg_dump loop (custom format, restorable with pg_restore). Connection comes from the PG* environment.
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
  out="/backups/${PGDATABASE}-${stamp}.dump"
  if pg_dump -Fc -f "${out}.tmp" && mv "${out}.tmp" "$out"; then
    log_json INFO backup_ok "backup_ok $out"
    find /backups -name '*.dump' -mtime "+${KEEP}" -delete
  else
    log_json ERROR backup_failed "backup_failed ${PGDATABASE}" >&2
    rm -f "${out}.tmp"
  fi
  sleep 86400
done
