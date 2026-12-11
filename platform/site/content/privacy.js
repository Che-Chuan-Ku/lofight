// 隱私權政策 data (specs/ui/隱私權政策頁.md, specs/ui/內容頁.md D41). Shared by the in-game page (src/pages/PrivacyPage.jsx)
// and dist/privacy.html (scripts/build-pages.mjs) so both always say the same thing. No jokes on this page.
// Platform copy of games/vers/src/content/privacy.js (reworded for the whole DAYWAR site). Block format as in guide.js.
import { LINKTREE_URL, CONTACT_EMAIL, ADS_SETTINGS_URL, GOOGLE_ADS_POLICY_URL } from './shared.js';

export const PRIVACY = {
  title: '隱私權政策',
  description: 'DAYWAR 隱私權政策：Google 廣告與 Cookie、如何關閉個人化廣告、註冊帳號與使用 Google 登入時保存的資料與用途、未登入時的裝置識別碼。',
  updated: '2026-12-11',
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
        ['想刪除帳號，請透過 ', { text: '聯絡頁', href: '/contact.html' }, ' 提出。']
      ]
    },
    {
      h: '使用 Google 登入時',
      blocks: [
        '我們會保存：',
        { ul: ['帳號識別', '暱稱', '遊戲進度'] },
        '用途：',
        { ul: [
          '辨識你的帳號。',
          '在不同裝置保存進度與金幣。',
          '在排行榜顯示你的暱稱與成績。'
        ] },
        '排行榜只顯示你在遊戲中設定的暱稱，不顯示你的 Google 名稱或電子郵件。'
      ]
    },
    {
      h: '未登入時',
      blocks: [
        { ul: [
          '遊戲會在這台裝置產生一組識別碼，用來保存你的進度。',
          '清除瀏覽器資料或換裝置後，這些進度將無法找回。',
          '觀看廣告領取金幣時，我們也會記錄這組識別碼，只用於稽核。'
        ] }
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
