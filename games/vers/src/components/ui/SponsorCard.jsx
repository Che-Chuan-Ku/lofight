// 贊助 card (D43, spec 8.2): takes the rewarded-ad card's place on the shop. Looks like .card.adcard with the sponsor icon.
// CHANGE 2026-12-15: sponsorship lives on the platform; the card only links to its page (same tab, never during a match).
import { TOPUP } from '../../lib/labels.js';
import { SPONSOR_URL } from '../../config.js';
import icon1x from '../../assets/icon-sponsor-1x.png';
import icon2x from '../../assets/icon-sponsor-2x.png';

export default function SponsorCard() {
  return (
    <div className="card adcard sponsorcard" data-sponsor-card="">
      <img className="sponsor-icon" src={icon1x} srcSet={icon2x + ' 2x'} width="32" height="32" alt="" />
      <div className="info"><span className="name" id="sp-t">{TOPUP.name}</span><span className="stat" id="sp-stat">{TOPUP.cardDesc}</span></div>
      <div className="buy">
        <a className="btn-primary sm" href={SPONSOR_URL} aria-describedby="sp-t sp-stat"><span className="lbl">{TOPUP.go}</span></a>
      </div>
    </div>
  );
}
