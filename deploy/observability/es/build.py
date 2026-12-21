#!/usr/bin/env python3
"""Builds es/pipeline-daywar-logs.json from es/normalise.painless. Run after editing the script."""
import json
import pathlib

here = pathlib.Path(__file__).parent
services = {
    'daywar-account-1': 'daywar-account', 'daywar-vers-1': 'daywar-vers', 'daywar-platform-1': 'daywar-platform',
    'daywar-db-1': 'daywar-db', 'daywar-backup-1': 'daywar-backup', 'daywar-account-db-init-1': 'daywar-account-db-init',
    'gomoku-app-1': 'gomoku-app', 'gomoku-db-1': 'gomoku-db', 'gomoku-backup-1': 'gomoku-backup',
    'edge-gateway-1': 'edge-gateway', 'edge-certbot-1': 'edge-certbot',
}
access = (r'^%{NOTSPACE:gw.site}/%{NOTSPACE:gw.service} %{WORD:http.request.method} %{GWHOST:url.domain}%{GWPATH:url.path} -> '
          r'%{INT:http.response.status_code:int} in %{NUMBER:event_duration_ms:float}ms upstream=%{NOTSPACE} route=%{NOTSPACE} '
          r'owner=%{NOTSPACE} client=%{NOTSPACE:client.ip} proto=%{NOTSPACE} trace=%{NOTSPACE:trace.id}( ua="%{DATA:user_agent.original}")?$')
pipeline = {
    'description': 'DAYWAR container logs: parse, anonymise addresses, fingerprint WARN/ERROR, route issues to their own data stream',
    'processors': [
        {'set': {'field': 'event.ingested', 'value': '{{{_ingest.timestamp}}}'}},
        {'json': {'field': 'message', 'target_field': 'j', 'if': "ctx.message != null && ctx.message.startsWith('{')", 'ignore_failure': True}},
        {'grok': {'field': 'j.Message', 'patterns': [access],
                  'pattern_definitions': {'GWHOST': '[^/ ]+', 'GWPATH': r'/\S*'},
                  'if': "ctx.j instanceof Map && ctx.j.Category == 'Gateway.Access'", 'ignore_failure': True}},
        # The gateway is shared with other sites on this host: only DAYWAR's access lines are kept.
        {'drop': {'if': "ctx.j instanceof Map && ctx.j.Category == 'Gateway.Access' && (ctx.gw == null || ctx.gw.site != 'daywar')"}},
        {'script': {'lang': 'painless', 'source': (here / 'normalise.painless').read_text(),
                    'params': {'nl': '\n', 'services': services,
                               'dotnet': {'Trace': 'INFO', 'Debug': 'INFO', 'Information': 'INFO', 'Warning': 'WARN', 'Error': 'ERROR', 'Critical': 'ERROR'},
                               'shell_services': ['daywar-backup', 'gomoku-backup', 'edge-certbot', 'daywar-account-db-init']}}},
        {'date': {'field': 'ts', 'formats': ['ISO8601', 'dd/MMM/yyyy:HH:mm:ss Z'], 'if': 'ctx.ts != null', 'ignore_failure': True}},
        {'remove': {'field': 'ts', 'ignore_missing': True}},
        {'rename': {'field': 'event_action', 'target_field': 'event.action', 'ignore_missing': True}},
        {'rename': {'field': 'event_duration_ms', 'target_field': 'event.duration_ms', 'ignore_missing': True}},
        {'fingerprint': {'fields': ['issue.group'], 'target_field': 'issue.fingerprint', 'method': 'SHA-1', 'if': 'ctx.issue != null'}},
        {'gsub': {'field': 'issue.fingerprint', 'pattern': '[^A-Za-z0-9]', 'replacement': '', 'if': 'ctx.issue != null'}},
        {'remove': {'field': 'issue.group', 'ignore_missing': True}},
        {'reroute': {'dataset': 'daywar.issues', 'namespace': 'default', 'if': 'ctx.issue != null'}},
    ],
    'on_failure': [
        {'set': {'field': 'parse', 'value': 'failed'}},
        {'set': {'field': 'error.message', 'value': '{{{_ingest.on_failure_message}}}'}},
        {'remove': {'field': ['j', 'gw', 'ts'], 'ignore_missing': True}},
    ],
}
(here / 'pipeline-daywar-logs.json').write_text(json.dumps(pipeline, ensure_ascii=False, indent=1) + '\n')
print('wrote pipeline-daywar-logs.json')
