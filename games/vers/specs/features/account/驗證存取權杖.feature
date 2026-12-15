@cross
Feature: 驗證存取權杖
  橫切關注點：除營運端點外，所有玩家操作需帶有效存取權杖（D03/D04）；CHANGE 2026-12-15 綠界回呼已移到平台。
  CHANGE 2026-12-11（SSO P2）：存取權杖改為平台帳號服務（platform/account）簽發的 JWT（ES256，15 分鐘，sub＝帳號 UUID，
  iss＝daywar.net，aud 含 vers，帶 kid 與 nickname，無 email）。塔防只用公鑰驗證，不再簽發任何權杖；舊的塔防權杖一律被拒。
  驗證項目：簽章（設定的公鑰）、演算法只允許 ES256、exp 必須存在且未過、iss 相符、aud 含 vers、sub 為 UUID、nickname 存在且 1–12 字。
  例外：查詢排行榜與瀏覽商店允許不帶權杖（見各自 feature），但帶了權杖仍須有效。

  Background:
    Given 現在時間為 "2026-12-11T12:00:00Z"
    And 系統中有以下玩家：
      | 玩家 | playerKind | nickname | deviceId | isSilverUnlocked | isVoided |
      | 小明 | MEMBER     | 勇者248  |          | false            | false    |
    # 以「查詢玩家進度」為受保護操作的代表載體；所有受保護 endpoint 共用同一檢查

  Rule: 前置（參數）- 存取權杖必須提供

    @error:401003
    Example: 未攜帶存取權杖時被拒
      Given 目前未攜帶存取權杖
      When 查詢玩家進度
      Then 操作失敗，錯誤代碼為 "401003"

  Rule: 前置（狀態）- 存取權杖必須未過期

    @error:401002
    Example: 平台權杖已過期時被拒
      Given 目前以玩家 "小明" 已過期的存取權杖操作
      When 查詢玩家進度
      Then 操作失敗，錯誤代碼為 "401002"

    Example: 平台權杖未過期時放行
      Given 目前以玩家 "小明" 的有效存取權杖操作
      When 查詢玩家進度
      Then 操作成功

  Rule: 前置（狀態）- 只接受平台帳號服務簽發、給本遊戲使用的權杖

    @error:401001
    Example: 舊版塔防權杖（HS256，sub 為玩家流水號）一律被拒
      Given 目前以玩家 "小明" 的舊版塔防權杖操作
      When 查詢玩家進度
      Then 操作失敗，錯誤代碼為 "401001"

    @error:401001
    Scenario Outline: 不合格的平台權杖被拒：<不合格之處>
      Given 目前以玩家 "小明" 不合格的平台權杖操作："<不合格之處>"
      When 查詢玩家進度
      Then 操作失敗，錯誤代碼為 "401001"

      Examples:
        | 不合格之處        |
        | aud 不含 vers     |
        | iss 不符          |
        | 演算法為 HS256    |
        | 演算法為 none     |
        | 以其他金鑰簽署    |
        | payload 被竄改    |
        | 缺少 exp          |
        | 缺少 nickname     |
        | sub 不是 UUID     |

    Example: aud 同時含其他遊戲與 vers 時放行
      Given 目前以玩家 "小明" 的有效存取權杖操作
      When 查詢玩家進度
      Then 操作成功
