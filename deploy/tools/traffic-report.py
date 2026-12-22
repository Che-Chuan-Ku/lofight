#!/usr/bin/env python3
"""Traffic summary from the edge gateway access log. Standard library only; prints counts, never addresses.

Usage on the server:  traffic-report [--days 7 | --since 2026-12-01 --until 2026-12-21] [--site daywar] [--json]
Reads `docker logs <container>` (or stdin with --stdin). Days are Asia/Taipei.

--save-dir DIR keeps one small JSON file of counts per finished day (no addresses) and fills in days the live log no
longer covers from those files: the container log is deleted whenever the gateway container is recreated. A nightly
cron runs this with --save-dir; snapshot before rebuilding the gateway with `traffic-report --days 2 --save-dir DIR --include-today`.

People vs crawlers: a request counts as a crawler when its user agent looks automated, when it has no user agent, or
when its address ever asked for a scanner path (wp-admin, .env, *.php ...). Log lines written before the gateway
recorded user agents can only be judged by the scanner-path rule, so their "people" numbers run high.
"""
import argparse
import collections
import datetime as dt
import json
import os
import re
import subprocess
import sys

TPE = dt.timezone(dt.timedelta(hours=8))
LINE = re.compile(r'^(\S+?)/(\S+) (\S+) (\S+?)(/\S*)? -> (\d{3}) in ([\d.]+)ms .*?client=(\S+)(?: proto=\S+ trace=\S+(?: ua="(.*)")?)?')
BOT_UA = re.compile(
    r'bot|crawl|spider|slurp|scan|facebookexternalhit|meta-external|preview|monitor|uptime|headless|phantom|curl|wget|'
    r'python|aiohttp|httpx|go-http|okhttp|java/|libwww|axios|node-fetch|undici|postman|insomnia|scrapy|zgrab|masscan|'
    r'nmap|nikto|censys|expanse|palo alto|l9explore|feedfetcher|ahrefs|semrush|dataprovider|gptbot|claude|ccbot|'
    r'bytespider|petal|yandex|baidu|bing|google(?!\s*chrome)|duckduck|apple(bot|coremedia)|whatsapp|'
    r'lighthouse|pagespeed|chrome-lighthouse|playwright|puppeteer|selenium', re.I)
SCANNER_PATH = re.compile(
    r'\.(php\d?|asp|aspx|jsp|cgi|env|git|sql|bak|zip|tar|gz|ya?ml|ini|log)(/|$)|/wp-|/wordpress|/xmlrpc|/\.(?!well-known/)[a-z]|/cgi-bin|'
    r'/phpmyadmin|/admin(/|$)|/actuator|/vendor/|/boaform|/owa/|/solr|/console|/manager/html|/autodiscover|/cdn-cgi/', re.I)
ASSET = re.compile(r'\.(js|mjs|css|png|jpe?g|gif|svg|ico|woff2?|ttf|json|txt|xml|map|webp|avif|mp3|ogg|wasm)$', re.I)
SECTIONS = (
    ('塔防', ('/vers', '/api/csg')),
    ('五子棋', ('/gomoku', '/api/gmk')),
    ('登入頁', ('/login',)),
    ('贊助頁', ('/sponsor',)),
)


def section(path):
    for name, prefixes in SECTIONS:
        if path.startswith(prefixes):
            return name
    return '平台其他'


def is_page(method, path):
    return method == 'GET' and '/api/' not in path and '/_next/' not in path and not ASSET.search(path)


def parse(stream, site, since, until):
    rows = []
    for line in stream:
        try:
            entry = json.loads(line)
        except ValueError:
            continue
        if entry.get('Category') != 'Gateway.Access':
            continue
        m = LINE.match(entry.get('Message', ''))
        if not m or m.group(1) != site:
            continue
        when = dt.datetime.fromisoformat(entry['Timestamp'].replace('Z', '+00:00')).astimezone(TPE)
        if not (since <= when.date() <= until):
            continue
        rows.append({'day': when.date().isoformat(), 'method': m.group(3), 'path': m.group(5) or '/',
                     'status': int(m.group(6)), 'ms': float(m.group(7)), 'ip': m.group(8), 'ua': m.group(9)})
    return rows


def summarise(rows):
    scanners = {r['ip'] for r in rows if SCANNER_PATH.search(r['path'])}
    days = collections.OrderedDict()
    sections = collections.defaultdict(lambda: [0, set()])
    pages = collections.Counter()
    people_ms = []
    no_ua_days = set()
    for r in rows:
        d = days.setdefault(r['day'], {'requests': 0, 'bot_requests': 0, 'views': 0, 'visitors': set(), 's4': 0, 's5': 0,
                                       'starts': 0, 'ends': 0, 'players': set()})
        d['requests'] += 1
        if r['ua'] is None:
            no_ua_days.add(r['day'])
        bot = r['ip'] in scanners or (r['ua'] is not None and (r['ua'] in ('', '-') or bool(BOT_UA.search(r['ua']))))
        if bot:
            d['bot_requests'] += 1
            continue
        people_ms.append(r['ms'])
        if r['method'] == 'POST' and r['path'] == '/beacon/vers/start':
            d['starts'] += 1
            d['players'].add(r['ip'])
        elif r['method'] == 'POST' and r['path'] == '/beacon/vers/end':
            d['ends'] += 1
        if r['status'] >= 500:
            d['s5'] += 1
        elif r['status'] >= 400:
            d['s4'] += 1
        if is_page(r['method'], r['path']):
            d['views'] += 1
            d['visitors'].add(r['ip'])
            pages[r['path']] += 1
            s = sections[section(r['path'])]
            s[0] += 1
            s[1].add(r['ip'])
    people_ms.sort()
    return {
        'days': [{'day': k, 'requests': v['requests'], 'crawler_requests': v['bot_requests'], 'page_views': v['views'],
                  'visitors': len(v['visitors']), 'errors_4xx': v['s4'], 'errors_5xx': v['s5'],
                  'vers_matches_started': v['starts'], 'vers_matches_finished': v['ends'], 'vers_players': len(v['players']),
                  'user_agent_recorded': k not in no_ua_days} for k, v in days.items()],
        'sections': [{'section': k, 'page_views': v[0], 'visitors': len(v[1])}
                     for k, v in sorted(sections.items(), key=lambda kv: -kv[1][0])],
        'top_pages': [{'path': p, 'page_views': n} for p, n in pages.most_common(15)],
        'response_ms': {'p50': people_ms[len(people_ms) // 2], 'p95': people_ms[int(len(people_ms) * 0.95)]} if people_ms else None,
        'totals': {'requests': len(rows), 'crawler_requests': sum(v['bot_requests'] for v in days.values()),
                   'page_views': sum(v['views'] for v in days.values()),
                   'visitors': len({ip for v in days.values() for ip in v['visitors']})},
    }


def merge_saved(report, save_dir, since, until, today, include_today):
    """Save finished days; a saved day wins over the live log only when it saw more requests (the log was cut)."""
    os.makedirs(save_dir, exist_ok=True)
    live = {d['day']: d for d in report['days']}
    merged = []
    day = since
    while day <= until:
        key = day.isoformat()
        path = os.path.join(save_dir, key + '.json')
        saved = None
        if os.path.exists(path):
            with open(path, encoding='utf-8') as f:
                saved = json.load(f)
        row = live.get(key)
        if saved and (row is None or saved['requests'] > row['requests']):
            row = dict(saved, from_saved=True)
        elif row and (day < today or include_today):
            with open(path, 'w', encoding='utf-8') as f:
                json.dump(row, f, ensure_ascii=False)
        if row:
            merged.append(row)
        day += dt.timedelta(days=1)
    report['days'] = merged
    report['totals']['requests'] = sum(d['requests'] for d in merged)
    report['totals']['crawler_requests'] = sum(d['crawler_requests'] for d in merged)
    report['totals']['page_views'] = sum(d['page_views'] for d in merged)
    report['totals']['visitor_days'] = sum(d['visitors'] for d in merged)
    report['saved_days'] = [d['day'] for d in merged if d.get('from_saved')]


def markdown(report, site, since, until):
    t = report['totals']
    out = [f'# {site} 流量回報 {since} ~ {until}（台灣時間）', '',
           f"請求 {t['requests']}，其中爬蟲與掃描 {t['crawler_requests']}；真人頁面瀏覽 {t['page_views']}，" + (f"各日訪客加總 {t['visitor_days']}。" if report.get('saved_days') else f"訪客（不重複位址）{t['visitors']}。"), '',
           '| 日期 | 請求 | 爬蟲 | 頁面瀏覽 | 訪客 | 4xx | 5xx | 塔防開局 | 塔防打完 | 塔防玩家 |', '|---|---|---|---|---|---|---|---|---|---|']
    for d in report['days']:
        mark = ('' if d['user_agent_recorded'] else ' *') + (' †' if d.get('from_saved') else '')
        out.append(f"| {d['day']}{mark} | {d['requests']} | {d['crawler_requests']} | {d['page_views']} | {d['visitors']} | {d['errors_4xx']} | {d['errors_5xx']} | "
                   f"{d.get('vers_matches_started', '-')} | {d.get('vers_matches_finished', '-')} | {d.get('vers_players', '-')} |")
    if any(not d['user_agent_recorded'] for d in report['days']):
        out += ['', '\\* 這天有部分紀錄沒有瀏覽器資訊，只能用掃描路徑判斷爬蟲，真人數字偏高。']
    if report.get('saved_days'):
        out += ['', "† 來自每日存檔（原始紀錄已不在）。下面的區域與頁面統計只含原始紀錄還在的日子。"]
    out += ['', '| 區域 | 頁面瀏覽 | 訪客 |', '|---|---|---|']
    out += [f"| {s['section']} | {s['page_views']} | {s['visitors']} |" for s in report['sections']]
    out += ['', '| 頁面 | 瀏覽 |', '|---|---|']
    out += [f"| {p['path']} | {p['page_views']} |" for p in report['top_pages']]
    if report['response_ms']:
        out += ['', f"回應時間（真人請求）：中位數 {report['response_ms']['p50']} ms，95% 在 {report['response_ms']['p95']} ms 內。"]
    return '\n'.join(out)


def main():
    ap = argparse.ArgumentParser(description=__doc__.split('\n')[0])
    ap.add_argument('--days', type=int, default=7)
    ap.add_argument('--since')
    ap.add_argument('--until')
    ap.add_argument('--site', default='daywar')
    ap.add_argument('--container', default='edge-gateway-1')
    ap.add_argument('--stdin', action='store_true')
    ap.add_argument('--json', action='store_true')
    ap.add_argument('--save-dir')
    ap.add_argument('--include-today', action='store_true', help='also save today so far (before a gateway rebuild)')
    a = ap.parse_args()
    today = dt.datetime.now(TPE).date()
    until = dt.date.fromisoformat(a.until) if a.until else today
    since = dt.date.fromisoformat(a.since) if a.since else until - dt.timedelta(days=a.days - 1)
    if a.stdin:
        rows = parse(sys.stdin, a.site, since, until)
    else:
        start = dt.datetime.combine(since, dt.time(), TPE).astimezone(dt.timezone.utc).strftime('%Y-%m-%dT%H:%M:%SZ')
        proc = subprocess.Popen(['docker', 'logs', '--since', start, a.container], stdout=subprocess.PIPE,
                                stderr=subprocess.STDOUT, text=True, errors='replace')
        rows = parse(proc.stdout, a.site, since, until)
        proc.wait()
    report = summarise(rows)
    if a.save_dir:
        merge_saved(report, a.save_dir, since, until, today, a.include_today)
    print(json.dumps(report, ensure_ascii=False, indent=1) if a.json else markdown(report, a.site, since, until))


if __name__ == '__main__':
    main()
