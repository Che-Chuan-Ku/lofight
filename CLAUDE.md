# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

DAYWAR（repo 名 lofight）：個人創作平台，monorepo。`platform/` 是平台服務（nginx gateway＋選擇頁與隱私權／條款／聯絡頁，網域根路徑）；`games/vers/` 是塔防遊戲「DAYWAR ver.S」（HTML5 canvas，React 19 + Vite 8 前端，Spring Boot 3.2 / Java 17 後端，PostgreSQL），掛在 `/vers/`，API 在 `/api/csg/v1`；`games/verc/` 是停車場解謎遊戲「DAYWAR ver.C」（純前端，React 19 + Vite 8 單檔），掛在 `/verc/`，共用塔防的後端（`game=VERC`）。
每個服務各自一個 Docker image，部署在自有 VPS（`deploy/docker-compose.prod.yml`，見下方「部署」）。對外的 HTTPS 入口是 edge gateway（`deploy/gateway`），把 `/api/acct/**` 直接轉給帳號服務（`platform/account`），其餘轉給平台 nginx；平台 nginx 再依 `VERS_UPSTREAM` 轉 `/vers/**` 與 `/api/csg/v1/**`、依 `VERC_UPSTREAM` 轉 `/verc/**`。語言：UI 文案繁體中文，程式註解英文。
平台化的分期計畫與裁決：`games/vers/specs/plans/daywar-platform/執行計畫.md`。本機整套：repo 根目錄 `docker compose -f docker-compose.platform.yml up -d --build`（入口 http://localhost:8088）。

## 部署（VPS，手動）

**push 不會部署**，`main` 也不是正式站的版本依據。`render.yaml`、`README.md` 與 `games/vers/backend/DEPLOY.md` 裡的 Render 流程已停用。上線前必須取得使用者同意；主機位址與憑證不寫進 repo。

1. 只上傳已 commit 的內容：`git archive HEAD` 解到暫存目錄，再 `rsync -rlc` 到 VPS 的 `/home/deploy/daywar/`。不要直接同步工作目錄（有未追蹤的規格與本機設定檔）。
2. 有新 migration 時，先在 VPS 用 `pg_dump` 備份並確認可讀，替現行 image 另打回退標籤。
3. 在 VPS 的 `/home/deploy/daywar/deploy` 執行 `docker compose -f docker-compose.prod.yml build <服務>`，再 `up -d --no-deps <服務>`。服務名：`platform`、`vers`、`verc`、`account`。重啟 `vers` 會讓遊戲 API 短暫中斷。
4. 從外網確認 `/`、`/vers/`、`/verc/`、`/gomoku` 與排行榜 API，並查容器紀錄。

秘密值只放 VPS 的 `deploy/.env`（範本 `deploy/env.example`），不讀出、不輸出。

## 版號規則（每次 commit 都要改）

每個 commit 前先改版號，三處同步：`games/vers/package.json`（用 `npm version X.Y.Z --no-git-tag-version`，會連 `package-lock.json` 一起改）與 `games/vers/backend/pom.xml` 第 16 行 `<version>`。遊戲右下角顯示的版號來自 games/vers/package.json。只改 ver.C 或平台時也升這個版號；`games/verc/package.json` 的版號不跟著走。

**版號同時是賽季鍵**：後端從 `games/vers/backend/pom.xml` 版號取「大.中」當排行榜 boardVersion（`game.build-version` 由 Maven resource filtering 填入，無法解析則啟動失敗）。升**大版本或中版本**＝開新賽季：部署後後端啟動時會自動把上一賽季（最早 19.0）兩榜前 5 名的已綁定玩家發放 1,200／800／400／200／100 金幣，**不可撤回**，升版前先確認排行榜狀態。小版本不切賽季。ver.C 不看這個版號：賽季固定在 `application.yml` 的 `game.verc.board-version`，不發賽季獎金。

每次升版同時在 `games/vers/src/content/changelog.js` 新增該版摘要（首頁「開發者日誌」頁顯示；玩家視角、不寫數值與機制；語氣冷傲幽默）。**commit 與上線前，該版日誌文案必須先給使用者看過並確認。**

| 位 | 何時進位 | 例子 |
|---|---|---|
| 大版本 X | 系統性更換：風格、遊戲玩法、遊戲模式 | 階層改制、整體視覺換風格 |
| 中版本 Y | 影響核心玩法：新增魔王、魔王招數增減、新武器／道具上市 | 新 buff 道具、第 6 王加閃電球 |
| 小版本 Z | 零碎、不嚴重影響玩家秒數的優化：攻擊特效、機制小調整、UI 修改 | 圖示更換、文案、預警底色 |

## 常用指令

塔防所有檔案在 `games/vers/`（monorepo；ver.C 在 `games/verc/`，部署設定在 `deploy/`）。以下指令與「架構要點」「寫碼規則」中的路徑，除特別標明 repo 根目錄外，一律相對 `games/vers/`。

```bash
cd games/vers
npm run dev                          # Vite，預設 MSW 假後端（src/mocks），不需後端
VITE_API_MOCK=false npm run dev      # 連真後端：/api 代理到 API_PROXY_TARGET（預設 http://localhost:8080）
npm run build                        # 單檔 dist/index.html（vite-plugin-singlefile）
npm run test:contract                # api.yml ↔ src/lib/api + zod + MSW 機械比對（欄位/必填/nullable/enum/錯誤碼）
npm run test:e2e                     # Playwright：mock 專案（port 5199）＋ prod 專案（build 後 4199，無後端可開局）
npx playwright test tests/e2e/mock/economy.spec.js --project=mock   # 單一 spec
npx playwright test --project=mock -g "閃電球"                        # 依標題過濾
npm run test:e2e:backend             # 對真後端（E2E_BACKEND_URL，預設 http://localhost:18080）

(cd backend && docker compose up -d --build)        # 本機後端 + Postgres（port 8080/5432），image 內含前端
backend/mvnw -q clean test -Dtest=RunCucumberTest -Dcucumber.filter.tags="not @ignore"   # 後端 e2e（Testcontainers，需 docker）
bash integration-test/run.sh         # 全端整合測試：起獨立 docker stack，Playwright 打真後端，證據到 integration-test/evidence/$IT_DATE
```

`backend/.env` 與 `.env.local` 放本機的 `GOOGLE_CLIENT_ID` / `VITE_GOOGLE_CLIENT_ID`、`ADSENSE_PUBLISHER_ID` / `VITE_ADSENSE_PUBLISHER_ID`，都已 gitignore。用 `>>` 追加前確認檔尾有換行，否則兩個變數會黏成一行。

ver.C（在 `games/verc/` 執行）：

```bash
npm run dev                          # port 5175，預設本機假後端；VITE_API_MOCK=false 連真後端
npm test                             # 引擎與關卡（node --test）
npm run test:e2e                     # Playwright，手機尺寸，含各尺寸滿版檢查
STACK_URL=http://localhost:8088 npm run test:stack   # 對本機整套平台：註冊 → 玩 → 結算 → 排行榜
```

## 架構要點

**塔防服務**：`games/vers/backend/Dockerfile`（build context = repo 根目錄，根目錄 `.dockerignore` 白名單；本機驗證：repo 根目錄 `docker build -f games/vers/backend/Dockerfile .`）先用 Node 階段 `npm run build`，再 Maven 打 jar；Spring Boot 同時提供 `/vers/`（頁面，靜態檔在 `/app/static/vers/`；`/` 會轉到 `/vers/`）與 `/api/csg/v1`。`backend/docker-entrypoint.sh` 啟動時把 `GOOGLE_CLIENT_ID`、`ADSENSE_PUBLISHER_ID` 寫進 `index.html` 的 `<meta>`、把 `DATABASE_URL`/`PORT`（若有設）轉成 Spring 變數。`/ads.txt`、根 `robots.txt`／`sitemap.xml` 由平台（`platform/docker-entrypoint.sh`、`platform/site/build.mjs`）提供。所以**換 ID 只要重新部署，不用重 build**。`ADSENSE_PUBLISHER_ID` 留空＝廣告功能關閉（無 script、商店無卡片、API 回 eco003）。前端 `src/lib/env.js` 先讀 meta，dev 才退回 `VITE_*`。

**ver.C**（`games/verc/`）：`src/game/` 是純引擎（`engine.js`、`levels.js`、`belt.js`、`geometry.js`；`view.js` 算滿版可視範圍，`render.js` 照它把場景畫到螢幕邊緣），`src/lib/session.js` 接 `shared/account-client`。沒登入可玩但不保存。金幣、錢包、排行榜都與 ver.S 分開。改關卡人數時要同步改後端的 `game.verc.boss-spawn-seconds`。契約、後端改動與回退步驟：`games/verc/docs/backend-integration.md`。

**前端分層**（`src/`）
- `game/`：純引擎，無 React。`constants.js`（BOSS_PLAN、EXTRA_PLAN、STORM、SECRET_BOSS、LASER 等所有數值）、`engine.js`（狀態 `S`、update loop、門/魔王/技能/結算摘要）、`render.js`、`abilities.js`（門與「?」選項）、`tiles.js`/`path.js`。
- `hooks/useGame.js`：把引擎接到 React；`?debug` 且非 production 時掛 `window.__game`（`secret()`、`extra()`、`storm()`、`state()` 等鉤子，測試靠它快轉），production build 會剔除。
- `App.jsx`：畫面狀態機（home/login/loadout/game/result/shop/wallet/leaderboard/privacy），對局結束後呼叫 `settle`。
- `lib/api/`：`operations.js` 一張表同時供 API 函式、MSW 與 contract 測試；`client.js` 處理回應信封、zod 驗證（schema 不符視為錯誤並 console.error）、401 自動換發一次。`lib/types/*.schema.js` 可選欄位一律 `.nullable().optional()`（後端沒有 @JsonInclude，null 會明確序列化）。
- `lib/settlement.js`：引擎摘要 → settleRun body。隱藏第 9 關是純前端：結算永遠以 NORMAL 勝局送 bossKills 1–8、**不送 secret 欄位**；打完隱藏王送全程秒數，死於隱藏王送第 8 王秒數。
- `lib/labels.js`：API 值 BRONZE/SILVER 對應顯示名 NORMAL/EXTRA 與所有玩家可見文案；`lib/banner.js` 登入提示橫幅規則（旗標只在橫幅真的顯示後才寫）；`lib/ads.js` Ad Placement API（`adBreak` → `beforeReward` 才啟用卡片 → 點擊 `showAdFn` → `adViewed` 才 `claimAdReward`）。
- `mocks/`：MSW handlers 與 `db.js`，資料對齊 features 的 Background；`failNext(op, kind)` 可製造錯誤。

**後端**（`backend/`，package `com.crowdsiege.api`，名稱改 DayWar 時刻意未改 package）：controller → service → repository，JWT filter 只守 `/api/**`。`BuffItem` 以明確代碼存 DB（新增品項放最後、API 排序用 `DISPLAY_ORDER`）。Flyway V1–V9 都已部署，**不要改既有 migration**，新增用 V10+。V9 起錢包、對局、流水、排行榜都有 `game` 欄位，新查詢要帶 `game` 條件。測試是 Cucumber e2e：`backend/src/test/resources/features/` 是指向 `specs/features/` 的 symlink，step 類在 `steps/<domain>/<handler>/`。

**規格與流程**：`specs/`（api.yml、erm.dbml、features/、ui/、activities/、clarify/）由 SDD Skill Factory 的 aiworkflow 產出，狀態在 `specs/workflow-state.yml`；`prototype/` 是 UIUX 原型與交接文件；`frontend-state/_module-state.yml` 記前端決策 FE-xx；`integration-test/REPORT.md` 是最近一輪整合測試報告。只有 `specs/features/` 進 git（讓後端測試 symlink 可解）；其餘 specs/prototype/integration-test 目錄刻意未追蹤。改遊戲規則或契約時，把裁決寫進 `specs/clarify/` 與對應 `specs/ui/*.md`，契約改動要同步 api.yml、erm.dbml、features、後端、前端 zod，並以 `npm run test:contract` 與後端 Cucumber 驗證。

## 寫碼時的固定規則

- 玩家可見文字：階層只稱 NORMAL / EXTRA（API 值仍 BRONZE/SILVER）；不得出現「經典、特殊、基本、進階、普通、困難」等分類形容詞，不得用「贊助、支持我們」等字樣誘導看廣告；不透露系統機制。
- 排行榜暱稱只用玩家輸入或系統預設，不用 Google 名稱或 email；畫面不顯示 email。
- build 產物不得含本機路徑、email、token；`data-adbreak-test` 只在非 production。
- 不在 repo 內建 `.bak`；不主動 commit / push，也不主動部署。
- 後端審核與整合測試常見坑：負向測試要確保只有一個條件不成立（例如先讓「伺服器經過時間 ≥ gameSeconds」成立再測進場秒數）；DTO 改欄位後跑 contract 測試。
