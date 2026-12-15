@cross
Feature: 未登入可用範圍
  CHANGE 2026-12-11（SSO P2，站主裁決「可以玩，什麼都不存」）：未登入可在前端完整玩一局，但不呼叫需登入的 API；
  後端只開放查詢排行榜與瀏覽商店兩個讀取端點給未登入呼叫（見各自 feature），其餘一律 401003，且不寫任何資料。

  Background:
    Given 現在時間為 "2026-12-11T12:00:00Z"
    And 後端設定的目前版本前兩碼為 "19.3"
    And 廣告發布商 ID 已設定
    And 系統中有以下玩家：
      | 玩家 | playerKind | nickname | deviceId | isSilverUnlocked | isVoided |
      | 小明 | MEMBER     | 勇者248  |          | true             | false    |
    And 玩家 "小明" 的金幣餘額為 1000
    And 玩家 "小明" 有以下 run：
      | run  | tier   | equippedBuff | boardVersion | startedAt            | runState |
      | r-01 | BRONZE |              | 19.3         | 2026-12-11T11:58:00Z | OPEN     |
    And 目前未攜帶存取權杖

  Rule: 前置（參數）- 需登入的操作在未登入時被拒且不寫資料

    @error:401003
    Example: 未登入不能建立對局
      When 開局：
        | tier   | buffItems |
        | BRONZE |           |
      Then 操作失敗，錯誤代碼為 "401003"
      And 玩家 "小明" 的 run 數應為 1

    @error:401003
    Example: 未登入不能結算對局
      When 結算 run "r-01"：
        | gameSeconds | isVictory | bossKills | deathCause | deathBossSeq |
        | 30          | false     | 1@14      | RED_BREACH |              |
      Then 操作失敗，錯誤代碼為 "401003"
      And 玩家 "小明" 的金幣餘額應為 1000

    @error:401003
    Example: 未登入不能購買 buff
      When 購買 buff：
        | buffItem |
        | CANNON   |
      Then 操作失敗，錯誤代碼為 "401003"
      And 玩家 "小明" 的金幣餘額應為 1000
      And 事件數應為 0

    @error:401003
    Example: 未登入不能領取廣告獎勵
      When 領取廣告獎勵
      Then 操作失敗，錯誤代碼為 "401003"
      And 事件數應為 0

  Rule: 後置（回應）- 未登入可讀排行榜與商店

    Example: 未登入可查詢排行榜
      When 查詢排行榜：
        | tier   | boardVersion |
        | BRONZE |              |
      Then 操作成功
      And 回應中的 "myRank" 應為空

    Example: 未登入可瀏覽商店，品項不可購買且不記事件
      When 瀏覽商店
      Then 操作成功
      And 回應中的 "items" 應為：
        | buffItem     | isPurchasable |
        | ATTACK_SPEED | false         |
        | ATTACK       | false         |
        | CANNON       | false         |
        | LASER        | false         |
      And 事件數應為 0
