// 服務條款. Platform copy of games/vers/src/content/terms.js. Rendered to dist/terms.html. Only statements already supported by the game,
// the guide, and the privacy policy. No court, company legal name, refunds, or cash sales.
import { LINKTREE_URL, CONTACT_EMAIL, ADS_SETTINGS_URL, GOOGLE_ADS_POLICY_URL } from './shared.js';

export const TERMS = {
  title: '服務條款',
  description: 'DAYWAR 服務條款：免費遊玩、帳號註冊與登入、金幣與道具沒有現金價值、暱稱、贊助、廣告、服務中斷與免責，以及聯絡方式。',
  lead: '下面這些，都是遊戲現在已經在做的事。',
  updated: '2026-12-16',
  sections: [
    {
      id: 'free',
      h: '免費遊玩',
      blocks: [
        'DAYWAR 上的遊戲打開瀏覽器就能玩，不用下載，也不用付錢。贊助是自願的，不贊助也能玩到全部內容。',
        '遊戲裡沒有用現金購買金幣或道具的入口。'
      ]
    },
    {
      id: 'login',
      h: '登入',
      blocks: [
        '你可以用 Email 與密碼註冊 DAYWAR 帳號，或使用 Google 帳號登入。一個帳號通用站內的遊戲。',
        '請使用你自己的 Email，並妥善保管密碼。以大量註冊、猜測他人密碼等方式濫用服務時，我們可能限制或停用相關帳號。',
        '不登入也能玩，但這一局不會留下任何記錄，也不會補存。',
        '登入後，進度、金幣與道具跟著帳號走，換手機、換電腦都接得上。',
        '登入時保存的是 Email、暱稱與遊戲進度，用來辨識帳號、在不同裝置保存進度與金幣，以及在排行榜顯示暱稱與成績。Email 只用於登入，不會公開。',
        '排行榜只顯示你的暱稱，不顯示你的 Google 名稱或電子郵件。',
        ['細節見 ', { text: '隱私權政策', href: '/privacy.html' }, '。']
      ]
    },
    {
      id: 'coins',
      h: '金幣與道具',
      blocks: [
        '金幣從魔王身上掉。每局結束時，你打倒的魔王會換成金幣入帳，輸了也照算。',
        '商店用金幣購買道具。道具要解鎖 EXTRA 之後才能購買。',
        '廣告服務核准後，商店會出現看廣告領金幣，需登入才能領取，看完才入帳。核准之前沒有這個選項。',
        '金幣與道具只存在遊戲裡，不能換成現金，也沒有現金價值。'
      ]
    },
    {
      id: 'nick',
      h: '暱稱',
      blocks: [
        '暱稱存在你的 DAYWAR 帳號上，各遊戲共用，可在遊戲首頁修改。註冊時系統會先給一個預設暱稱。排行榜公開顯示這個暱稱，暱稱可以與他人相同。',
        '暱稱不能空白，最多 12 個字，也不能含有不能使用的字。'
      ]
    },
    {
      id: 'sponsor',
      h: '贊助',
      blocks: [
        ['你可以在 ', { text: '贊助頁', href: '/sponsor.html' }, ' 贊助作者。贊助需要先登入，會記在你的 DAYWAR 帳號上。'],
        ['透過綠界贊助頁贊助時，請在「贊助者名稱」填上你目前的暱稱，我們用這個名稱找到你的帳號。名稱對不到任何帳號、或同時對到不只一個帳號（例如系統預設暱稱或與他人同名）時，名框不會自動掛上；請透過 ', { text: '聯絡頁', href: '/contact.html' }, ' 提出，我們確認後會個別處理。'],
        '付款由綠界科技（ECPay）處理。我們不會收到也不會保存你的卡號或銀行帳號。',
        '贊助不會換成任何遊戲裡的金幣、道具或其他好處；站內遊戲的排行榜會在你的暱稱外掛上名框，作為謝意。',
        '名框可能要等到你下一次進入遊戲時才會出現。',
        '贊助完成後，名框不會因退款或其他原因被拿掉。付款有問題時，請透過聯絡頁提出，我們會個別處理。'
      ]
    },
    {
      id: 'board',
      h: '成績與排行榜',
      blocks: [
        'NORMAL 與 EXTRA 各有一個排行榜。通關的比誰快，沒通關的比誰撐得久。',
        '送上來的成績若對不上這一局實際發生的事，這一局不會入帳，也不會寫進排行榜。',
        '排行榜以賽季為單位。賽季結束時，會依兩個榜的名次發放金幣給已登入的玩家。未登入的成績不會上榜，賽季獎勵只發給登入玩家。'
      ]
    },
    {
      id: 'ads',
      h: '廣告',
      blocks: [
        '本站與站內遊戲使用 Google 的廣告服務。',
        'Google 等第三方供應商會使用廣告 Cookie，依你過去造訪本站或其他網站的紀錄，向你顯示廣告。',
        ['你可以到 ', { text: 'Google 廣告設定', href: ADS_SETTINGS_URL }, ' 關閉個人化廣告。Google 如何使用這些資料，見 ', { text: 'Google 廣告相關政策', href: GOOGLE_ADS_POLICY_URL }, '。']
      ]
    },
    {
      id: 'changes',
      h: '服務調整',
      blocks: [
        ['遊戲會更新。DAYWAR ver.S 改了什麼記在 ', { text: '開發者日誌', href: '/vers/updates.html' }, '。'],
        '你打開遊戲時看到的內容與規則，就是當時有效的版本。'
      ]
    },
    {
      id: 'stop',
      h: '免責與中斷',
      blocks: [
        '本服務依現況提供。不保證不中斷，也不保證隨時可以開啟。',
        '我們可能因維護或其他原因暫停、調整或停止服務。',
        '服務停止時，金幣、道具和其他虛擬物品不另作補償。',
        ['想關閉帳號，只能透過 ', { text: '聯絡頁', href: '/contact.html' }, ' 提出。遊戲裡沒有自行刪除帳號的功能。'],
        '在法律允許的範圍內，對於因使用本服務而生的損害，我們不負賠償責任。'
      ]
    },
    {
      id: 'reach',
      h: '聯絡',
      blocks: [
        ['對本條款有疑問，請看 ', { text: '聯絡頁', href: '/contact.html' }, '，或寄電子郵件到 ', { text: CONTACT_EMAIL, href: 'mailto:' + CONTACT_EMAIL }, '，或透過 ', { text: 'Linktree', href: LINKTREE_URL }, ' 與我們聯絡。']
      ]
    }
  ]
};
