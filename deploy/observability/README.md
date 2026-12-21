# DAYWAR observability

Container logs of the `daywar`, `gomoku` and `edge` compose projects → Filebeat → the Elasticsearch already on the
host (compose project `knowledge-es`, 127.0.0.1:9200) → Kibana, issue groups, a daily report and a CLI.
Plan and decisions: `games/vers/specs/plans/daywar-observability/執行計畫.md`.

## What lives where (server: /home/deploy/observability)

| Piece | What it does |
|---|---|
| `filebeat/filebeat.yml` | reads Docker's json logs, keeps the three projects only, joins Java stack traces |
| `es/normalise.painless` → `es/pipeline-daywar-logs.json` (`python3 es/build.py`) | parses every format, zeroes the host part of addresses, fingerprints WARN/ERROR/5xx and reroutes them |
| `logs-daywar.app-default` | everything, kept 14 days |
| `logs-daywar.issues-default` | WARN / ERROR / 5xx, kept 90 days |
| `daywar-issue-groups` | transform output, one document per fingerprint (for Kibana) |
| `daywar-issue-state` | resolved / ignored marks written by `obs-issues` |
| `bin/obs-issues` | list / show / trace / resolve / report / health (also linked as `~/bin/obs-issues`) |
| `reports/` | daily report at 08:00 Asia/Taipei (deploy's crontab), `latest.md` / `latest.json` |
| `.env` (mode 600) | scoped API keys, Kibana service token, Kibana login; created by `setup.sh`, never committed |

## Use

    ssh deploy@<host> obs-issues list --since 24h         # open issues
    ssh deploy@<host> obs-issues show <fingerprint>       # samples with stack traces
    ssh deploy@<host> obs-issues trace <X-Request-Id>     # one request across gateway / nginx / services
    ssh deploy@<host> obs-issues resolve <fingerprint> --commit <sha> --note "..."
    ssh deploy@<host> cat observability/reports/latest.md

Kibana is bound to localhost only: `ssh -L 5601:127.0.0.1:5601 deploy@<host>`, then http://localhost:5601 and sign in
with `KIBANA_USER` / `KIBANA_PASSWORD` from `.env`. Data views: "DAYWAR 全部 log", "DAYWAR WARN／ERROR", "DAYWAR 錯誤分組".

## Deploy / change

    tar cf - docker-compose.yml env.example setup.sh es filebeat bin | ssh deploy@<host> 'tar xf - -C /home/deploy/observability'
    ssh deploy@<host> 'cd observability && ./setup.sh && docker compose up -d'

`setup.sh` is idempotent: it re-puts the pipeline and templates and leaves an existing `.env` alone. After editing
`normalise.painless` run `python3 es/build.py` and test with `POST /_ingest/pipeline/_simulate` before uploading.
The fingerprint is service + level + (exception type and first own stack frame | event name | method, path template
and status | normalised message). Changing that rule starts new groups; old marks in `daywar-issue-state` stop matching.

## Uninstall (touches nothing of the other project in that cluster)

    docker compose down -v
    # then, with the cluster's admin credential:
    DELETE _transform/daywar-issue-groups?force=true      DELETE daywar-issue-groups,daywar-issue-state
    DELETE _data_stream/logs-daywar.app-default,logs-daywar.issues-default
    DELETE _index_template/logs-daywar-app                DELETE _index_template/logs-daywar-issues
    DELETE _ingest/pipeline/daywar-logs                   DELETE _security/user/daywar_viewer   DELETE _security/role/daywar_viewer
    DELETE _security/service/elastic/kibana/credential/token/daywar-kibana
    invalidate API keys daywar-filebeat, daywar-reader, daywar-issue-state; delete the .kibana* indices Kibana created
