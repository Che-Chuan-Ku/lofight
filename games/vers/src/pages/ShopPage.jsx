// 商店頁 (specs/ui/商店頁.md; prototype shop()). Items + prices from listShopItems, owned counts from
// listMyBuffInventories, chip from getMyWallet. SPEC-01: api.yml returns no "約 N 次通關" value, so it is not shown.
// The rewarded-ad card (D33-D35) sits on top and takes listShopItems.adReward; no other call is made for it.
// D43: AD_REWARD_CARD_ENABLED=false (src/config.js) swaps it for the 贊助 card (listShopItems.topup).
// SSO phase 2: signed out the list is readable (listShopItems only); buying, ads and 贊助 lead to the sign-in page.
import { useEffect, useState } from 'react';
import { PageHeader, CoinChip, RetryBox, Skeletons, PrimaryButton, LoginBanner } from '../components/ui/Common.jsx';
import { PixelCoin, BuffIcon } from '../components/ui/Icons.jsx';
import AdRewardCard from '../components/ui/AdRewardCard.jsx';
import SponsorCard from '../components/ui/SponsorCard.jsx';
import TopupResult from '../components/ui/TopupResult.jsx';
import { listShopItems, listMyBuffInventories, getMyWallet, purchaseShopItem } from '../lib/api/index.js';
import { BUFFS, lockLine, NETWORK_MSG, EXTRA_LOCKED_MSG, LOGIN_PROMPT } from '../lib/labels.js';
import { AD_REWARD_CARD_ENABLED } from '../config.js';
import { adRewardCardOn } from '../lib/env.js';
import { getPendingTopup } from '../lib/topup.js';

export default function ShopPage({ onBack, coins, onCoins, banner, signedIn, onBuyIntercept, onLoginPrompt, onSponsorLogin, nickname, returnTopupId, topupFromBack = true, onBannerLogin, onBannerClose }) {
  const [st, setSt] = useState({ status: 'loading', items: [], inv: {}, adReward: null, topup: null });
  const [n, setN] = useState(0);
  const [msg, setMsg] = useState({});        // buffItem -> ok | short | locked | net
  const [busy, setBusy] = useState(null);
  const [pop, setPop] = useState(null);
  const [topupOrder] = useState(() => returnTopupId || getPendingTopup());   // D49: confirm the order the player just came back from (kept after the pending marker is cleared)

  useEffect(() => {
    let live = true;
    setSt(s => ({ ...s, status: 'loading' }));
    // signed out: only the public list (no inventory, no wallet)
    const mine = signedIn ? [listMyBuffInventories(), getMyWallet()] : [Promise.resolve({ items: [] }), Promise.resolve(null)];
    Promise.all([listShopItems(), ...mine]).then(([shop, inv, w]) => {
      if (!live) return;
      if (w) onCoins(w.coins);
      setSt({ status: 'ok', items: shop.items, adReward: shop.adReward, topup: shop.topup, inv: Object.fromEntries(inv.items.map(i => [i.buffItem, i.quantity])) });
    }, () => { if (live) setSt(s => ({ ...s, status: 'error' })); });
    return () => { live = false; };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [n, signedIn]);

  // DONATE mode: the payment happens in another tab, so refresh the wallet coins whenever the player comes back.
  const donateMode = st.status === 'ok' && !!st.topup && st.topup.isEnabled && st.topup.mode === 'DONATE';
  useEffect(() => {
    if (!donateMode) return undefined;
    let live = true;
    const refresh = () => { if (document.visibilityState === 'hidden') return; getMyWallet().then(w => { if (live) onCoins(w.coins); }, () => {}); };
    document.addEventListener('visibilitychange', refresh);
    window.addEventListener('focus', refresh);
    return () => { live = false; document.removeEventListener('visibilitychange', refresh); window.removeEventListener('focus', refresh); };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [donateMode]);

  useEffect(() => {
    const k = Object.keys(msg).find(b => msg[b] === 'ok');
    if (!k) return undefined;
    const t = setTimeout(() => setMsg(m => ({ ...m, [k]: null })), 2000);
    return () => clearTimeout(t);
  }, [msg]);

  const buy = async item => {
    if (busy) return;
    setMsg({});
    // signed out: the sign-in prompt instead of buying, nothing is sent
    if (onBuyIntercept()) return;
    if (!item.isPurchasable) { setMsg({ [item.buffItem]: 'locked' }); return; }
    setBusy(item.buffItem);
    try {
      const r = await purchaseShopItem({ shopItemId: item.shopItemId });
      onCoins(r.walletCoins);
      setSt(s => ({ ...s, inv: { ...s.inv, [r.buffItem]: r.quantity } }));
      setPop(r.buffItem); setTimeout(() => setPop(null), 320);
      setMsg({ [item.buffItem]: 'ok' });
    } catch (e) {
      if (e.code === 'shp001') { setMsg({ [item.buffItem]: 'short' }); getMyWallet().then(w => onCoins(w.coins), () => {}); }
      else if (e.code === 'shp002') { setMsg({ [item.buffItem]: 'locked' }); setN(x => x + 1); }
      else setMsg({ [item.buffItem]: 'net' });
    } finally { setBusy(null); }
  };

  const locked = st.items.find(i => !i.isPurchasable);
  let cards;
  if (st.status === 'loading' && !st.items.length) cards = <Skeletons n={4} kind="card" />;
  else if (st.status === 'error') cards = <RetryBox onRetry={() => setN(x => x + 1)} />;
  else {
    cards = (
      <div className="stagger" style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
        {st.items.map((item, i) => {
          const b = BUFFS[item.buffItem], m = msg[item.buffItem];
          return (
            <div key={item.shopItemId} className={'card' + (item.isPurchasable || !signedIn ? '' : ' locked')} style={{ animationDelay: i * 30 + 'ms' }}>
              <div className="info">
                <span className="name"><BuffIcon buff={item.buffItem} />{b.name}</span>
                <span>{b.desc}</span>
                {signedIn && <span className="own">持有 <b className={pop === item.buffItem ? 'pop' : undefined}>{st.inv[item.buffItem] ?? 0}</b></span>}
              </div>
              <div className="buy">
                <span className="price"><PixelCoin />{item.price}</span>
                <PrimaryButton className="sm" busy={busy === item.buffItem} onClick={() => buy(item)}
                  aria-label={`購買 ${b.name}，${item.price} 金幣`}
                  aria-disabled={item.isPurchasable || !signedIn ? undefined : 'true'} aria-describedby={item.isPurchasable || !signedIn ? undefined : 'lockline'}>購買</PrimaryButton>
              </div>
              <div className="msgline" aria-live={m === 'short' ? 'assertive' : 'polite'}>
                {m === 'ok' && <span className="msg ok">已購買</span>}
                {m === 'short' && <span className="msg err">餘額不足</span>}
                {m === 'locked' && <span className="msg err">{EXTRA_LOCKED_MSG}</span>}
                {m === 'net' && <span className="msg err">{NETWORK_MSG}</span>}
              </div>
            </div>
          );
        })}
      </div>
    );
  }
  return (
    <div className="page menu enter">
      <PageHeader title="商店" onBack={onBack} right={<CoinChip coins={coins} />} />
      <div>{banner && <LoginBanner text={banner} onLogin={onBannerLogin} onClose={onBannerClose} />}</div>
      <main className="content scroll" style={{ paddingTop: 'var(--space-3)' }} aria-busy={st.status === 'loading' ? 'true' : undefined}>
        {st.status === 'ok' && (adRewardCardOn() && st.adReward
          ? <AdRewardCard status={st.adReward} onCoins={onCoins} signedIn={signedIn} onLoginRequired={() => onLoginPrompt(LOGIN_PROMPT.ad)} />
          : !AD_REWARD_CARD_ENABLED && st.topup && st.topup.isEnabled
            ? <SponsorCard topup={st.topup} guest={st.topup.requiresLogin} nickname={nickname} onLoginRequired={onSponsorLogin} /> : null)}
        {topupOrder && <TopupResult orderId={topupOrder} onCoins={onCoins} fromBack={!returnTopupId || topupFromBack} />}
        {st.status === 'ok' && locked && signedIn && (
          <p id="lockline" className="msg warn"><span className="lock" aria-hidden="true" style={{ margin: '6px 6px 0 0' }} />{lockLine(locked.silverUnlockBossSeq, locked.bronzeBestBossesKilled)}</p>
        )}
        {cards}
      </main>
    </div>
  );
}
