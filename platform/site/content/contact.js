// 聯絡頁. Platform copy of games/vers/src/content/contact.js. Rendered to dist/contact.html. Channels: email and Linktree (shared.js).
// Tone matches about.js. Block format as in guide.js.
import { LINKTREE_URL, CONTACT_EMAIL } from './shared.js';

export const CONTACT = {
  title: '聯絡我們',
  description: '聯絡 DAYWAR：回報錯誤、提供建議、詢問帳號或隱私。可寄電子郵件或透過 Linktree。',
  lead: '一個人收訊息。事情說清楚，我就回得準。',
  sections: [
    {
      h: '怎麼聯絡',
      blocks: [
        ['電子郵件：', { text: CONTACT_EMAIL, href: 'mailto:' + CONTACT_EMAIL }, '。'],
        ['也可以透過 ', { text: 'Linktree', href: LINKTREE_URL }, ' 找我。'],
        '訊息會看，也會回覆。至於速度，就看當時有沒有在修 Bug。'
      ]
    },
    {
      h: '可以聯絡什麼',
      blocks: [
        { ul: [
          '遊戲錯誤：畫面、操作或結算不對勁。',
          '建議：你覺得哪裡可以更好。',
          '帳號：登入、進度、金幣或道具對不上。',
          '隱私：對隱私權政策有疑問。',
          '贊助：付款後名框沒有出現，請附上付款時間與金額。'
        ] }
      ]
    },
    {
      h: '相關頁面',
      blocks: [
        ['我們保存哪些資料，見 ', { text: '隱私權政策', href: '/privacy.html' }, '。'],
        ['遊玩時已經在做的事，見 ', { text: '服務條款', href: '/terms.html' }, '。'],
        ['這個遊戲是誰做的，見 ', { text: '關於', href: '/vers/about.html' }, '。']
      ]
    }
  ]
};
