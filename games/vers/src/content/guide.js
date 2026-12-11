// 遊戲指南 data (specs/ui/內容頁.md, D41). Rendered to dist/guide.html by scripts/build-pages.mjs.
// Player-facing only: no numbers (HP, seconds, coins, cooldowns, odds), no system mechanics, no forbidden words.
// Tone: cool and dry, but this page must stay clear and complete (spec exception).
// Block format (shared with about.js / privacy.js): a string = paragraph; { ul: [...] } = bullet list;
// a paragraph or list item may be an array of strings and { text, href } links.
export const GUIDE = {
  title: '遊戲指南',
  description: 'DAYWAR ver.S 遊戲指南：怎麼操作砲台、NORMAL 與 EXTRA 的差別、各種門、道具、金幣與商店、排行榜與賽季、帳號。',
  lead: 'DAYWAR ver.S 不難，只是不太在乎你。看完這頁，至少輸得明白。',
  sections: [
    {
      h: 'DAYWAR ver.S 是什麼',
      blocks: [
        '一款在瀏覽器裡直接玩的塔防遊戲。你守在山路底下，砲台會不停射出藍軍士兵。',
        '士兵沿著山路往上衝：穿過倍率門會變多，打破道具門會變強，最後撞上迎面而來的紅軍，以及一個接一個的魔王。',
        '目標很單純：把魔王全部打倒。紅軍或魔王摸到你的砲台，這局就結束。'
      ]
    },
    {
      h: '怎麼操作',
      blocks: [
        { ul: [
          '在畫面上左右拖曳，砲台就跟著移動。射擊是自動的，你只負責選位置。',
          '士兵從砲台所在的位置出發，所以你站哪裡，就決定他們穿哪一道門。',
          '魔王出招時，記得把砲台挪開。站著不動不叫勇敢。',
          '對局中隨時可以重新開始。逃避也是一種選擇。'
        ] }
      ]
    },
    {
      h: 'NORMAL 與 EXTRA',
      blocks: [
        '遊戲有兩種階層。',
        { ul: [
          'NORMAL：一進來就能玩，所有人從這裡開始。',
          'EXTRA：要先打通 NORMAL 才會解鎖。魔王更難纏，而且開局前可以從庫存裡挑一個道具帶進場。',
          '兩種階層各有自己的排行榜，成績分開計算。'
        ] }
      ]
    },
    {
      h: '門與選擇',
      blocks: [
        '山路上會出現幾種門，士兵穿過或打破它們就會生效。',
        { ul: [
          '倍率門：士兵穿過去會變多。門上的數字越大，越值得把砲台對準它。',
          '道具門：讓士兵把它打破，就能拿到一項強化。',
          '問號門：打破後會跳出幾張卡讓你挑一張。卡片有好有壞，看清楚再選。',
          '休息：打倒部分魔王之後會停下來喘口氣，從三個選項中挑一道門加寬。'
        ] }
      ]
    },
    {
      h: '道具',
      blocks: [
        '道具在商店用金幣購買，只能在 EXTRA 開局前裝備，每局最多帶一個，開局時用掉一個。',
        { ul: [
          '攻速：砲台射得更快。',
          'ATK+1：每個士兵打得更痛。',
          '砲台：開局就有砲彈幫你清掉擋路的敵人。',
          '雷射：每隔一段時間掃掉一整排敵人。'
        ] },
        '不帶也行。排行榜會標出你那一局帶了什麼，所有人都看得到。'
      ]
    },
    {
      h: '金幣與商店',
      blocks: [
        { ul: [
          '金幣從魔王身上掉。每局結束時，你打倒的魔王會換成金幣入帳，輸了也照算。',
          '商店在首頁進入，可以用金幣購買道具。道具要解鎖 EXTRA 之後才能購買。',
          '錢包頁可以查看餘額，以及每一筆金幣的來去。',
          '看廣告領金幣：廣告服務核准後，商店會出現這個選項，登入後才領得到。在那之前，只能看著。'
        ] }
      ]
    },
    {
      h: '排行榜與賽季',
      blocks: [
        { ul: [
          'NORMAL 與 EXTRA 各有一個排行榜。通關的比誰快，沒通關的比誰撐得久。',
          '排行榜顯示你自己設定的暱稱，首頁就能修改，全平台共用。',
          '排行榜以賽季為單位。賽季結束時，會依兩個榜的名次發放金幣給已登入的玩家，下次回到首頁就會看到通知。',
          '未登入的成績不會上榜，賽季獎勵也只發給登入玩家。'
        ] }
      ]
    },
    {
      h: '帳號',
      blocks: [
        { ul: [
          '不登入也能玩，但這一局不會留下任何記錄：沒有金幣、沒有排行榜成績，EXTRA 也不會解鎖。',
          '用 DAYWAR 帳號登入後（Email 註冊或 Google 都行），進度、金幣與道具會跟著帳號走，換手機、換電腦都接得上。',
          '想留下成績，得先登入；沒登入打的那一局，之後也補不回來。',
          '登入、登出都在首頁左上角。'
        ] },
        ['我們會保存哪些資料，請看 ', { text: '隱私權政策', href: '/privacy.html' }, '。']
      ]
    },
    {
      h: '還想看細的',
      blocks: [
        ['每一隻魔王的招式與躲法，見 ', { text: '魔王攻略', href: '/vers/bosses.html' }, '。'],
        ['存檔、登入、金幣、賽季與暱稱，見 ', { text: '常見問題', href: '/vers/faq.html' }, '。'],
        ['這個遊戲是誰做的，見 ', { text: '關於', href: '/vers/about.html' }, '。版本紀錄在 ', { text: '開發者日誌', href: '/vers/updates.html' }, '。']
      ]
    }
  ]
};
