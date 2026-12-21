#!/bin/sh
# Idempotent setup of everything DAYWAR owns inside the shared Elasticsearch: pipeline, index templates, state index,
# transform, and (first run only) the scoped credentials written to ./.env. Run on the server from this directory.
# Admin calls go through the Elasticsearch container with its own credential; that credential is never read out.
# Removal: see README.md ("Uninstall").
set -eu
cd "$(dirname "$0")"
ES_CONTAINER=${ES_CONTAINER:-knowledge-es-elasticsearch-1}

es() { # es METHOD PATH [file]
  if [ $# -ge 3 ]; then
    docker exec -i "$ES_CONTAINER" sh -c "curl -sS -u elastic:\$ELASTIC_PASSWORD -H content-type:application/json -X $1 \"http://localhost:9200$2\" --data-binary @-" < "$3"
  else
    docker exec -i "$ES_CONTAINER" sh -c "curl -sS -u elastic:\$ELASTIC_PASSWORD -X $1 \"http://localhost:9200$2\""
  fi
}
esj() { # es METHOD PATH 'json'
  printf '%s' "$3" > .setup.tmp; es "$1" "$2" .setup.tmp; rm -f .setup.tmp
}
ok() { python3 -c "import sys,json; r=json.load(sys.stdin); sys.exit(0 if not r.get('error') else (print(json.dumps(r['error'])[:600]) or 1))"; }
field() { python3 -c "import sys,json; r=json.load(sys.stdin); print(r$1)"; }

echo "pipeline";            es PUT /_ingest/pipeline/daywar-logs es/pipeline-daywar-logs.json | ok
echo "template app";        es PUT /_index_template/logs-daywar-app es/template-logs-daywar.json | ok
echo "template issues";     es PUT /_index_template/logs-daywar-issues es/template-logs-daywar-issues.json | ok
if es GET /daywar-issue-state | grep -q '"mappings"'; then
  echo "state index exists"
else
  echo "state index";       es PUT /daywar-issue-state es/index-issue-state.json | ok
fi
if es GET /_transform/daywar-issue-groups | grep -q '"count":1'; then
  echo "transform exists"
else
  echo "transform";         es PUT /_transform/daywar-issue-groups es/transform-issue-groups.json | ok
fi
es POST /_transform/daywar-issue-groups/_start >/dev/null 2>&1 || true

if [ ! -f .env ]; then
  echo "credentials -> .env"
  umask 077
  W=$(esj POST /_security/api_key '{"name":"daywar-filebeat","role_descriptors":{"w":{"cluster":["monitor","read_pipeline"],"indices":[{"names":["logs-daywar.*"],"privileges":["auto_configure","create_doc"]}]}}}')
  R=$(esj POST /_security/api_key '{"name":"daywar-reader","role_descriptors":{"r":{"indices":[{"names":["logs-daywar.*","daywar-issue-*"],"privileges":["read","view_index_metadata"]}]}}}')
  S=$(esj POST /_security/api_key '{"name":"daywar-issue-state","role_descriptors":{"s":{"indices":[{"names":["daywar-issue-state"],"privileges":["read","write"]}]}}}')
  K=$(es POST /_security/service/elastic/kibana/credential/token/daywar-kibana)
  esj PUT /_security/role/daywar_viewer '{"indices":[{"names":["logs-daywar.*","daywar-issue-*"],"privileges":["read","view_index_metadata"]}]}' | ok
  PW=$(head -c 24 /dev/urandom | base64 | tr -dc 'A-Za-z0-9' | head -c 24)
  esj PUT /_security/user/daywar_viewer "{\"password\":\"$PW\",\"roles\":[\"daywar_viewer\",\"kibana_admin\"],\"full_name\":\"DAYWAR observability\"}" | ok
  {
    echo "ES_URL=http://127.0.0.1:9200"
    echo "ES_WRITER_API_KEY=$(printf '%s' "$W" | field "['id']"):$(printf '%s' "$W" | field "['api_key']")"
    echo "ES_READER_API_KEY=$(printf '%s' "$R" | field "['encoded']")"
    echo "ES_STATE_API_KEY=$(printf '%s' "$S" | field "['encoded']")"
    echo "KIBANA_SERVICE_TOKEN=$(printf '%s' "$K" | field "['token']['value']")"
    echo "KIBANA_ENCRYPTION_KEY=$(head -c 48 /dev/urandom | base64 | tr -dc 'A-Za-z0-9' | head -c 40)"
    echo "KIBANA_USER=daywar_viewer"
    echo "KIBANA_PASSWORD=$PW"
  } > .env
  chmod 600 .env
else
  echo ".env exists: credentials untouched"
fi
echo "done"
