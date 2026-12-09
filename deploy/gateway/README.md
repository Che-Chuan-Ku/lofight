# 共用入口 gateway（YARP）

這台主機上唯一佔用 80／443 的服務。每個網站一個設定檔，依網域把請求轉給各自的服務，HTTPS 憑證自動申請與續期。

## 加一個網站

1. 讓你的服務連得到 gateway，二選一：
   - Docker 服務：在你的 compose 把對外那個容器接上 `edge` 網路，並取一個別名。
     ```yaml
     services:
       web:
         networks:
           default:
           edge:
             aliases: [myapp-web]
     networks:
       edge:
         external: true
     ```
   - 直接跑在主機上的程式：upstream 寫 `http://host.docker.internal:埠號`（主機防火牆要允許 Docker 網段連該埠）。
2. 把網域的 DNS A 紀錄指到這台主機。
3. 複製 `sites/_example.json.disabled` 成 `sites/<你的站名>.json` 並修改。存檔後約 5 秒生效，不用重啟。
4. 憑證會在一分鐘內自動申請。DNS 還沒指過來就先設 `"tls": false`，指好再拿掉。

設定檔寫壞只會影響自己那個站，其他站不受影響；錯誤原因看下面的 `/sites`。同一個網域只能屬於一個站，後來的會被拒絕。

## 看狀態

```bash
curl -s localhost:9100/sites | python3 -m json.tool   # 已載入的站、憑證到期日、被拒絕的設定檔與原因
docker compose logs -f gateway | grep Gateway.Access   # 存取紀錄
docker compose logs certbot                            # 憑證申請紀錄
```

## 每個請求帶的識別

- 存取紀錄是 JSON，欄位有 `Site`、`Service`、`Owner`、`Host`、`Path`、`Status`、`DurationMs`、`Upstream`、`Route`、`Client`、`TraceId`。不記錄 query string。
- 轉給上游時加上 `X-Gateway-Site`（站名）、`X-Gateway-Service`（同一個站底下的哪個服務，由路由的 `service` 指定）、`X-Request-Id`、`traceparent`（W3C trace context）、`X-Forwarded-For/Proto/Host`。用戶端自己帶的 `X-Request-Id`、`X-Forwarded-*` 會被覆蓋。
- 回應也帶 `X-Request-Id`，可用來對照 gateway 與上游的紀錄。

## Observability

指標（`gateway.requests`、`gateway.request.duration`，依 `site`、`service` 分）與追蹤已在程式內產生。要匯出時在 `.env` 設
`OTEL_EXPORTER_OTLP_ENDPOINT`（例如 `http://otel-collector:4317`）後 `docker compose up -d`，不用改程式。

## 首次安裝

```bash
docker network create edge
docker compose up -d --build
```

需要 80 與 443 都能從外面連到（憑證驗證走 80）。`.env` 可選：`ACME_EMAIL`（憑證到期通知）、`ACME_STAGING=true`（測試用憑證，不佔正式額度）。
