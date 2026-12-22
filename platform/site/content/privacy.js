// 隱私權政策 data (specs/ui/隱私權政策頁.md, specs/ui/內容頁.md D41). Shared by the in-game page (src/pages/PrivacyPage.jsx)
// and dist/privacy.html (scripts/build-pages.mjs) so both always say the same thing. No jokes on this page.
// Platform copy of games/vers/src/content/privacy.js (reworded for the whole DAYWAR site). Block format as in guide.js.
import { LINKTREE_URL, CONTACT_EMAIL, ADS_SETTINGS_URL, GOOGLE_ADS_POLICY_URL } from './shared.js';

export const PRIVACY = {
  title: '隱私權政策',
  description: 'DAYWAR 隱私權政策：Google 廣告與 Cookie、如何關閉個人化廣告、註冊帳號與使用 Google 登入時保存的資料與用途、贊助時保存的資料、未登入時不保存資料。',
  updated: '2026-12-22',
  sections: [
    {
      h: '適用範圍',
      blocks: [
        '本政策說明你使用 DAYWAR（含站內的遊戲，例如 DAYWAR ver.S）時，我們與我們使用的第三方服務會收集哪些資料、如何使用，以及你可以怎麼選擇。'
      ]
    },
    {
      h: '廣告與 Cookie',
      blocks: [
        '本站與站內遊戲使用 Google 的廣告服務。',
        { ul: [
          'Google 等第三方供應商會使用廣告 Cookie，依你過去造訪本站或其他網站的紀錄，向你顯示廣告。',
          ['你可以到 ', { text: 'Google 廣告設定', href: ADS_SETTINGS_URL }, ' 關閉個人化廣告。'],
          ['Google 如何使用這些資料，請見 ', { text: 'Google 廣告相關政策', href: GOOGLE_ADS_POLICY_URL }, '。']
        ] }
      ]
    },
    {
      h: '註冊 DAYWAR 帳號時',
      blocks: [
        '我們會保存：',
        { ul: [
          'Email，作為你的帳號。',
          '密碼。只保存經過單向雜湊處理的結果，我們無法得知你原本輸入的密碼。',
          '暱稱。',
          '使用 Google 登入時，Google 提供的帳號識別。'
        ] },
        '用途：',
        { ul: [
          '辨識你的帳號，讓你在站內的遊戲使用同一個身分。',
          '維持登入狀態。登入後，瀏覽器會保存一個登入用的 Cookie；登出後即失效。',
          '防止濫用。登入與註冊時，我們會短暫記錄嘗試次數與來源位址。'
        ] },
        '你的 Email 不會顯示在任何頁面，也不會提供給其他玩家。我們目前不會寄信給你。',
        '暱稱會公開顯示在排行榜，註冊時系統會先給你一個預設暱稱，之後可以自己改。',
        '排行榜只顯示你設定的暱稱，不顯示你的 Google 名稱或電子郵件。',
        '進度與金幣跟著帳號保存，換裝置也接得上。',
        ['想刪除帳號，請透過 ', { text: '聯絡頁', href: '/contact.html' }, ' 提出。']
      ]
    },
    {
      h: '贊助時',
      blocks: [
        '贊助由綠界科技（ECPay）處理付款。我們會保存：',
        { ul: [
          '贊助單號、金額、付款方式類別、付款狀態與時間，以及綠界回傳的交易編號，用來確認付款並處理問題。',
          '這筆贊助屬於哪個 DAYWAR 帳號。',
          '透過綠界贊助頁贊助時，你填寫的贊助者名稱與留言，用來找到你的帳號並處理問題。名稱對不到帳號、或對到不只一個帳號時，這筆贊助仍會保存，以便你聯絡我們後確認。'
        ] },
        '我們不會收到你的卡號或銀行帳號。除了上面的贊助者名稱與留言，付款頁上填寫的資料由綠界依其隱私權政策處理。',
        '排行榜只顯示名框，不顯示你贊助的金額或次數。'
      ]
    },
    {
      h: '未登入時',
      blocks: [
        '未登入時，遊戲不會在你的裝置上保存進度，也不會產生識別碼。這一局的成績不會被記錄。',
        '為了知道遊戲有沒有人在玩，一局開始與結束時，遊戲會各送出一個計數訊號。訊號不含帳號、成績或任何識別碼，登入與否都一樣。'
      ]
    },
    {
      h: '伺服器紀錄',
      blocks: [
        '為了維持服務運作與排查問題，伺服器會記錄請求時間、路徑、結果與去識別化的來源位址。一般紀錄保存 14 天，錯誤紀錄保存 90 天。'
      ]
    },
    {
      h: '聯絡我們',
      blocks: [
        ['對本政策有疑問，請寄電子郵件到 ', { text: CONTACT_EMAIL, href: 'mailto:' + CONTACT_EMAIL }, '，或透過 ', { text: 'Linktree', href: LINKTREE_URL }, ' 與我們聯絡。']
      ]
    }
  ]
};
