# DAYWAR ver.C

倒車場解謎＋配色接人的 HTML5 遊戲。架構比照 `games/vers`：純引擎＋React 19＋Vite 8、單檔輸出、掛在 `/verc/`。

```
npm install
npm run dev        # http://localhost:5175/verc/
npm run build      # dist/index.html（單檔）
npm test           # 引擎：座位與人數相符、每關可過、難度
npm run test:e2e   # Playwright：真實點擊跑完五關、結算、排行榜、塞住與救援
STACK_URL=http://localhost:8088 npm run test:stack   # 對整套平台：首頁卡片、註冊登入、真後端結算、排行榜
```

## 規則

- 點車，車沿箭頭直線開出。前方有車就撞一下退回；開得出去就停進車位。
- 人每排 4 個，在輸送帶上順時針繞圈，經過下方閘口時搭上同色的車。小車 16 人、中型 24 人、大型 40 人，坐滿就開走。
- 左右兩條隊伍補進輸送帶空出來的位置。
- 車位全滿、輸送帶上又沒有人能上車，就塞住了。每關可加開一個車位一次。
- 一局連跑五關，比總秒數。通過的關卡會開放下一關的單關練習。

## 程式

| 檔案 | 內容 |
|---|---|
| `src/game/constants.js` | 所有數值 |
| `src/game/levels.js` | 五關的排列與產生器（固定種子，產生時保證有出車順序）；第 5 關的排列在 `layout-rush.js`，量自參考影片 |
| `src/game/geometry.js` | 車輛碰撞與出口判定 |
| `src/game/belt.js` | 輸送帶路徑 |
| `src/game/engine.js` | 狀態與規則，不碰 DOM |
| `src/game/render.js` | canvas 繪圖，全部程式繪製，沒有外部圖檔 |
| `src/lib/api.js` | ver.S 契約＋`game` 欄位；dev 預設用本機假後端，正式 build 連真後端 |
| `src/lib/session.js` | 平台帳號登入狀態 |

`npm run dev` 與 e2e build（`VITE_DEBUG=1`）會掛 `window.__game`，正式 build 沒有。後端契約、部署順序與回退見 `docs/backend-integration.md`。
