// 隱私權政策 data (specs/ui/隱私權政策頁.md, specs/ui/內容頁.md D41). Shared by the in-game page (src/pages/PrivacyPage.jsx)
// and dist/privacy.html (scripts/build-pages.mjs) so both always say the same thing. No jokes on this page.
// Contact is the Linktree link (no email given; _decisions-log change_round 2026-11-02 item 5). Block format as in guide.js.
import { LINKTREE_URL } from '../config.js';

export const ADS_SETTINGS_URL = 'https://adssettings.google.com/';
export const GOOGLE_ADS_POLICY_URL = 'https://policies.google.com/technologies/ads';

export const PRIVACY = {
  title: '隱私權政策',
  description: 'DAYWAR 隱私權政策：Google 廣告與 Cookie、如何關閉個人化廣告、註冊與登入 DAYWAR 帳號時保存的資料與用途、未登入時不保存資料。',
  updated: '2026-12-11',
  sections: [
    {
      h: '適用範圍',
      blocks: [
        '本政策說明你遊玩 DayWar 時，我們與我們使用的第三方服務會收集哪些資料、如何使用，以及你可以怎麼選擇。'
      ]
    },
    {
      h: '廣告與 Cookie',
      blocks: [
        '本遊戲使用 Google 的廣告服務。',
        { ul: [
          'Google 等第三方供應商會使用廣告 Cookie，依你過去造訪本站或其他網站的紀錄，向你顯示廣告。',
          ['你可以到 ', { text: 'Google 廣告設定', href: ADS_SETTINGS_URL }, ' 關閉個人化廣告。'],
          ['Google 如何使用這些資料，請見 ', { text: 'Google 廣告相關政策', href: GOOGLE_ADS_POLICY_URL }, '。']
        ] }
      ]
    },
    {
      h: '註冊與登入 DAYWAR 帳號時',
      blocks: [
        ['帳號相關資料的保存與用途，見 ', { text: 'DAYWAR 隱私權政策', href: '/privacy.html' }, '。']
      ]
    },
    {
      h: '未登入時',
      blocks: [
        '未登入時，遊戲不會在你的裝置上保存進度，也不會產生識別碼。'
      ]
    },
    {
      h: '聯絡我們',
      blocks: [
        ['對本政策有疑問，請透過 ', { text: 'Linktree', href: LINKTREE_URL }, ' 與我們聯絡。']
      ]
    }
  ]
};
