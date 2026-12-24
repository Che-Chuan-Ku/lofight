@command
Feature: 第二款遊戲共用後端
  DAYWAR ver.C 與 ver.S 共用開局、結算、排行榜、錢包 API，以 game 區分；資料互不影響。
  # 裁決 2026-12-24：金幣不共用（每位玩家每款遊戲一個錢包）；加開車位免費，後端不記錄
  # ver.C 的 bossSeq 是關卡序號（1–5），killedAtSecond 是累計秒數；只有 BRONZE；不發賽季獎勵

  Background:
    Given 現在時間為 "2026-11-01T12:00:00Z"
    And 後端設定的目前版本前兩碼為 "19.0"
    And 系統中有以下玩家：
      | 玩家 | playerKind | nickname | deviceId | isSilverUnlocked | isVoided |
      | 小明 | MEMBER     | 勇者248  |          | false            | false    |
      | 小華 | MEMBER     | 小華     |          | false            | false    |
    And 玩家 "小明" 的金幣餘額為 10
    And 目前以玩家 "小明" 的有效存取權杖操作

  Rule: 前置（參數）- game 缺省為 VERS，ver.C 只接受 BRONZE

    Example: 未帶 game 的查詢視為 ver.S
      When 查詢排行榜：
        | tier   |
        | BRONZE |
      Then 操作成功
      And 回應的 game 應為 "VERS"

    Scenario Outline: 不合法的 game 或 tier 操作失敗
      When 以 game "<game>"、tier "<tier>" 開局
      Then 操作失敗，錯誤代碼為 "<code>"
      And 玩家 "小明" 的 run 數應為 0

      Examples:
        | game | tier   | code   |
        | VERX | BRONZE | 400012 |
        | VERC | SILVER | 400013 |

    Example: ver.C 的賽季不跟隨 ver.S 版號
      When 以 game "VERC"、tier "BRONZE" 開局
      Then 操作成功
      And 回應的 game 應為 "VERC"
      And 回應的 boardVersion 應為 "1.0"

  Rule: 後置（狀態）- ver.C 的金幣與成績不影響 ver.S

    Example: 全破入帳到 ver.C 錢包，ver.S 的餘額、排行榜、silver 解鎖不變
      When 玩家 "小明" 完成一局 ver.C：
        | gameSeconds | isVictory | clears                        |
        | 420         | true      | 1@50,2@120,3@200,4@300,5@420 |
      Then 操作成功
      And 本局入帳應為 100，ver.C 餘額應為 100，未解鎖 silver
      And 玩家 "小明" 的錢包查詢應為：
        | game | coins | ledgerCount |
        |      | 10    | 0           |
        | VERS | 10    | 0           |
        | VERC | 100   | 5           |
      And game "VERS" 的 BRONZE 榜應為空
      And game "VERC" 的 BRONZE 榜應依序為：
        | nickname | gameSeconds | bossesKilled |
        | 勇者248  | 420         | 5            |

    Example: ver.C 過關數不算進 ver.S 的 silver 解鎖提示
      Given 玩家 "小明" 已完成一局 ver.C：
        | gameSeconds | isVictory | clears    | deathCause   |
        | 130         | false     | 1@50,2@120 | SLOTS_JAMMED |
      When 查詢玩家進度
      Then 操作成功
      And 回應的 bronzeBestBossesKilled 應為 0

  Rule: 前置（狀態）- ver.C 結算須合理，否則 run 判定檢查失敗且不入帳

    Scenario Outline: 不合理的結算
      When 玩家 "小明" 完成一局 ver.C：
        | gameSeconds   | isVictory   | clears   | deathCause   |
        | <gameSeconds> | <isVictory> | <clears> | <deathCause> |
      Then 操作失敗，錯誤代碼為 "<code>"
      And 玩家 "小明" 的錢包查詢應為：
        | game | coins | ledgerCount |
        | VERC | 0     | 0           |

      Examples: 每列只有一個條件不成立
        | gameSeconds | isVictory | clears                       | deathCause   | code   |
        | 420         | true      | 1@50,2@120,3@200,4@300       |              | gam003 |
        | 420         | false     | 1@50,2@120,3@200,4@300,5@420 | SLOTS_JAMMED | gam003 |
        | 420         | false     | 1@50,3@200                   | SLOTS_JAMMED | gam003 |
        | 420         | false     | 1@150,2@120                  | SLOTS_JAMMED | gam003 |
        | 100         | false     | 1@50,2@120                   | SLOTS_JAMMED | gam003 |
        | 420         | false     | 1@20                         | SLOTS_JAMMED | gam003 |
        | 420         | false     | 1@100,2@110                  | SLOTS_JAMMED | gam003 |
        | 420         | false     | 1@50                         | RED_BREACH   | 400012 |

  Rule: 後置（狀態）- ver.C 敗局先比過關數，再比最後一關的過關時間

    Example: 塞住前掛機不會提高名次，過關較多者在前
      Given 玩家 "小華" 已完成一局 ver.C：
        | gameSeconds | isVictory | clears     | deathCause   |
        | 130         | false     | 1@50,2@120 | SLOTS_JAMMED |
      When 玩家 "小明" 完成一局 ver.C：
        | gameSeconds | isVictory | clears     | deathCause   |
        | 3000        | false     | 1@50,2@125 | SLOTS_JAMMED |
      Then game "VERC" 的 BRONZE 榜應依序為：
        | nickname | gameSeconds | bossesKilled |
        | 小華     | 130         | 2            |
        | 勇者248  | 3000        | 2            |
      When 玩家 "小明" 完成一局 ver.C：
        | gameSeconds | isVictory | clears            | deathCause   |
        | 900         | false     | 1@50,2@125,3@800 | SLOTS_JAMMED |
      Then game "VERC" 的 BRONZE 榜應依序為：
        | nickname | gameSeconds | bossesKilled |
        | 勇者248  | 900         | 3            |
        | 小華     | 130         | 2            |
