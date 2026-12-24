# 與 ver.S 共用後端、掛上 platform

路徑相對 repo 根目錄；`backend/` 指 `games/vers/backend/`。後端、登入、平台掛載都已上線（2026-12-24，v19.3.14）。

## 目前狀態

- 正式 build 連真後端；`npm run dev` 預設用本機假後端，`VITE_API_MOCK=false` 改連真後端。
- 沒登入也能玩，但不開局、不結算，成績不保留。
- 後端必須先有 V9。舊版後端不認得 `game`，會把 ver.C 開局當成 ver.S，前端會拒收回應，但留下一筆未結算的 run。

## 契約

| 操作 | 改動 |
|---|---|
| `POST /runs` | request、response 多 `game`（缺省 `VERS`）；`VERC` 只接受 `BRONZE`、不帶 buff |
| `POST /runs/{id}/actions/settle` | response 多 `game`；`deathCause` 新增 `SLOTS_JAMMED`，只給 ver.C 用 |
| `GET /leaderboards` | query、response 多 `game`；成績列多 `bossesKilled`（ver.S 恆 null） |
| `GET /players/me/wallet`、`/players/me/coin-ledger-entries` | query 多 `game` |

一關對應契約裡的一個 boss：`bossSeq` 1–5，`killedAtSecond` 是累計秒數，五關全過才是 `isVictory`。

## 後端改了什麼

- **V9 migration**：`runs`、`wallets`、`coin_ledger_entries`、`leaderboard_entries` 加 `game`，既有資料都是 ver.S。
- **錢包**：每位玩家每款遊戲一個。ver.C 的在第一次結算時建立。
- **結算驗證**：關卡由 1 起連續、每關不短於最短時間、不超過總秒數、伺服器經過時間足夠。
- **排名**：ver.C 敗局先比過關數，再比最後一關的過關時間。
- **ver.S 專屬**：silver 解鎖、商店、廣告獎勵、賽季獎金都不看 ver.C。
- **ver.C 賽季**：`application.yml` 的 `game.verc.board-version`，目前 `1.0`，不跟 ver.S 版號走，換季不發獎金。

**部署與回退**
- 部署時新舊版同時跑的空檔，舊版無法建立全新帳號（V9 換掉了它用的唯一索引），換版完成就恢復。既有玩家不受影響。
- 回退舊版前，要先補回 `wallets (player_id)` 的唯一索引；已經有 ver.C 錢包的玩家，在舊版會讀到兩個錢包而出錯。所以先讓新後端穩定，再開放 ver.C。
- `backend/sql/2026-11-04-purge-bronze-old-victories.sql` 沒有分遊戲，V9 之後**不要再跑**，會刪掉 ver.C 的全破成績。

**改關卡時要一起改** `game.verc.boss-spawn-seconds`：每關人數累加 ÷ 20，再乘 0.9。設太高會把正常成績判成無效。

## 帳號

`src/lib/session.js` 接 `shared/account-client`，登入網址 `/login.html?next=/verc/`。平台 token 的 audience 已含 `vers`，後端共用，不用另外簽發。

## 平台掛載

- `games/verc/Dockerfile`：nginx 提供單檔頁面，沒有自己的 API。
- 平台 nginx 把 `/verc/` 轉給 `VERC_UPSTREAM`；沒設時該路徑回 503，其他遊戲不受影響。
- 首頁卡片在 `platform/site/build.mjs`，樣式在 `shared/site-chrome/theme-platform.css`。
- `docker-compose.platform.yml` 與 `deploy/docker-compose.prod.yml` 已加 `verc`。`render.yaml` **沒加**：每個 web service 要另外付費。

上線分兩批：先後端（V9），確認穩定後再上 `games/verc`、平台與 compose 的改動，因為首頁卡片會跟著出現。

## 已裁決（2026-12-24）

- **金幣不共用**：ver.C 有自己的錢包與流水，不能在 ver.S 商店使用，反之亦然。
- **加開車位免費**：每關一次，不花金幣、不看廣告，後端不用記錄。

## 待定

- ver.C 的金幣用途。目前只累積、沒有地方花；每關 5／10／15／25／45 是假後端的暫定值。
