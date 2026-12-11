@cross
Feature: 平台帳號對應玩家
  CHANGE 2026-12-11（SSO P2）：玩家以平台帳號登入。塔防的 players 以 account_id（平台帳號 UUID，唯一）對應平台帳號，
  內部 bigint 主鍵與所有外鍵不變。帶有效平台權杖的第一次呼叫自動建立玩家列與金幣 0 的錢包（並發安全，只建一列）；
  之後每次帶權杖的請求，若權杖的 nickname 與塔防保存的暱稱快照不同就更新快照（排行榜顯示快照）。
  暱稱正本在平台帳號（改暱稱走平台 PATCH /api/acct/v1/me）；塔防不再產生預設暱稱、不再提供改暱稱端點、暱稱不需唯一。

  Background:
    Given 現在時間為 "2026-12-11T12:00:00Z"
    And 系統中有以下玩家：
      | 玩家 | playerKind | nickname | deviceId | isSilverUnlocked | isVoided |
      | 小明 | MEMBER     | 勇者248  |          | true             | false    |

  Rule: 後置（狀態）- 平台帳號第一次帶有效權杖呼叫時自動建立玩家

    Example: 首次呼叫建立玩家，暱稱取自權杖、尚未解鎖 EXTRA、金幣 0
      Given 目前以新的平台帳號 "新手" 操作，權杖暱稱為 "勇者042"
      When 查詢玩家進度
      Then 操作成功
      And 回應資料應為：
        | nickname | playerKind | isSilverUnlocked | silverUnlockBossSeq | bronzeBestBossesKilled |
        | 勇者042  | MEMBER     | false            | 9                   | 0                      |
      And 平台帳號 "新手" 對應的玩家數應為 1
      And 平台帳號 "新手" 對應玩家的金幣餘額應為 0

    Example: 同一平台帳號再次呼叫不重複建立
      Given 目前以新的平台帳號 "新手" 操作，權杖暱稱為 "勇者042"
      When 查詢玩家進度
      And 查詢玩家進度
      Then 操作成功
      And 平台帳號 "新手" 對應的玩家數應為 1

    Example: 同一平台帳號並發的第一次呼叫只建立一位玩家與一個錢包
      Given 目前以新的平台帳號 "新手" 操作，權杖暱稱為 "勇者042"
      When 同時送出 5 次查詢玩家進度
      Then 並發請求應全部成功
      And 平台帳號 "新手" 對應的玩家數應為 1
      And 平台帳號 "新手" 對應玩家的錢包數應為 1

    Example: 既有玩家帶自己的權杖呼叫時不另建玩家
      Given 目前以玩家 "小明" 的有效存取權杖操作
      When 查詢玩家進度
      Then 操作成功
      And 回應資料應為：
        | nickname | isSilverUnlocked |
        | 勇者248  | true             |
      And 系統中玩家總數應為 1

  Rule: 後置（狀態）- 暱稱快照隨權杖的 nickname 更新

    Example: 權杖暱稱與快照不同時更新快照
      Given 目前以玩家 "小明" 的平台權杖操作，權杖暱稱為 "小明改名"
      When 查詢玩家進度
      Then 操作成功
      And 回應資料應為：
        | nickname |
        | 小明改名 |
      And 玩家 "小明" 應為：
        | nickname | isSilverUnlocked |
        | 小明改名 | true             |

    Example: 不同玩家可以使用相同暱稱（暱稱不唯一）
      Given 目前以新的平台帳號 "同名者" 操作，權杖暱稱為 "勇者248"
      When 查詢玩家進度
      Then 操作成功
      And 回應資料應為：
        | nickname |
        | 勇者248  |
      And 系統中玩家總數應為 2
